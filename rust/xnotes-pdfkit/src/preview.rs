//! The engine's side of editing a PDF's text in place, on the page itself.
//!
//! The editor sits a text field exactly over a paragraph. Beneath the field the page is drawn from
//! a copy with that paragraph's glyphs removed (the textless preview), so the old words never show
//! through the new ones. Each keystroke lays the draft out with pdfcraft's own rewrite
//! ([`Session::inline_layout`]), so the frame shows where Done will put the text, and Done writes
//! it ([`Session::inline_commit`]), rewriting only the rows whose text changed.
//!
//! Text drawn inside a form XObject (grouped artwork) only becomes a paragraph once the page is
//! prepared. The listing prepares a copy to find it, and opening such a paragraph prepares the
//! document itself first.

use std::path::Path;
use std::sync::Arc;

use pdfcraft_cos::{Document, SaveOptions, write_incremental};
use pdfcraft_edit::{TextLine, TextSession};
use serde::Serialize;

use crate::{EditOutcome, Session, Style, block_style, fontx};

/// Unsupported Type 3 drawings can be removed as a paragraph, but cannot be rewritten safely.
const TYPE3_REFUSAL: &str = "This Type 3 paragraph can only be deleted.";

/// A paragraph as the in-place editor overlays it.
#[derive(Serialize, Debug, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct InlineBlock {
    /// Its number among the page's paragraphs (among the prepared page's, when [`Self::grouped`]).
    pub index: usize,
    /// The text with a newline between visual rows.
    pub text: String,
    /// `[x0, y0, x1, y1]` in PDF user space.
    pub rect: [f64; 4],
    /// The face, its subset tag stripped.
    pub font: String,
    /// The page's font resource the first row is drawn in.
    pub resource: String,
    pub size: f64,
    pub bold: bool,
    pub italic: bool,
    pub color: [f64; 3],
    /// Counterclockwise baseline angle in user space, in degrees.
    pub rotation: f64,
    pub invisible: bool,
    /// Where each visual row's baseline starts, `[x, y]` in user space, first row first.
    pub baselines: Vec<[f64; 2]>,
    /// The kind of program the first row's font embeds ([`fontx::Kind::name`]).
    pub program: String,
    /// The paragraph is inside grouped artwork: opening it prepares the page first.
    pub grouped: bool,
}

/// What opening a paragraph gives the editor besides the preview written to disk.
#[derive(Serialize, Debug)]
#[serde(rename_all = "camelCase")]
pub struct InlineOpened {
    pub block: InlineBlock,
    /// The paragraph's font program was written to the font path (TrueType or OpenType only).
    pub font_written: bool,
    /// That program maps every letter of the paragraph by Unicode, so Android draws it as the page does.
    pub font_covers: bool,
}

/// Where a draft would go, measured by the rewrite Done runs.
#[derive(Serialize, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Draft {
    pub source_rect: [f64; 4],
    pub draft_rect: Option<[f64; 4]>,
    /// The draft runs past the page's edge.
    pub overflow: bool,
}

/// The one paragraph open for typing.
pub struct Inline {
    session: TextSession,
    /// Opening it prepared grouped text: closing without an edit takes that back.
    prepared: bool,
    delete_only: bool,
}

impl Session {
    /// The paragraphs of `page` the in-place editor can open, those inside grouped artwork last.
    pub fn inline_blocks(&self, page: usize) -> Result<Vec<InlineBlock>, String> {
        let mut out = describe(&self.doc, page, false)?;
        let mut prepared = self.doc.clone();
        if let Ok(preparation) = pdfcraft_edit::text::forms::prepare(&mut prepared, page)
            && preparation.expanded > 0
        {
            let own: Vec<[f64; 4]> = out.iter().map(|b| b.rect).collect();
            out.extend(describe(&prepared, page, true)?.into_iter().filter(|b| !own.iter().any(|r| overlaps(r, &b.rect))));
        }
        Ok(out)
    }

    /// Opens paragraph `block` of `page` for typing. Writes the page without that paragraph's
    /// glyphs to `preview` (a whole PDF, for PDFium to draw beneath the field) and, when Android
    /// can load it, the paragraph's font program to `font`.
    pub fn inline_open(&mut self, page: usize, block: usize, grouped: bool, preview: &Path, font: &Path) -> Result<InlineOpened, String> {
        self.inline_close();
        if grouped {
            self.change(|doc| pdfcraft_edit::text::forms::prepare(doc, page).map(|_| ()).map_err(|e| e.to_string()))?;
        }
        let opened = self.open_prepared(page, block, grouped, preview, font);
        match opened {
            Ok((opened, session)) => {
                let delete_only = opened.block.program == fontx::Kind::Type3.name();
                self.inline = Some(Inline { session, prepared: grouped, delete_only });
                Ok(opened)
            }
            Err(e) => {
                if grouped {
                    self.undo();
                }
                Err(e)
            }
        }
    }

    fn open_prepared(&self, page: usize, block: usize, grouped: bool, preview: &Path, font: &Path) -> Result<(InlineOpened, TextSession), String> {
        let described =
            describe(&self.doc, page, grouped)?.into_iter().nth(block).ok_or_else(|| format!("page {} has no paragraph {}", page + 1, block + 1))?;
        let session = TextSession::open(&self.doc, page, block).map_err(|e| e.to_string())?;
        std::fs::write(preview, textless(&self.doc, page, block)?).map_err(|e| e.to_string())?;
        let program = fontx::program(&self.doc, page, &described.resource).filter(|p| p.kind.loadable());
        let font_written = program.as_ref().is_some_and(|p| std::fs::write(font, &p.bytes).is_ok());
        let font_covers = font_written && program.as_ref().is_some_and(|p| fontx::covers(&p.bytes, &described.text));
        Ok((InlineOpened { block: described, font_written, font_covers }, session))
    }

    /// Lays `text` out as the open paragraph, without writing it.
    pub fn inline_layout(&self, text: &str, style: &Style) -> Result<Draft, String> {
        let inline = self.inline.as_ref().ok_or("no paragraph is open")?;
        let style = block_style(style)?;
        // An empty draft has no painted bounds. The page beneath the field already
        // omits the source glyphs, so retain its frame for the caret.
        if text.is_empty() {
            return Ok(Draft { source_rect: inline.session.source().rect, draft_rect: None, overflow: false });
        }
        let layout = inline.session.layout(text, &style).map_err(|e| e.to_string())?;
        Ok(Draft { source_rect: layout.source_rect, draft_rect: layout.draft_rect, overflow: layout.overflow })
    }

    /// Writes `text` as the open paragraph and closes it. Rows the edit doesn't reach keep their
    /// operators byte for byte. A refused edit leaves the paragraph open and the document as it was.
    pub fn inline_commit(&mut self, text: &str, style: &Style) -> Result<EditOutcome, String> {
        let style = block_style(style)?;
        let inline = self.inline.take().ok_or("no paragraph is open")?;
        if inline.delete_only && !text.is_empty() {
            self.inline = Some(inline);
            return Err(TYPE3_REFUSAL.into());
        }
        match self.change(|doc| {
            if text.is_empty() {
                // A deletion needs no replacement font or glyphs. Use the same
                // operator removal as the preview, preserving subsequent text positions.
                if !inline.session.is_current(doc) {
                    return Err("the paragraph changed while it was being edited".into());
                }
                pdfcraft_edit::clear_block(doc, inline.session.page(), inline.session.block()).map_err(|e| e.to_string())?;
                Ok(pdfcraft_edit::LineEdit { substituted: None })
            } else {
                inline.session.commit(doc, Some(text), &style).map_err(|e| e.to_string())
            }
        }) {
            Ok(edit) => Ok(EditOutcome { substituted: edit.substituted }),
            Err(e) => {
                self.inline = Some(inline);
                Err(e)
            }
        }
    }

    /// Closes the open paragraph without an edit, taking back any preparation opening it did.
    pub fn inline_close(&mut self) {
        if let Some(inline) = self.inline.take()
            && inline.prepared
        {
            self.undo();
        }
    }

    /// The document's bytes, after which the session reads them as its new original. The next
    /// [`Session::save`] then appends one revision to exactly these bytes, which is what lets the
    /// app undo an edit by cutting the file back to its length before.
    pub fn save_rebased(&mut self) -> Result<Vec<u8>, String> {
        let bytes = self.save()?;
        self.doc = Document::open(Arc::new(bytes.clone())).map_err(|e| e.to_string())?;
        self.undo.clear();
        self.needs_full_save = false;
        self.inline = None;
        Ok(bytes)
    }
}

/// The document with paragraph `block` of `page` drawn without its glyphs, as a whole PDF. Numeric
/// `TJ` adjustments stand in for the removed text, so the text after it on the page stays put.
pub fn textless(doc: &Document, page: usize, block: usize) -> Result<Vec<u8>, String> {
    let mut cleared = doc.clone();
    pdfcraft_edit::clear_block(&mut cleared, page, block).map_err(|e| e.to_string())?;
    write_incremental(&cleared, &SaveOptions::default()).map_err(|e| e.to_string())
}

/// The paragraphs of `page` with what the editor needs to sit over them.
fn describe(doc: &Document, page: usize, grouped: bool) -> Result<Vec<InlineBlock>, String> {
    let lines = pdfcraft_edit::text_lines(doc, page).map_err(|e| e.to_string())?;
    let blocks = pdfcraft_edit::text_blocks(doc, page).map_err(|e| e.to_string())?;
    Ok(blocks
        .into_iter()
        .enumerate()
        .map(|(index, b)| {
            let baselines = b.rows.iter().filter_map(|row| row_start(row, &lines)).map(TextLine::baseline).collect();
            let resource = b.lines.first().and_then(|i| lines.get(*i)).map(|l| l.font.clone()).unwrap_or_default();
            let program = fontx::kind(doc, page, &resource).name().to_owned();
            InlineBlock {
                index,
                text: b.editor_text,
                rect: b.rect,
                font: pdfcraft_edit::strip_subset_tag(&b.base_font).to_owned(),
                resource,
                size: b.size,
                bold: b.bold,
                italic: b.italic,
                color: b.color,
                rotation: b.rotation,
                invisible: b.invisible,
                baselines,
                program,
                grouped,
            }
        })
        .collect())
}

/// The run a visual row starts with: the one whose baseline starts furthest left.
fn row_start<'a>(row: &[usize], lines: &'a [TextLine]) -> Option<&'a TextLine> {
    row.iter().filter_map(|i| lines.get(*i)).min_by(|a, b| a.baseline()[0].total_cmp(&b.baseline()[0]))
}

fn overlaps(a: &[f64; 4], b: &[f64; 4]) -> bool {
    a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]
}
