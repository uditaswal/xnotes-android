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
    let engine = Ocr::from_bytes(detection, recognition).map_err(|e| e.to_string())?;
    // A panic in an earlier run poisons the lock; the engine is replaced whole, so take it anyway.
    *ENGINE.lock().unwrap_or_else(|e| e.into_inner()) = Some(engine);
    Ok(true)
}

/// Drop the engine and its models.
pub fn unload() {
    *ENGINE.lock().unwrap_or_else(|e| e.into_inner()) = None;
}

/// Read the words on an RGBA page image, line by line.
pub fn recognize(rgba: &[u8], width: u32, height: u32) -> Result<Vec<Vec<WordOut>>, String> {
    let expected = (width as usize).checked_mul(height as usize).and_then(|n| n.checked_mul(4));
    if width == 0 || height == 0 || expected != Some(rgba.len()) {
        return Err("the page image does not match its size".to_string());
    }
    let guard = ENGINE.lock().unwrap_or_else(|e| e.into_inner());
    let engine = guard.as_ref().ok_or_else(|| "the OCR models are not loaded".to_string())?;
    let lines = engine.recognize(rgba, width, height).map_err(|e| e.to_string())?;
    Ok(lines
        .into_iter()
        .map(|l| l.words.into_iter().map(|w| WordOut { text: w.text, rect: w.rect }).collect())
        .collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The same Lato-rendered pixels are embedded in the device's image-only scanned PDF.
    fn page() -> (Vec<u8>, u32, u32) {
        const WIDTH: u32 = 1020;
        const HEIGHT: u32 = 1320;
        let gray = include_bytes!("../tests/fixtures/ocr-page.gray");
        assert_eq!(gray.len(), (WIDTH * HEIGHT) as usize);
        let rgba = gray.iter().flat_map(|&v| [v, v, v, 255]).collect();
        (rgba, WIDTH, HEIGHT)
    }

    /// Reads a known word off a scanned page. Skipped when the models are not in the assets yet.
    #[test]
    fn finds_a_known_word_on_a_scanned_page() {
        let dir = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../../app/src/main/assets/ocr");
        let (Ok(det), Ok(rec)) = (std::fs::read(dir.join("text-detection.onnx")), std::fs::read(dir.join("text-recognition.onnx"))) else {
            eprintln!("OCR models are not in app/src/main/assets/ocr; run tools/fetch-ocr-models.sh");
            return;
        };
        load(det, rec).expect("models load");
        let (rgba, w, h) = page();
        let lines = recognize(&rgba, w, h).expect("recognise");
        unload();
        let all: String = lines.iter().flat_map(|l| l.iter().map(|w| w.text.to_lowercase())).collect::<Vec<_>>().join(" ");
        assert!(all.contains("hello world"), "read {all:?}");
        assert!(all.contains("quick brown fox"), "read {all:?}");
    }
}
