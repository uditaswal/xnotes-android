//! Apply a set of paragraph replacements as one PDF edit.

use std::collections::{HashMap, HashSet};

use pdfcraft_cos::Document;
use pdfcraft_edit::TextSession;
use serde::{Deserialize, Serialize};

use crate::{Session, Style, block_style};

/// A paragraph as it was when the search ran, and its proposed replacement.
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SearchEdit {
    page: usize,
    block: usize,
    grouped: bool,
    text: String,
    rect: [f64; 4],
    replacement: String,
    count: usize,
}

#[derive(Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SearchReport {
    replaced: usize,
    skipped: usize,
    reasons: Vec<String>,
}

impl Session {
    /// Apply validated paragraph edits together. A refused paragraph leaves its page untouched.
    pub fn search_replace(&mut self, edits: Vec<SearchEdit>) -> Result<SearchReport, String> {
        let mut originals = HashMap::new();
        for edit in &edits {
            if !originals.contains_key(&edit.page) {
                originals.insert(edit.page, self.inline_blocks(edit.page)?);
            }
        }
        let mut report = SearchReport::default();
        let mut next = self.doc.clone();
        let mut prepared = HashSet::new();
        let style = block_style(&Style::default())?;
        let mut seen = HashSet::new();
        for edit in edits {
            let result = (|| {
                if !seen.insert((edit.page, edit.block, edit.grouped)) {
                    return Err("the paragraph occurs more than once in the replacement".to_string());
                }
                let source = originals.get(&edit.page).and_then(|blocks| {
                    blocks.iter().find(|b| b.index == edit.block && b.grouped == edit.grouped && b.text == edit.text && same_rect(b.rect, edit.rect))
                }).ok_or("the paragraph changed since the search")?;
                if source.invisible {
                    return Err("scanned or invisible text cannot be replaced safely".into());
                }
                if source.program == "type3" && !edit.replacement.is_empty() {
                    return Err("text drawn with an unsupported Type 3 font cannot be replaced".into());
                }
                let mut trial = next.clone();
                if edit.grouped && !prepared.contains(&edit.page) {
                    pdfcraft_edit::text::forms::prepare(&mut trial, edit.page).map_err(|e| e.to_string())?;
                }
                // Earlier edits can change paragraph indexes. Locate the original by its
                // position and text, and refuse ambiguous matches.
                let blocks = pdfcraft_edit::text_blocks(&trial, edit.page).map_err(|e| e.to_string())?;
                let mut candidates = blocks.iter().enumerate().filter(|(_, b)| b.editor_text == edit.text && same_rect(b.rect, edit.rect));
                let index = candidates.next().ok_or("the paragraph moved during replacement")?.0;
                if candidates.next().is_some() {
                    return Err("the paragraph position is ambiguous".into());
                }
                let session = TextSession::open(&trial, edit.page, index).map_err(|e| e.to_string())?;
                if edit.replacement.is_empty() {
                    pdfcraft_edit::clear_block(&mut trial, edit.page, index).map_err(|e| e.to_string())?;
                } else {
                    session.commit(&mut trial, Some(&edit.replacement), &style).map_err(|e| e.to_string())?;
                }
                next = trial;
                if edit.grouped {
                    prepared.insert(edit.page);
                }
                Ok(())
            })();
            match result {
                Ok(()) => report.replaced += edit.count,
                Err(reason) => {
                    report.skipped += edit.count;
                    let code = match reason.as_str() {
                        "scanned or invisible text cannot be replaced safely" => "invisible",
                        "text drawn with an unsupported Type 3 font cannot be replaced" => "font",
                        "the paragraph changed since the search" | "the paragraph moved during replacement" => "changed",
                        "the paragraph position is ambiguous" => "ambiguous",
                        _ => "engine",
                    }.to_string();
                    if !report.reasons.contains(&code) {
                        report.reasons.push(code);
                    }
                }
            }
        }
        if report.replaced > 0 {
            self.change(|doc: &mut Document| {
                *doc = next;
                Ok(())
            })?;
        }
        Ok(report)
    }
}

fn same_rect(a: [f64; 4], b: [f64; 4]) -> bool {
    a.iter().zip(b).all(|(a, b)| (a - b).abs() < 0.01)
}
