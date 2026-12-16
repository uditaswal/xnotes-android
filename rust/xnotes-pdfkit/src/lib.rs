//! The PDF editing xnotes does in Rust, on pdfcraft's crates.
//!
//! PDFium renders and reads PDFs well but can't rewrite a page's existing text in its own fonts or
//! remove what lies under a redaction. pdfcraft can: it edits the page's glyph operators in place,
//! keeps untouched rows byte for byte, completes subset fonts from a matching full face and falls
//! back to outline glyphs only for characters no face has.
//!
//! [`Session`] is one open document with its undo stack. [`jni`] exposes it to Kotlin
//! (`com.xnotes.platform.PdfKitNative`); everything crossing that boundary is UTF-8 JSON, so the
//! Kotlin side needs no per-type marshalling and this module stays testable without a JVM.

use std::sync::Arc;

use pdfcraft_cos::{Document, SaveOptions, write_full, write_incremental};
use serde::{Deserialize, Serialize};

mod fontx;
mod forms;
mod jni;
mod ocr;
mod optimize;
mod preview;
mod search_replace;
mod protect;

/// The largest PDF read whole from a path. A failed allocation aborts the process, which no
/// unwind guard catches, so a larger file is refused with an error instead. Kotlin keeps the
/// same bound (`PdfKitLimits.MAX_BYTES`).
pub(crate) const MAX_INPUT_BYTES: u64 = 192 * 1024 * 1024;

/// Reads the file at `path` whole, unless it is larger than [`MAX_INPUT_BYTES`].
pub(crate) fn read_bounded(path: &str) -> Result<Vec<u8>, String> {
    let len = std::fs::metadata(path).map_err(|e| e.to_string())?.len();
    if len > MAX_INPUT_BYTES {
        return Err(format!("the PDF is larger than {} MB", MAX_INPUT_BYTES >> 20));
    }
    std::fs::read(path).map_err(|e| e.to_string())
}

/// How many earlier states [`Session::undo`] can return to. Documents share unchanged objects,
/// so a snapshot costs only what the edit touched.
const UNDO_DEPTH: usize = 32;

/// One open PDF: the current document and the states before each edit.
pub struct Session {
    doc: Document,
    undo: Vec<(Document, bool)>,
    /// Set by a redaction: the next save must rewrite the whole file, so that the removed content
    /// isn't still in an earlier revision.
    needs_full_save: bool,
    /// The paragraph the in-place editor has open (see [`preview`]).
    inline: Option<preview::Inline>,
}

/// An editable paragraph of a page, as the Kotlin editor shows it.
#[derive(Serialize, Debug, PartialEq)]
pub struct Block {
    pub index: usize,
    /// The text with a newline between visual rows: what the editor opens with.
    pub text: String,
    /// `[x0, y0, x1, y1]` in PDF user space (origin bottom left).
    pub rect: [f64; 4],
    pub font: String,
    pub size: f64,
    pub bold: bool,
    pub italic: bool,
    pub color: [f64; 3],
    pub rotation: f64,
    /// Invisible text, such as an OCR layer over a scan.
    pub invisible: bool,
}

/// The formatting a rewrite may change; anything left `None` keeps the paragraph's own.
#[derive(Deserialize, Default, Debug)]
#[serde(default, rename_all = "camelCase")]
pub struct Style {
    pub size: Option<f64>,
    pub color: Option<[f64; 3]>,
    pub bold: Option<bool>,
    pub underline: Option<bool>,
    /// A font resource from [`Session::fonts`] or [`Session::add_font`].
    pub font: Option<String>,
    /// `"left"`, `"center"`, `"right"` or `"justify"`.
    pub align: Option<String>,
    pub line_spacing: Option<f64>,
    pub offset: Option<[f64; 2]>,
    pub width: Option<f64>,
}

/// What an edit did, for the editor to tell the user.
#[derive(Serialize, Debug, Default, PartialEq)]
pub struct EditOutcome {
    /// The face drawn in place of the paragraph's own, when it couldn't show the new text.
    pub substituted: Option<String>,
}

/// A font the page can be edited in.
#[derive(Serialize, Debug)]
pub struct Font {
    pub resource: String,
    pub face: String,
    /// Offered as a replacement face, rather than one the page already uses.
    pub choice_only: bool,
}

/// What applying the redactions removed.
#[derive(Serialize, Debug, Default)]
pub struct Redacted {
    pub marks: usize,
    pub pages: usize,
    pub glyphs: usize,
    pub images: usize,
    pub paths: usize,
    pub annotations: usize,
}

impl Session {
    pub fn open(bytes: Vec<u8>) -> Result<Session, String> {
        let doc = Document::open(Arc::new(bytes)).map_err(|e| e.to_string())?;
        Ok(Session { doc, undo: Vec::new(), needs_full_save: false, inline: None })
    }

    pub fn page_count(&self) -> usize {
        pdfcraft_model::pages(&self.doc).len()
    }

    /// The editable paragraphs of `page` (0-based).
    pub fn blocks(&self, page: usize) -> Result<Vec<Block>, String> {
        let blocks = pdfcraft_edit::text_blocks(&self.doc, page).map_err(|e| e.to_string())?;
        Ok(blocks
            .into_iter()
            .enumerate()
            .map(|(index, b)| Block {
                index,
                text: b.editor_text,
                rect: b.rect,
                font: pdfcraft_edit::strip_subset_tag(&b.base_font).to_owned(),
                size: b.size,
                bold: b.bold,
                italic: b.italic,
                color: b.color,
                rotation: b.rotation,
                invisible: b.invisible,
            })
            .collect())
    }

    /// Replace paragraph `block` of `page` with `text`, restyled by `style`. Rows the edit
    /// doesn't reach keep their original operators.
    pub fn edit(&mut self, page: usize, block: usize, text: &str, style: &Style) -> Result<EditOutcome, String> {
        let style = block_style(style)?;
        self.change(|doc| pdfcraft_edit::rewrite_block(doc, page, block, Some(text), &style).map_err(|e| e.to_string()))
            .map(|edit| EditOutcome { substituted: edit.substituted })
    }

    /// The fonts `page` can be edited in: its own, then any added with [`Session::add_font`].
    pub fn fonts(&self, page: usize) -> Result<Vec<Font>, String> {
        let fonts = pdfcraft_edit::text::text_editor_fonts(&self.doc, page).map_err(|e| e.to_string())?;
        Ok(fonts.into_iter().map(|f| Font { resource: f.resource, face: f.face, choice_only: f.choice_only }).collect())
    }

    /// Make a `.ttf`/`.otf` face available on `page`, as the complete face that fills in what a
    /// subset font lacks. Returns its resource name.
    pub fn add_font(&mut self, page: usize, bytes: &[u8]) -> Result<String, String> {
        self.change(|doc| pdfcraft_edit::text::register_text_font(doc, page, bytes).map_err(|e| e.to_string()))
    }

    /// Apply the marked areas of one page in one edit, so undo restores the page without leaving
    /// behind redaction annotations. The next save rewrites the whole file.
    pub fn redact(&mut self, page: usize, rects: &[[f64; 4]]) -> Result<Redacted, String> {
        use pdfcraft_annot::{Meta, NewAnnotation, Shape, Style, add_annotation, rect_quad};
        if rects.is_empty() {
            return Err("No areas marked for redaction".into());
        }
        let shape = Shape::Redact { quads: rects.iter().map(|r| rect_quad(*r)).collect(), overlay: String::new(), look: Default::default() };
        let style = Style::default_for(&shape);
        let new = NewAnnotation { page, shape, style, contents: String::new(), author: String::new() };
        let report = self.change(|doc| {
            add_annotation(doc, &new, &Meta::default()).map_err(|e| e.to_string())?;
            pdfcraft_redact::apply(doc, Some(&[page])).map_err(|e| e.to_string())
        })?;
        self.needs_full_save = true;
        Ok(Redacted {
            marks: report.marks,
            pages: report.pages,
            glyphs: report.glyphs,
            images: report.images_removed + report.images_cleared,
            paths: report.paths_removed + report.paths_clipped,
            annotations: report.annotations,
        })
    }

    /// Insert a blank `width` × `height` point page before page `at` (`page_count()` appends).
    pub fn insert_blank_page(&mut self, at: usize, width: f64, height: f64) -> Result<(), String> {
        self.change(|doc| pdfcraft_organize::insert_blank_page(doc, at, width, height).map(|_| ()).map_err(|e| e.to_string()))
    }

    /// Go back one edit; false when there is none.
    pub fn undo(&mut self) -> bool {
        match self.undo.pop() {
            Some((doc, needs_full_save)) => {
                self.doc = doc;
                self.needs_full_save = needs_full_save;
                true
            }
            None => false,
        }
    }

    /// The document's bytes: the original plus one incremental revision, or, after a redaction, a
    /// complete rewrite that keeps nothing removed.
    pub fn save(&self) -> Result<Vec<u8>, String> {
        let options = SaveOptions::default();
        if self.needs_full_save { write_full(&self.doc, &options) } else { write_incremental(&self.doc, &options) }.map_err(|e| e.to_string())
    }

    /// Run `edit` on a copy, and keep it only if it succeeds, so a refused edit leaves the
    /// document as it was.
    fn change<T>(&mut self, edit: impl FnOnce(&mut Document) -> Result<T, String>) -> Result<T, String> {
        let mut next = self.doc.clone();
        let out = edit(&mut next)?;
        let before = std::mem::replace(&mut self.doc, next);
        if self.undo.len() == UNDO_DEPTH {
            self.undo.remove(0);
        }
        self.undo.push((before, self.needs_full_save));
        Ok(out)
    }
}

fn block_style(s: &Style) -> Result<pdfcraft_edit::BlockStyle, String> {
    use pdfcraft_edit::Align;
    let align = match s.align.as_deref() {
        None => None,
        Some("left") => Some(Align::Left),
        Some("center") => Some(Align::Center),
        Some("right") => Some(Align::Right),
        Some("justify") => Some(Align::Justify),
        Some(other) => return Err(format!("unknown alignment {other}")),
    };
    Ok(pdfcraft_edit::BlockStyle {
        resource: s.font.clone(),
        bold: s.bold,
        size: s.size,
        color: s.color,
        align,
        underline: s.underline,
        line_spacing: s.line_spacing,
        offset: s.offset,
        width: s.width,
        ..Default::default()
    })
}

#[cfg(test)]
mod tests;
