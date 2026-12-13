//! Session tests on small hand-built PDFs. Run with `cargo test -j 2` (only in the wave's test
//! run; see AGENTS.md).

use super::*;

/// A one-page PDF with "Hello world" in Helvetica at 12 pt, and a valid xref.
fn hello_pdf() -> Vec<u8> {
    let content = b"BT /F1 12 Tf 72 700 Td (Hello world) Tj ET";
    let objs: Vec<Vec<u8>> = vec![
        b"<< /Type /Catalog /Pages 2 0 R >>".to_vec(),
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>".to_vec(),
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>".to_vec(),
        [format!("<< /Length {} >>\nstream\n", content.len()).into_bytes(), content.to_vec(), b"\nendstream".to_vec()].concat(),
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>".to_vec(),
    ];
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
    s.mark_redaction(0, &[[rect[0] - 2.0, rect[1] - 2.0, rect[2] + 2.0, rect[3] + 2.0]]).unwrap();
    let report = s.apply_redactions().unwrap();
    assert!(report.glyphs > 0);
    let bytes = s.save().unwrap();
    assert!(!bytes.windows(5).any(|w| w == b"Hello"), "a full save keeps no earlier revision");
    assert!(Session::open(bytes).unwrap().blocks(0).unwrap().is_empty());
}

#[test]
fn inserts_a_blank_page() {
    let mut s = Session::open(hello_pdf()).unwrap();
    s.insert_blank_page(1, 612.0, 792.0).unwrap();
    assert_eq!(Session::open(s.save().unwrap()).unwrap().page_count(), 2);
}
