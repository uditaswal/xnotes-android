//! Smaller copies of PDFs, on pdfcraft's `optimize` crate.
//!
//! Three presets, each a set of [`pdfcraft_optimize::Settings`]: *Email* (pictures to 150 ppi,
//! JPEG quality 70), *Print* (300 ppi, quality 85) and *Smallest* (100 ppi, quality 50, and a
//! scanned page made grey). All three clean up: unused pictures and forms go, identical fonts and
//! images are kept once, and objects are packed into compressed object streams.
//!
//! The copy is a full rewrite, which breaks a digital signature, so a signed PDF is refused. The
//! `.xnote` a PDF of ours carries as an attachment is put back byte for byte after the optimizer
//! has run, so the note's ink comes out exactly as it went in.
//!
//! The JNI surface for `com.xnotes.platform.PdfCompressNative` is here too, file to file, the way
//! [`crate::protect`] is.

use std::collections::HashSet;
use std::sync::Arc;

use pdfcraft_cos::{Document, ObjRef, Object, SaveOptions, write_full};
use pdfcraft_optimize::{
    Compression, ImageSettings, ImageTarget, MonoCompression, MonoSettings, OptimizeError, Settings, SpaceCategory, Stage,
};
use serde::Serialize;

/// The error [`compress`] answers for a signed PDF, which Kotlin tells the user about.
pub const SIGNED: &str = "signed";
/// The error for a PDF that needs a password it wasn't given, or was given the wrong one.
pub const PASSWORD: &str = "password";
/// The error for a run the user stopped.
pub const CANCELLED: &str = "cancelled";

/// How small to make the copy.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Preset {
    /// For sending: pictures to 150 ppi, JPEG quality 70.
    Email,
    /// For printing: pictures to 300 ppi, JPEG quality 85.
    Print,
    /// As small as it gets and still reads: 100 ppi, quality 50, scans in grey.
    Smallest,
}

impl Preset {
    /// The name Kotlin sends: `email`, `print` or `smallest`.
    pub fn from_name(name: &str) -> Option<Preset> {
        match name {
            "email" => Some(Preset::Email),
            "print" => Some(Preset::Print),
            "smallest" => Some(Preset::Smallest),
            _ => None,
        }
    }

    fn target_ppi(self) -> f64 {
        match self {
            Preset::Email => 150.0,
            Preset::Print => 300.0,
            Preset::Smallest => 100.0,
        }
    }

    fn quality(self) -> u8 {
        match self {
            Preset::Email => 70,
            Preset::Print => 85,
            Preset::Smallest => 50,
        }
    }

    /// The optimizer's settings: resample above one and a half times the target, as Acrobat does,
    /// and every clean-up step that can't change what a page shows.
    pub fn settings(self) -> Settings {
        let target = self.target_ppi();
        let pictures = ImageSettings { downsample: true, target_ppi: target, above_ppi: target * 1.5, compression: Compression::Jpeg(self.quality()) };
        // Black-and-white scans stay sharp at 300 ppi; only Smallest goes below it.
        let mono = match self {
            Preset::Smallest => MonoSettings { downsample: true, target_ppi: 200.0, above_ppi: 300.0, compression: MonoCompression::CcittG4 },
            _ => MonoSettings::REDUCE,
        };
        Settings {
            // One thread: the phone has other work, and the copy is the same with any number.
            workers: Some(1),
            color: pictures,
            gray: pictures,
            mono,
            merge_fragments: true,
            discard_thumbnails: true,
            discard_alternate_images: true,
            flate_unencoded: true,
            object_streams: true,
            lzw_to_flate: true,
            remove_invalid_links: true,
            remove_unreferenced_dests: true,
            ..Settings::default()
        }
    }
}

/// What a compression did, for the dialog to show.
#[derive(Serialize, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Compressed {
    pub before: u64,
    pub after: u64,
    pub images: usize,
    pub images_resampled: usize,
    pub images_recompressed: usize,
    /// Scanned colour pages made grey (Smallest only).
    pub images_greyed: usize,
    /// Identical fonts and images kept once.
    pub merged: usize,
    /// Pictures and forms the pages listed but never drew.
    pub unused: usize,
}

/// How big the copy is likely to be, before any work is done.
#[derive(Serialize, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Estimate {
    pub size: u64,
    pub estimate: u64,
    pub pages: usize,
    pub images: usize,
    /// Signed: compressing would break the signature, so [`compress`] refuses it.
    pub signed: bool,
}

fn open(bytes: Vec<u8>, password: Option<&str>) -> Result<Document, String> {
    let bytes = Arc::new(bytes);
    match password.filter(|p| !p.is_empty()) {
        Some(p) => Document::open_with_password(bytes, Some(p)),
        None => Document::open(bytes),
    }
    .map_err(|e| {
        let text = e.to_string();
        if text.to_ascii_lowercase().contains("password") { PASSWORD.to_string() } else { text }
    })
}

/// Whether `doc` carries a signature a rewrite would break: a signature field with a value, or a
/// certification or usage-rights signature in the catalog's `/Perms`.
pub fn is_signed(doc: &Document) -> bool {
    let Some(root) = doc.root() else { return false };
    let catalog = doc.get(root);
    let Some(catalog) = catalog.as_dict() else { return false };
    if let Some(perms) = catalog.get(b"Perms").and_then(|p| doc.dict(p))
        && (perms.contains(b"DocMDP") || perms.contains(b"UR3"))
    {
        return true;
    }
    let Some(form) = catalog.get(b"AcroForm").and_then(|f| doc.dict(f)) else { return false };
    let Some(fields) = form.get(b"Fields").map(|f| doc.resolve(f)) else { return false };
    let Some(fields) = fields.as_array() else { return false };
    // Fields with the type each inherits; a crafted tree is cut off rather than walked forever.
    let mut stack: Vec<(Object, Option<Vec<u8>>, usize)> = fields.iter().map(|f| (f.clone(), None, 0)).collect();
    let mut seen: HashSet<ObjRef> = HashSet::new();
    let mut visits = 0;
    while let Some((field, inherited, depth)) = stack.pop() {
        visits += 1;
        if visits > 100_000 || depth > 64 {
            break;
        }
        if let Object::Ref(r) = field
            && !seen.insert(r)
        {
            continue;
        }
        let Some(dict) = doc.dict(&field) else { continue };
        let kind = dict.name(b"FT").map(<[u8]>::to_vec).or(inherited);
        if kind.as_deref() == Some(b"Sig".as_slice()) && dict.get(b"V").is_some_and(|v| doc.dict(v).is_some()) {
            return true;
        }
        if let Some(kids) = dict.get(b"Kids").map(|k| doc.resolve(k))
            && let Some(kids) = kids.as_array()
        {
            stack.extend(kids.iter().map(|k| (k.clone(), kind.clone(), depth + 1)));
        }
    }
    false
}

/// The attachments' file streams (the `.xnote` of a PDF of ours among them), to put back as they
/// were after the optimizer has run: its clean-up would otherwise compress them again.
fn embedded_files(doc: &Document) -> Vec<(ObjRef, Arc<Object>)> {
    doc.object_numbers()
        .into_iter()
        .map(|n| ObjRef::new(n, doc.generation(n)))
        .filter_map(|r| {
            let o = doc.get(r);
            matches!(&*o, Object::Stream(s) if s.dict.name(b"Type") == Some(b"EmbeddedFile".as_slice())).then_some((r, o))
        })
        .collect()
}

fn components(doc: &Document, dict: &pdfcraft_cos::Dict) -> f64 {
    let space = dict.get(b"ColorSpace").map(|c| doc.resolve(c));
    match space.as_deref() {
        Some(Object::Name(n)) if n.as_slice() == b"DeviceGray" => 1.0,
        Some(Object::Name(n)) if n.as_slice() == b"DeviceCMYK" => 4.0,
        _ => 3.0,
    }
}

/// The smallest page's area in square points, to tell a scan (a picture covering the page) from
/// a picture on a page.
fn smallest_page_area(doc: &Document) -> f64 {
    pdfcraft_model::pages(doc)
        .iter()
        .map(|p| {
            let b = p.crop(doc);
            ((b[2] - b[0]) * (b[3] - b[1])).abs()
        })
        .fold(f64::INFINITY, f64::min)
}

/// Turn colour scans grey for Smallest: an 8-bit RGB picture drawn over most of a page. Answers
/// how many were.
fn grey_scans(doc: &mut Document, pages: &[ObjRef]) -> usize {
    let area = smallest_page_area(doc);
    if !area.is_finite() || area <= 0.0 {
        return 0;
    }
    let measured = pdfcraft_optimize::image_measurements(doc, pages);
    let mut greyed = 0;
    for (r, m) in measured {
        if !(m.size_pt[0] * m.size_pt[1] >= 0.6 * area) {
            continue;
        }
        let o = doc.get(r);
        let Object::Stream(s) = &*o else { continue };
        if components(doc, &s.dict) != 3.0 || s.dict.get(b"SMask").is_some() {
            continue;
        }
        if let Some(grey) = pdfcraft_optimize::recolour_image(doc, s, ImageTarget::Gray) {
            doc.set(r, Object::Stream(grey));
            greyed += 1;
        }
    }
    greyed
}

/// What `bytes` would likely come to with `preset`, from each picture's resolution: a picture
/// above the threshold shrinks with the square of the resolution, to roughly what JPEG takes a
/// pixel at that quality. Everything else is taken as a little smaller, for object streams.
pub fn estimate(bytes: Vec<u8>, password: Option<&str>, preset: Preset) -> Result<Estimate, String> {
    let size = bytes.len() as u64;
    let doc = open(bytes, password)?;
    let signed = is_signed(&doc);
    let pages = pdfcraft_annot::page_refs(&doc).map_err(|e| e.to_string())?;
    let audit = pdfcraft_optimize::audit_space(&doc, size);
    let image_bytes: u64 = audit.iter().filter(|u| u.category == SpaceCategory::Images).map(|u| u.bytes).sum();
    let attached: u64 = audit.iter().filter(|u| u.category == SpaceCategory::EmbeddedFiles).map(|u| u.bytes).sum();
    let measured = pdfcraft_optimize::image_measurements(&doc, &pages);
    let settings = preset.settings();
    // Bytes a JPEG takes for each sample, by quality: measured on scans and photos.
    let per_sample = match preset.quality() {
        q if q >= 80 => 0.30,
        q if q >= 65 => 0.16,
        _ => 0.10,
    };
    let mut image_after: f64 = 0.0;
    let mut counted: u64 = 0;
    for (r, m) in &measured {
        let o = doc.get(*r);
        let Object::Stream(s) = &*o else { continue };
        let stored = s.raw.len() as f64;
        counted += s.raw.len() as u64;
        let one_bit = s.dict.int(b"BitsPerComponent") == Some(1) || matches!(s.dict.get(b"ImageMask"), Some(Object::Bool(true)));
        if one_bit || !m.ppi.is_finite() || m.ppi <= settings.color.above_ppi {
            image_after += stored;
            continue;
        }
        let scale = settings.color.target_ppi / m.ppi;
        let pixels = m.pixels[0] as f64 * m.pixels[1] as f64 * scale * scale;
        let samples = pixels * if preset == Preset::Smallest { 1.0 } else { components(&doc, &s.dict) };
        image_after += stored.min(samples * per_sample);
    }
    // Pictures the walk didn't reach stay as they are.
    let unmeasured = image_bytes.saturating_sub(counted) as f64;
    let rest = size.saturating_sub(image_bytes).saturating_sub(attached) as f64;
    let estimate = (image_after + unmeasured + rest * 0.92 + attached as f64).round() as u64;
    Ok(Estimate { size, estimate: estimate.min(size), pages: pages.len(), images: measured.len(), signed })
}

/// A smaller copy of `bytes`, with what was done. `progress` hears a fraction from 0 to 1 and
/// stops the run by returning false. A signed PDF is refused with [`SIGNED`].
pub fn compress(
    bytes: Vec<u8>, password: Option<&str>, preset: Preset, progress: &mut dyn FnMut(f32) -> bool,
) -> Result<(Vec<u8>, Compressed), String> {
    let before = bytes.len() as u64;
    let mut doc = open(bytes, password)?;
    if is_signed(&doc) {
        return Err(SIGNED.into());
    }
    let settings = preset.settings();
    let attachments = embedded_files(&doc);
    let pages = pdfcraft_annot::page_refs(&doc).map_err(|e| e.to_string())?;
    let greyed = if preset == Preset::Smallest { grey_scans(&mut doc, &pages) } else { 0 };
    let report = pdfcraft_optimize::optimize_with_progress(&mut doc, &settings, &mut |stage| {
        let part = |done: usize, total: usize| if total == 0 { 1.0 } else { done.min(total) as f32 / total as f32 };
        progress(match stage {
            Stage::Reading { done, total } => 0.2 * part(done, total),
            Stage::Fragments => 0.2,
            Stage::Images { done, total } => 0.2 + 0.6 * part(done, total),
            Stage::CleanUp => 0.8,
        })
    })
    .map_err(|e| match e {
        OptimizeError::Cancelled => CANCELLED.to_string(),
        e => e.to_string(),
    })?;
    if !progress(0.85) {
        return Err(CANCELLED.into());
    }
    let all: Vec<ObjRef> = doc.object_numbers().into_iter().map(|n| ObjRef::new(n, doc.generation(n))).collect();
    let merged = pdfcraft_organize::dedupe_resources(&mut doc, &all, false);
    // The note rides along untouched.
    for (r, o) in attachments {
        doc.set(r, (*o).clone());
    }
    // The fast-save marker names offsets in the file it came from; the copy is a plain PDF.
    doc.trailer_mut().remove(b"XNotes");
    if !progress(0.9) {
        return Err(CANCELLED.into());
    }
    let options = SaveOptions { object_streams: settings.effective_object_streams(), ..SaveOptions::default() };
    let out = write_full(&doc, &options).map_err(|e| e.to_string())?;
    progress(1.0);
    let done = Compressed {
        before,
        after: out.len() as u64,
        images: report.images,
        images_resampled: report.images_resampled,
        images_recompressed: report.images_recompressed,
        images_greyed: greyed,
        merged,
        unused: report.unused_xobjects,
    };
    Ok((out, done))
}

// ── JNI: com.xnotes.platform.PdfCompressNative ─────────────────────────────────────────────

mod bridge {
    use std::fs;
    use std::panic::{AssertUnwindSafe, catch_unwind};

    use jni::JNIEnv;
    use jni::objects::{JClass, JIntArray, JString};
    use jni::sys::jstring;
    use serde::Serialize;

    use super::{Preset, compress, estimate};

    fn answer<T: Serialize>(result: Result<T, String>) -> String {
        match result {
            Ok(v) => serde_json::json!({ "ok": v }).to_string(),
            Err(e) => serde_json::json!({ "error": e }).to_string(),
        }
    }

    fn to_jstring(env: &mut JNIEnv, s: String) -> jstring {
        env.new_string(s).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
    }

    fn read_string(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
        env.get_string(s).map(Into::into).map_err(|e| e.to_string())
    }

    /// A null `password` is none.
    fn read_password(env: &mut JNIEnv, s: &JString) -> Result<Option<String>, String> {
        if s.is_null() { Ok(None) } else { read_string(env, s).map(Some) }
    }

    fn preset(name: &str) -> Result<Preset, String> {
        Preset::from_name(name).ok_or_else(|| format!("unknown preset {name}"))
    }

    /// `{"ok": Estimate}` for the PDF at `input`.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfCompressNative_nativeEstimate(
        mut env: JNIEnv, _: JClass, input: JString, password: JString, preset_name: JString,
    ) -> jstring {
        let args = (|| -> Result<_, String> {
            Ok((read_string(&mut env, &input)?, read_password(&mut env, &password)?, preset(&read_string(&mut env, &preset_name)?)?))
        })();
        let result = args.and_then(|(input, password, preset)| {
            catch_unwind(AssertUnwindSafe(|| {
                let bytes = fs::read(input).map_err(|e| e.to_string())?;
                estimate(bytes, password.as_deref(), preset)
            }))
            .unwrap_or_else(|_| Err("the PDF engine failed on this document".into()))
        });
        let json = answer(result);
        to_jstring(&mut env, json)
    }

    /// Writes the smaller copy of `input` to `output` and answers `{"ok": Compressed}`.
    /// `control[0]` is set by Kotlin to stop the run; `control[1]` hears progress in thousandths.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_xnotes_platform_PdfCompressNative_nativeCompress(
        mut env: JNIEnv, _: JClass, input: JString, output: JString, password: JString, preset_name: JString, control: JIntArray,
    ) -> jstring {
        let args = (|| -> Result<_, String> {
            Ok((
                read_string(&mut env, &input)?,
                read_string(&mut env, &output)?,
                read_password(&mut env, &password)?,
                preset(&read_string(&mut env, &preset_name)?)?,
            ))
        })();
        let result = args.and_then(|(input, output, password, preset)| {
            let env = &mut env;
            let control = &control;
            catch_unwind(AssertUnwindSafe(|| {
                let bytes = fs::read(input).map_err(|e| e.to_string())?;
                let mut progress = |f: f32| {
                    let _ = env.set_int_array_region(control, 1, &[(f.clamp(0.0, 1.0) * 1000.0) as i32]);
                    let mut stop = [0i32; 1];
                    env.get_int_array_region(control, 0, &mut stop).is_ok() && stop[0] == 0
                };
                let (out, done) = compress(bytes, password.as_deref(), preset, &mut progress)?;
                fs::write(output, out).map_err(|e| e.to_string())?;
                Ok(done)
            }))
            .unwrap_or_else(|_| Err("the PDF engine failed on this document".into()))
        });
        let json = answer(result);
        to_jstring(&mut env, json)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A tiny deterministic noise, so the picture doesn't Flate down to nothing, as a real scan
    /// doesn't.
    fn noise(x: u32, y: u32) -> u8 {
        let mut h = x.wrapping_mul(374_761_393) ^ y.wrapping_mul(668_265_263);
        h = (h ^ (h >> 13)).wrapping_mul(1_274_126_177);
        (h >> 24) as u8 & 7
    }

    /// A one-page "scan": a 300 ppi grey picture covering a 2 × 2 inch page, with an invisible OCR
    /// text layer over it, as scanners write them. `rgb` makes the picture colour. The samples are
    /// stored unfiltered, as some scanners do: this crate has no Flate encoder of its own.
    fn scan(rgb: bool) -> Vec<u8> {
        let (w, h) = (600u32, 600u32);
        let comps = if rgb { 3 } else { 1 };
        let mut raw = Vec::with_capacity((w * h * comps) as usize);
        for y in 0..h {
            for x in 0..w {
                let base = 150.0 + 60.0 * ((x as f64 / 23.0).sin() * (y as f64 / 37.0).cos());
                let v = (base as u8).saturating_add(noise(x, y));
                for c in 0..comps {
                    raw.push(v.saturating_sub((c * 9) as u8));
                }
            }
        }
        let content = b"q 144 0 0 144 0 0 cm /Im0 Do Q BT 3 Tr /F1 12 Tf 10 100 Td (Scanned agreement) Tj ET".to_vec();
        let space = if rgb { "/DeviceRGB" } else { "/DeviceGray" };
        let streams: Vec<Vec<u8>> = vec![
            b"<< /Type /Catalog /Pages 2 0 R >>".to_vec(),
            b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>".to_vec(),
            b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 144 144] /Contents 4 0 R /Resources << /XObject << /Im0 5 0 R >> /Font << /F1 6 0 R >> >> >>".to_vec(),
            [format!("<< /Length {} >>\nstream\n", content.len()).into_bytes(), content.clone(), b"\nendstream".to_vec()].concat(),
            [
                format!(
                    "<< /Type /XObject /Subtype /Image /Width {w} /Height {h} /ColorSpace {space} /BitsPerComponent 8 /Length {} >>\nstream\n",
                    raw.len()
                )
                .into_bytes(),
                raw,
                b"\nendstream".to_vec(),
            ]
            .concat(),
            b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>".to_vec(),
        ];
        let mut out = b"%PDF-1.7\n".to_vec();
        let mut offsets = Vec::new();
        for (i, body) in streams.iter().enumerate() {
            offsets.push(out.len());
            out.extend(format!("{} 0 obj\n", i + 1).bytes());
            out.extend(body);
            out.extend(b"\nendobj\n");
        }
        let xref = out.len();
        out.extend(format!("xref\n0 {}\n0000000000 65535 f \n", streams.len() + 1).bytes());
        for o in offsets {
            out.extend(format!("{o:010} 00000 n \n").bytes());
        }
        out.extend(format!("trailer\n<< /Size {} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n", streams.len() + 1).bytes());
        out
    }

    /// Every page's text, as the editor reads it.
    fn text(bytes: &[u8]) -> Vec<String> {
        let doc = Document::open(Arc::new(bytes.to_vec())).unwrap();
        (0..pdfcraft_model::pages(&doc).len())
            .map(|p| pdfcraft_edit::text_blocks(&doc, p).unwrap().into_iter().map(|b| b.text).collect::<Vec<_>>().join("\n"))
            .collect()
    }

    fn run(bytes: &[u8], preset: Preset) -> (Vec<u8>, Compressed) {
        compress(bytes.to_vec(), None, preset, &mut |_| true).expect("compresses")
    }

    #[test]
    fn a_scan_shrinks_by_at_least_forty_percent_and_keeps_its_text() {
        let original = scan(false);
        let (out, done) = run(&original, Preset::Email);
        assert!(done.after * 10 <= done.before * 6, "{} → {}", done.before, done.after);
        assert_eq!(done.after as usize, out.len());
        assert!(done.images_resampled >= 1);
        assert_eq!(text(&out), text(&original));
        assert_eq!(pdfcraft_model::pages(&Document::open(Arc::new(out)).unwrap()).len(), 1);
    }

    /// The device test's scan (`tools/make-fixtures.py --scan-fixture`): 300 ppi grey, Flate.
    #[test]
    fn the_scanned_fixture_shrinks_by_at_least_forty_percent_and_keeps_its_text() {
        let original = include_bytes!("../../../app/src/androidTest/assets/fixtures/scan-300.pdf").to_vec();
        let (out, done) = run(&original, Preset::Email);
        assert!(done.after * 10 <= done.before * 6, "{} → {}", done.before, done.after);
        assert_eq!(text(&out), text(&original));
        assert!(text(&out).concat().contains("Scanned agreement"));
    }

    #[test]
    fn smallest_turns_a_colour_scan_grey_and_is_smaller_than_email() {
        let original = scan(true);
        let (email, _) = run(&original, Preset::Email);
        let (smallest, done) = run(&original, Preset::Smallest);
        assert_eq!(done.images_greyed, 1);
        assert!(smallest.len() < email.len());
        assert_eq!(text(&smallest), text(&original));
    }

    #[test]
    fn print_keeps_a_300_ppi_scan_at_its_resolution() {
        let (_, done) = run(&scan(false), Preset::Print);
        assert_eq!(done.images_resampled, 0);
    }

    #[test]
    fn the_estimate_is_below_the_size_for_a_scan() {
        let original = scan(false);
        let e = estimate(original.clone(), None, Preset::Email).unwrap();
        assert_eq!(e.size, original.len() as u64);
        assert!(e.estimate < e.size);
        assert_eq!(e.pages, 1);
        assert!(!e.signed);
    }

    #[test]
    fn a_text_pdf_keeps_its_pages_and_text() {
        let original = include_bytes!("../../../app/src/androidTest/assets/fixtures/text3.pdf").to_vec();
        let (out, _) = run(&original, Preset::Email);
        assert_eq!(text(&out), text(&original));
    }

    #[test]
    fn a_signed_pdf_is_refused() {
        let original = scan(false);
        let mut doc = Document::open(Arc::new(original)).unwrap();
        let value = doc.add(Object::Dict(pdfcraft_cos::Dict::new()));
        let mut field = pdfcraft_cos::Dict::new();
        field.set(b"FT".to_vec(), Object::name("Sig"));
        field.set(b"V".to_vec(), Object::Ref(value));
        let field = doc.add(Object::Dict(field));
        let mut form = pdfcraft_cos::Dict::new();
        form.set(b"Fields".to_vec(), Object::Array(vec![Object::Ref(field)]));
        let root = doc.root().unwrap();
        doc.update_dict(root, |c| c.set(b"AcroForm".to_vec(), Object::Dict(form))).unwrap();
        let signed = write_full(&doc, &SaveOptions::default()).unwrap();
        assert!(estimate(signed.clone(), None, Preset::Email).unwrap().signed);
        assert_eq!(compress(signed, None, Preset::Email, &mut |_| true).unwrap_err(), SIGNED);
    }

    #[test]
    fn an_attached_note_comes_out_byte_for_byte() {
        let mut doc = Document::open(Arc::new(scan(false))).unwrap();
        // Unfiltered, as the app writes the note, so Clean Up would otherwise Flate it.
        let note: Vec<u8> = (0..4096u32).map(|i| (i % 251) as u8).collect();
        let mut dict = pdfcraft_cos::Dict::new();
        dict.set(b"Type".to_vec(), Object::name("EmbeddedFile"));
        dict.set(b"Length".to_vec(), Object::Int(note.len() as i64));
        let file = doc.add(Object::Stream(pdfcraft_cos::Stream { dict, raw: note.clone().into() }));
        let root = doc.root().unwrap();
        doc.update_dict(root, |c| c.set(b"XNoteFile".to_vec(), Object::Ref(file))).unwrap();
        doc.trailer_mut().set(b"XNotes".to_vec(), Object::Int(1));
        let bytes = write_full(&doc, &SaveOptions::default()).unwrap();
        let (out, _) = run(&bytes, Preset::Smallest);
        let copy = Document::open(Arc::new(out)).unwrap();
        assert!(copy.trailer().get(b"XNotes").is_none());
        let found = embedded_files(&copy);
        assert_eq!(found.len(), 1);
        let Object::Stream(s) = &*found[0].1 else { panic!("a stream") };
        assert!(s.dict.get(b"Filter").is_none());
        assert_eq!(&s.raw[..], &note[..]);
    }

    #[test]
    fn a_stopped_run_answers_cancelled() {
        let err = compress(scan(false), None, Preset::Email, &mut |_| false).unwrap_err();
        assert_eq!(err, CANCELLED);
    }

    #[test]
    fn presets_parse_from_the_names_kotlin_sends() {
        assert_eq!(Preset::from_name("email"), Some(Preset::Email));
        assert_eq!(Preset::from_name("print"), Some(Preset::Print));
        assert_eq!(Preset::from_name("smallest"), Some(Preset::Smallest));
        assert_eq!(Preset::from_name("tiny"), None);
    }
}
