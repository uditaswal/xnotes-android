//! Session tests on small hand-built PDFs. Run with `cargo test -j 2` (only in the wave's test
//! run; see AGENTS.md).

use super::*;
use pdfcraft_cos::Document;

/// A one-page PDF with "Hello world" in Helvetica at 12 pt, and a valid xref.
fn hello_pdf() -> Vec<u8> {
    page_pdf(b"BT /F1 12 Tf 72 700 Td (Hello world) Tj ET", HELVETICA, &[])
}

const HELVETICA: &[u8] = b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>";

/// A one-page PDF drawing `content`, with `font` as `/F1` (object 5) and `extra` objects from 6 on.
fn page_pdf(content: &[u8], font: &[u8], extra: &[Vec<u8>]) -> Vec<u8> {
    let mut objs: Vec<Vec<u8>> = vec![
        b"<< /Type /Catalog /Pages 2 0 R >>".to_vec(),
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>".to_vec(),
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>".to_vec(),
        stream(b"", content),
        font.to_vec(),
    ];
    objs.extend_from_slice(extra);
    assemble(&objs)
}

/// A stream object: `dict_entries` (without the brackets) and `data`.
fn stream(dict_entries: &[u8], data: &[u8]) -> Vec<u8> {
    [format!("<< /Length {} ", data.len()).into_bytes(), dict_entries.to_vec(), b" >>\nstream\n".to_vec(), data.to_vec(), b"\nendstream".to_vec()].concat()
}

/// Objects 1, 2, … in order, with a valid xref and object 1 as the catalog.
fn assemble(objs: &[Vec<u8>]) -> Vec<u8> {
    let mut out = b"%PDF-1.7\n".to_vec();
    let mut offsets = Vec::new();
    for (i, body) in objs.iter().enumerate() {
        offsets.push(out.len());
        out.extend(format!("{} 0 obj\n", i + 1).bytes());
        out.extend(body);
        out.extend(b"\nendobj\n");
    }
    let xref = out.len();
    out.extend(format!("xref\n0 {}\n0000000000 65535 f \n", objs.len() + 1).bytes());
    for o in offsets {
        out.extend(format!("{o:010} 00000 n \n").bytes());
    }
    out.extend(format!("trailer\n<< /Size {} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n", objs.len() + 1).bytes());
    out
}

#[test]
fn lists_the_paragraph() {
    let s = Session::open(hello_pdf()).unwrap();
    assert_eq!(s.page_count(), 1);
    let blocks = s.blocks(0).unwrap();
    assert_eq!(blocks.len(), 1);
    assert_eq!(blocks[0].text, "Hello world");
    assert_eq!(blocks[0].font, "Helvetica");
}

#[test]
fn edits_survive_a_save_and_undo_restores() {
    let mut s = Session::open(hello_pdf()).unwrap();
    s.edit(0, 0, "Hello counsel", &Style::default()).unwrap();
    let saved = Session::open(s.save().unwrap()).unwrap();
    assert_eq!(saved.blocks(0).unwrap()[0].text, "Hello counsel");
    assert!(s.undo());
    assert_eq!(s.blocks(0).unwrap()[0].text, "Hello world");
    assert!(!s.undo());
}

#[test]
fn a_refused_edit_changes_nothing() {
    let mut s = Session::open(hello_pdf()).unwrap();
    assert!(s.edit(0, 7, "x", &Style::default()).is_err());
    assert!(!s.undo());
}

#[test]
fn redaction_removes_the_text() {
    let mut s = Session::open(hello_pdf()).unwrap();
    let rect = s.blocks(0).unwrap()[0].rect;
    let areas = [[rect[0] - 2.0, rect[1] - 2.0, rect[2] + 2.0, rect[3] + 2.0]];
    let report = s.redact(0, &areas).unwrap();
    assert!(report.glyphs > 0);
    let bytes = s.save().unwrap();
    assert!(!bytes.windows(5).any(|w| w == b"Hello"), "a full save keeps no earlier revision");
    assert!(Session::open(bytes).unwrap().blocks(0).unwrap().is_empty());

    assert!(s.undo());
    let restored = Session::open(s.save().unwrap()).unwrap();
    assert_eq!(restored.blocks(0).unwrap()[0].text, "Hello world");
    assert!(pdfcraft_redact::marks(&restored.doc).is_empty());
    assert!(!s.undo());
}

#[test]
fn a_refused_redaction_leaves_no_marks_or_undo_step() {
    let mut s = Session::open(hello_pdf()).unwrap();
    assert!(s.redact(0, &[]).is_err());
    assert!(s.redact(42, &[[70.0, 695.0, 140.0, 715.0]]).is_err());
    assert_eq!(s.blocks(0).unwrap()[0].text, "Hello world");
    assert!(pdfcraft_redact::marks(&s.doc).is_empty());
    assert!(!s.undo());
}

#[test]
fn inserts_a_blank_page() {
    let mut s = Session::open(hello_pdf()).unwrap();
    s.insert_blank_page(1, 612.0, 792.0).unwrap();
    assert_eq!(Session::open(s.save().unwrap()).unwrap().page_count(), 2);
}

// --- the in-place editor (preview.rs, fontx.rs) ---

/// Two paragraphs far apart: "Hello world" at y 700 and "Kept as it was" at y 400.
fn two_paragraphs() -> Vec<u8> {
    page_pdf(b"BT /F1 12 Tf 72 700 Td (Hello world) Tj ET\nBT /F1 12 Tf 72 400 Td (Kept as it was) Tj ET", HELVETICA, &[])
}

/// A file in the system's temp folder no other test uses.
fn temp(name: &str) -> std::path::PathBuf {
    std::env::temp_dir().join(format!("xnotes-pdfkit-{}-{name}", std::process::id()))
}

/// Page 1's content streams, decoded and joined.
fn page_content(bytes: Vec<u8>) -> Vec<u8> {
    use pdfcraft_cos::Object;
    let doc = Document::open(std::sync::Arc::new(bytes)).unwrap();
    let page = pdfcraft_model::page_at(&doc, 0).unwrap();
    let contents = doc.resolve(page.dict.get(b"Contents").unwrap());
    let parts: Vec<Object> = match &*contents {
        Object::Array(parts) => parts.clone(),
        other => vec![other.clone()],
    };
    let mut out = Vec::new();
    for part in parts {
        if let Object::Stream(s) = &*doc.resolve(&part) {
            out.extend(s.decoded().unwrap());
            out.push(b'\n');
        }
    }
    out
}

fn contains(haystack: &[u8], needle: &[u8]) -> bool {
    haystack.windows(needle.len()).any(|w| w == needle)
}

#[test]
fn inline_blocks_carry_what_a_tap_is_tested_against() {
    let s = Session::open(two_paragraphs()).unwrap();
    let blocks = s.inline_blocks(0).unwrap();
    assert_eq!(blocks.len(), 2);
    let hello = blocks.iter().find(|b| b.text == "Hello world").unwrap();
    assert_eq!(hello.resource, "F1");
    assert_eq!(hello.program, "none", "Helvetica is a standard font with no embedded program");
    assert!(!hello.grouped);
    assert_eq!(hello.baselines.len(), 1);
    let [x, y] = hello.baselines[0];
    assert!((x - 72.0).abs() < 0.01 && (y - 700.0).abs() < 0.01, "baseline {x},{y}");
    // A tap on the first word lands inside its box, and not inside the other paragraph's.
    let r = hello.rect;
    assert!(r[0] <= 80.0 && 80.0 <= r[2] && r[1] <= 703.0 && 703.0 <= r[3], "rect {r:?}");
    let kept = blocks.iter().find(|b| b.text == "Kept as it was").unwrap();
    assert!(!(kept.rect[1] <= 703.0 && 703.0 <= kept.rect[3]));
}

#[test]
fn the_textless_preview_drops_only_that_paragraph() {
    let mut s = Session::open(two_paragraphs()).unwrap();
    let hello = s.inline_blocks(0).unwrap().into_iter().find(|b| b.text == "Hello world").unwrap();
    let (preview, font) = (temp("preview-1.pdf"), temp("font-1.bin"));
    let opened = s.inline_open(0, hello.index, false, &preview, &font).unwrap();
    assert_eq!(opened.block.text, "Hello world");
    assert!(!opened.font_written, "a standard font has no program to write");
    let shown = Session::open(std::fs::read(&preview).unwrap()).unwrap();
    let texts: Vec<String> = shown.blocks(0).unwrap().into_iter().map(|b| b.text).collect();
    assert_eq!(texts, vec!["Kept as it was".to_string()]);
    // The preview is drawn from a copy: the document itself still has both.
    assert_eq!(s.blocks(0).unwrap().len(), 2);
    let _ = std::fs::remove_file(preview);
}

#[test]
fn a_commit_rewrites_only_the_touched_rows() {
    let mut s = Session::open(two_paragraphs()).unwrap();
    let hello = s.inline_blocks(0).unwrap().into_iter().find(|b| b.text == "Hello world").unwrap();
    let (preview, font) = (temp("preview-2.pdf"), temp("font-2.bin"));
    s.inline_open(0, hello.index, false, &preview, &font).unwrap();
    let longer = s.inline_layout("Hello world, and counsel", &Style::default()).unwrap();
    let grown = longer.draft_rect.unwrap();
    assert!(grown[2] - grown[0] > longer.source_rect[2] - longer.source_rect[0], "the frame grows with the draft");

    s.inline_commit("Hello counsel", &Style::default()).unwrap();
    assert!(s.inline_layout("x", &Style::default()).is_err(), "a commit closes the paragraph");
    let before = two_paragraphs();
    let saved = s.save_rebased().unwrap();
    assert!(saved.starts_with(&before), "an incremental save appends to the original bytes");
    let texts: Vec<String> = Session::open(saved.clone()).unwrap().blocks(0).unwrap().into_iter().map(|b| b.text).collect();
    assert!(texts.contains(&"Hello counsel".to_string()), "{texts:?}");
    assert!(texts.contains(&"Kept as it was".to_string()), "{texts:?}");
    // The untouched paragraph's operators are the original bytes.
    assert!(contains(&page_content(saved.clone()), b"72 400 Td (Kept as it was) Tj"));

    // Rebased: the next edit appends to what was just saved.
    let hello = s.inline_blocks(0).unwrap().into_iter().find(|b| b.text == "Hello counsel").unwrap();
    s.inline_open(0, hello.index, false, &preview, &font).unwrap();
    s.inline_commit("Hello again", &Style::default()).unwrap();
    assert!(s.save_rebased().unwrap().starts_with(&saved));
    let _ = std::fs::remove_file(preview);
}

#[test]
fn closing_without_an_edit_changes_nothing() {
    let mut s = Session::open(two_paragraphs()).unwrap();
    let (preview, font) = (temp("preview-3.pdf"), temp("font-3.bin"));
    s.inline_open(0, 0, false, &preview, &font).unwrap();
    s.inline_close();
    assert!(!s.undo(), "opening and closing is no edit");
    assert!(s.inline_commit("x", &Style::default()).is_err());
    let _ = std::fs::remove_file(preview);
}

/// Pretend TrueType bytes: font extraction copies a program, it doesn't parse it.
const PROGRAM: &[u8] = b"\x00\x01\x00\x00 not really a font";

#[test]
fn a_font_program_comes_out_byte_for_byte() {
    let font = b"<< /Type /Font /Subtype /TrueType /BaseFont /ABCDEF+Garamond /FontDescriptor 6 0 R >>";
    let descriptor = b"<< /Type /FontDescriptor /FontName /ABCDEF+Garamond /FontFile2 7 0 R >>".to_vec();
    let bytes = page_pdf(b"BT /F1 12 Tf 72 700 Td (Hi) Tj ET", font, &[descriptor, stream(b"", PROGRAM)]);
    let doc = Document::open(std::sync::Arc::new(bytes)).unwrap();
    assert_eq!(crate::fontx::kind(&doc, 0, "F1"), crate::fontx::Kind::TrueType);
    let program = crate::fontx::program(&doc, 0, "F1").unwrap();
    assert!(program.kind.loadable());
    assert_eq!(program.bytes, PROGRAM);
    assert!(!crate::fontx::covers(&program.bytes, "Hi"), "bytes that aren't a font cover nothing");
    assert!(crate::fontx::program(&doc, 0, "F9").is_none());
}

#[test]
fn font_kinds_are_told_apart() {
    fn doc(font: &[u8], extra: &[Vec<u8>]) -> Document {
        Document::open(std::sync::Arc::new(page_pdf(b"", font, extra))).unwrap()
    }
    let type3 = doc(b"<< /Type /Font /Subtype /Type3 /FontMatrix [0.001 0 0 0.001 0 0] /CharProcs << >> /Encoding << >> /FontBBox [0 0 0 0] >>", &[]);
    assert_eq!(crate::fontx::kind(&type3, 0, "F1"), crate::fontx::Kind::Type3);
    let cff = doc(
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Minion /FontDescriptor 6 0 R >>",
        &[b"<< /Type /FontDescriptor /FontFile3 7 0 R >>".to_vec(), stream(b"/Subtype /Type1C", PROGRAM)],
    );
    assert_eq!(crate::fontx::kind(&cff, 0, "F1"), crate::fontx::Kind::Cff);
    assert!(!crate::fontx::Kind::Cff.loadable());
    let open_type = doc(
        b"<< /Type /Font /Subtype /Type0 /BaseFont /Noto /DescendantFonts [8 0 R] >>",
        &[b"<< /Type /FontDescriptor /FontFile3 7 0 R >>".to_vec(), stream(b"/Subtype /OpenType", PROGRAM), b"<< /Type /Font /Subtype /CIDFontType0 /FontDescriptor 6 0 R >>".to_vec()],
    );
    assert_eq!(crate::fontx::kind(&open_type, 0, "F1"), crate::fontx::Kind::OpenType);
    assert_eq!(crate::fontx::kind(&doc(HELVETICA, &[]), 0, "F1"), crate::fontx::Kind::None);
}

#[test]
fn a_bounded_read_gives_a_small_file_and_refuses_a_missing_one() {
    let path = std::env::temp_dir().join(format!("xnotes-bounded-{}.pdf", std::process::id()));
    std::fs::write(&path, hello_pdf()).unwrap();
    let read = read_bounded(path.to_str().unwrap()).unwrap();
    assert_eq!(read, hello_pdf());
    let _ = std::fs::remove_file(&path);
    assert!(read_bounded(path.to_str().unwrap()).is_err());
}

#[test]
fn ocr_refuses_an_image_that_does_not_match_its_size() {
    assert!(ocr::recognize(&[0u8; 12], 2, 2).is_err());
    assert!(ocr::recognize(&[], 0, 0).is_err());
}

/// Describe a replacement using the same paragraph snapshot the app sends.
fn search_edit(page: usize, block: &crate::preview::InlineBlock, replacement: &str, count: usize) -> crate::search_replace::SearchEdit {
    serde_json::from_value(serde_json::json!({
        "page": page, "block": block.index, "grouped": block.grouped,
        "text": block.text, "rect": block.rect, "replacement": replacement, "count": count
    })).unwrap()
}

#[test]
fn search_replaces_multiple_paragraphs_as_one_revision() {
    let original = two_paragraphs();
    let mut s = Session::open(original.clone()).unwrap();
    let blocks = s.inline_blocks(0).unwrap();
    let edits = blocks.iter().map(|b| {
        if b.text == "Hello world" { search_edit(0, b, "", 1) }
        else { search_edit(0, b, "Kept now", 1) }
    }).collect();
    let report = serde_json::to_value(s.search_replace(edits).unwrap()).unwrap();
    assert_eq!(report["replaced"], 2);
    assert_eq!(report["skipped"], 0);
    let saved = s.save().unwrap();
    assert!(saved.starts_with(&original));
    let reopened = Session::open(saved).unwrap();
    let texts: Vec<_> = reopened.blocks(0).unwrap().into_iter().map(|b| b.text).collect();
    assert_eq!(texts, ["Kept now"]);
    assert!(s.undo());
    assert_eq!(s.blocks(0).unwrap().len(), 2);
    assert!(!s.undo());
}

#[test]
fn search_rejects_stale_paragraphs_without_changing_them() {
    let mut s = Session::open(hello_pdf()).unwrap();
    let blocks = s.inline_blocks(0).unwrap();
    // A snapshot from a different document must never modify this paragraph.
    let wrong = serde_json::from_value(serde_json::json!({
        "page": 0, "block": blocks[0].index, "grouped": false,
        "text": "different", "rect": blocks[0].rect, "replacement": "Goodbye", "count": 2
    })).unwrap();
    let report = serde_json::to_value(s.search_replace(vec![wrong]).unwrap()).unwrap();
    assert_eq!(report["replaced"], 0);
    assert_eq!(report["skipped"], 2);
    assert_eq!(report["reasons"], serde_json::json!(["changed"]));
    assert_eq!(s.blocks(0).unwrap()[0].text, "Hello world");
    assert!(!s.undo());
}

#[test]
fn deleting_a_paragraph_matches_the_preview_and_can_be_undone() {
    let original = two_paragraphs();
    let mut s = Session::open(original.clone()).unwrap();
    let hello = s.inline_blocks(0).unwrap().into_iter().find(|b| b.text == "Hello world").unwrap();
    let (preview, font) = (temp("delete-preview.pdf"), temp("delete-font.bin"));
    s.inline_open(0, hello.index, false, &preview, &font).unwrap();
    let empty = s.inline_layout("", &Style::default()).unwrap();
    assert!(empty.draft_rect.is_none());
    assert!(!empty.overflow);
    assert_eq!(s.blocks(0).unwrap().len(), 2, "preview leaves the document alone");

    s.inline_commit("", &Style::default()).unwrap();
    let saved = s.save().unwrap();
    assert!(saved.starts_with(&original));
    let remaining = |bytes| {
        Session::open(bytes).unwrap().blocks(0).unwrap().into_iter().map(|b| b.text).collect::<Vec<_>>()
    };
    assert_eq!(remaining(saved.clone()), ["Kept as it was"]);
    assert!(s.undo());
    assert_eq!(remaining(s.save().unwrap()), ["Hello world", "Kept as it was"]);
    assert!(!s.undo());
    let _ = std::fs::remove_file(preview);
}

#[test]
fn deleting_part_of_previously_edited_text_survives_reopen() {
    let mut s = Session::open(two_paragraphs()).unwrap();
    let (preview, font) = (temp("delete-again-preview.pdf"), temp("delete-again-font.bin"));
    let hello = s.inline_blocks(0).unwrap().into_iter().find(|b| b.text == "Hello world").unwrap();
    s.inline_open(0, hello.index, false, &preview, &font).unwrap();
    s.inline_commit("Hello counsel", &Style::default()).unwrap();
    let first = s.save_rebased().unwrap();
    let mut s = Session::open(first.clone()).unwrap();
    let hello = s.inline_blocks(0).unwrap().into_iter().find(|b| b.text == "Hello counsel").unwrap();
    s.inline_open(0, hello.index, false, &preview, &font).unwrap();
    s.inline_layout("Hello", &Style::default()).unwrap();
    s.inline_commit("Hello", &Style::default()).unwrap();
    let saved = s.save().unwrap();
    assert!(saved.starts_with(&first));
    let texts: Vec<_> = Session::open(saved).unwrap().blocks(0).unwrap().into_iter().map(|b| b.text).collect();
    assert_eq!(texts, ["Hello", "Kept as it was"]);
    assert!(s.undo());
    assert_eq!(s.blocks(0).unwrap()[0].text, "Hello counsel");
    let _ = std::fs::remove_file(preview);
}

#[test]
fn only_named_pdfcraft_type3_fonts_with_unicode_maps_are_recognized() {
    let generated = b"<< /Type /Font /Subtype /Type3 /Name /PCLatin /ToUnicode 6 0 R >>";
    let ordinary = b"<< /Type /Font /Subtype /Type3 /Name /Drawing >>";
    let map = stream(b"", b"");
    for (font, expected) in [
        (generated.as_slice(), crate::fontx::Kind::GeneratedType3),
        (ordinary.as_slice(), crate::fontx::Kind::Type3),
    ] {
        let bytes = page_pdf(b"BT /F1 12 Tf 72 700 Td (Hi) Tj ET", font, &[map.clone()]);
        let doc = Document::open(std::sync::Arc::new(bytes)).unwrap();
        assert_eq!(crate::fontx::kind(&doc, 0, "F1"), expected);
    }
}

#[test]
fn type3_paragraphs_can_be_deleted_but_not_rewritten() {
    let original = include_bytes!("../../../app/src/androidTest/assets/fixtures/type3-text.pdf").to_vec();
    let mut s = Session::open(original.clone()).unwrap();
    let block = s.inline_blocks(0).unwrap().into_iter().find(|b| b.text == "AB").unwrap();
    assert_eq!(block.program, "type3");
    let (preview, font) = (temp("type3-delete-preview.pdf"), temp("type3-delete-font.bin"));
    s.inline_open(0, block.index, false, &preview, &font).unwrap();
    assert!(s.inline_commit("AC", &Style::default()).is_err());
    s.inline_commit("", &Style::default()).unwrap();
    let saved = s.save().unwrap();
    assert!(saved.starts_with(&original));
    let texts: Vec<_> = Session::open(saved).unwrap().blocks(0).unwrap().into_iter().map(|b| b.text).collect();
    assert_eq!(texts, ["BA"]);
    assert!(s.undo());
    let restored: Vec<_> = s.blocks(0).unwrap().into_iter().map(|b| b.text).collect();
    assert_eq!(restored, ["AB", "BA"]);
    let _ = std::fs::remove_file(preview);
}
