//! Text recognition for scanned pages, on pdfcraft's `ocrs` engine.
//!
//! The two models (about 12 MB) are loaded on demand and dropped when OCR is done, so an idle app
//! holds none of it. A page comes in as an RGBA raster and goes out as lines of words with boxes in
//! pixels; the Kotlin side turns those into searchable text.

use std::sync::Mutex;

use pdfcraft_ocr::Ocr;
use serde::Serialize;

static ENGINE: Mutex<Option<Ocr>> = Mutex::new(None);

#[derive(Serialize)]
pub struct WordOut {
    text: String,
    /// `[left, top, right, bottom]` in image pixels.
    rect: [f32; 4],
}

/// Load the detection and recognition models from their bytes, replacing any engine already held.
pub fn load(detection: Vec<u8>, recognition: Vec<u8>) -> Result<bool, String> {
    let engine = Ocr::from_installed_bytes("ocrs", detection, recognition).map_err(|e| e.to_string())?;
    *ENGINE.lock().map_err(|_| "the OCR engine is busy".to_string())? = Some(engine);
    Ok(true)
}

/// Drop the engine and its models.
pub fn unload() {
    if let Ok(mut g) = ENGINE.lock() {
        *g = None;
    }
}

/// Read the words on an RGBA page image, line by line.
pub fn recognize(rgba: &[u8], width: u32, height: u32) -> Result<Vec<Vec<WordOut>>, String> {
    let guard = ENGINE.lock().map_err(|_| "the OCR engine is busy".to_string())?;
    let engine = guard.as_ref().ok_or_else(|| "the OCR models are not loaded".to_string())?;
    let lines = engine.recognize(rgba, width, height).map_err(|e| e.to_string())?;
    Ok(lines
        .into_iter()
        .map(|l| l.words.into_iter().map(|w| WordOut { text: w.text, rect: w.rect }).collect())
        .collect())
}
