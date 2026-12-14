//! A paragraph's embedded font program, read out so the in-place editor can type in the page's
//! own face.
//!
//! Android draws TrueType and OpenType programs. A bare CFF or Type 1 program it cannot load, and
//! a Type 3 font has no program at all, only drawings. [`kind`] says which a font is; [`program`]
//! hands back the bytes; [`covers`] says whether a program maps every letter of a text, since a
//! subset often keeps only the glyphs the page drew, or maps them by code rather than by letter.

use pdfcraft_cos::{Dict, Document, Object};

/// The most a font program may decode to. Even complete CJK faces stay well under this.
const MAX_FONT_BYTES: usize = 32 << 20;

/// What kind of font program a font embeds.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Kind {
    /// `FontFile2`.
    TrueType,
    /// `FontFile3` with `/Subtype /OpenType`.
    OpenType,
    /// `FontFile3` holding bare CFF (`Type1C` or `CIDFontType0C`).
    Cff,
    /// `FontFile`.
    Type1,
    /// A Type 3 font: glyphs drawn by content streams, no program.
    Type3,
    /// No embedded program (a standard 14 font, or a font the page doesn't name).
    None,
}

impl Kind {
    pub fn name(self) -> &'static str {
        match self {
            Kind::TrueType => "truetype",
            Kind::OpenType => "opentype",
            Kind::Cff => "cff",
            Kind::Type1 => "type1",
            Kind::Type3 => "type3",
            Kind::None => "none",
        }
    }

    /// Whether Android's `Typeface.Builder` can load the program as it is.
    pub fn loadable(self) -> bool {
        matches!(self, Kind::TrueType | Kind::OpenType)
    }
}

/// An embedded font program and its kind.
pub struct Program {
    pub kind: Kind,
    pub bytes: Vec<u8>,
}

/// The kind of program the font page `page` names `resource` (`F1`, without the slash) embeds.
pub fn kind(doc: &Document, page: usize, resource: &str) -> Kind {
    let Some(font) = font_dict(doc, page, resource) else { return Kind::None };
    if font.name(b"Subtype") == Some(&b"Type3"[..]) {
        return Kind::Type3;
    }
    descriptor(doc, &font).and_then(|d| file_of(doc, &d)).map_or(Kind::None, |(kind, _)| kind)
}

/// The decoded program of the font page `page` names `resource`, when it embeds one.
pub fn program(doc: &Document, page: usize, resource: &str) -> Option<Program> {
    let font = font_dict(doc, page, resource)?;
    let (kind, file) = file_of(doc, &descriptor(doc, &font)?)?;
    let held = doc.resolve(&file);
    let Object::Stream(stream) = &*held else { return None };
    let bytes = stream.decoded_within(MAX_FONT_BYTES).ok()?;
    Some(Program { kind, bytes })
}

/// Whether `program` maps every letter of `text` (white space aside) to a glyph by Unicode, so
/// Android draws the text in it rather than in a fallback face.
pub fn covers(program: &[u8], text: &str) -> bool {
    use skrifa::MetadataProvider;
    let Ok(font) = skrifa::FontRef::new(program) else { return false };
    let map = font.charmap();
    text.chars().filter(|c| !c.is_whitespace()).all(|c| map.map(c).is_some())
}

/// The font dictionary page `page` names `resource`, its resources inherited from the page tree.
fn font_dict(doc: &Document, page: usize, resource: &str) -> Option<Dict> {
    let page = pdfcraft_model::page_at(doc, page)?;
    let resources = dict(doc, page.dict.get(b"Resources"))?;
    let fonts = dict(doc, resources.get(b"Font"))?;
    dict(doc, fonts.get(resource.as_bytes()))
}

fn dict(doc: &Document, o: Option<&Object>) -> Option<Dict> {
    doc.resolve(o?).as_dict().cloned()
}

/// Where the program is described: the font's own descriptor, or its descendant's for a
/// composite (Type 0) font.
fn descriptor(doc: &Document, font: &Dict) -> Option<Dict> {
    if font.name(b"Subtype") == Some(&b"Type0"[..]) {
        let kids = doc.resolve(font.get(b"DescendantFonts")?);
        let first = kids.as_array()?.first()?.clone();
        let cid = dict(doc, Some(&first))?;
        return dict(doc, cid.get(b"FontDescriptor"));
    }
    dict(doc, font.get(b"FontDescriptor"))
}

/// The descriptor's font file and what kind of program it holds.
fn file_of(doc: &Document, descriptor: &Dict) -> Option<(Kind, Object)> {
    if let Some(file) = descriptor.get(b"FontFile2") {
        return Some((Kind::TrueType, file.clone()));
    }
    if let Some(file) = descriptor.get(b"FontFile3") {
        let open_type = dict(doc, Some(file)).is_some_and(|d| d.name(b"Subtype") == Some(&b"OpenType"[..]));
        return Some((if open_type { Kind::OpenType } else { Kind::Cff }, file.clone()));
    }
    descriptor.get(b"FontFile").map(|file| (Kind::Type1, file.clone()))
}
