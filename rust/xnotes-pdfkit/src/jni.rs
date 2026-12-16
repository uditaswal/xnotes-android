//! The JNI surface of [`Session`], bound by `com.xnotes.platform.PdfKitNative`.
//!
//! A session is a boxed pointer handed to Kotlin as a `long`. Every call answers with JSON
//! `{"ok": value}` or `{"error": "message"}`, and a panic becomes an error instead of tearing down
//! the app. Kotlin serialises calls on one session (see `PdfKit.kt`), so no locking happens here.

use std::panic::{AssertUnwindSafe, catch_unwind};

use jni::JNIEnv;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jbyteArray, jdouble, jint, jlong, jstring};
use serde::Serialize;

use crate::{Session, Style};

fn answer<T: Serialize>(result: Result<T, String>) -> String {
    match result {
        Ok(v) => serde_json::json!({ "ok": v }).to_string(),
        Err(e) => serde_json::json!({ "error": e }).to_string(),
    }
}

fn guarded<T: Serialize>(f: impl FnOnce() -> Result<T, String>) -> String {
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(result) => answer(result),
        Err(_) => answer::<()>(Err("the PDF engine failed on this document".into())),
    }
}

fn to_jstring(env: &mut JNIEnv, s: String) -> jstring {
    env.new_string(s).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

fn read_string(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s).map(Into::into).map_err(|e| e.to_string())
}

/// # Safety
/// `handle` must come from `nativeOpen` and not yet be closed.
unsafe fn session<'a>(handle: jlong) -> Result<&'a mut Session, String> {
    if handle == 0 {
        return Err("the document is closed".into());
    }
    Ok(unsafe { &mut *(handle as *mut Session) })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeOpen(mut env: JNIEnv, _: JClass, bytes: JByteArray, out: jni::objects::JLongArray) -> jstring {
    let result = (|| {
        let bytes = env.convert_byte_array(&bytes).map_err(|e| e.to_string())?;
        let session = catch_unwind(|| Session::open(bytes)).map_err(|_| "the PDF engine failed to open this document".to_string())??;
        let pages = session.page_count();
        let handle = Box::into_raw(Box::new(session)) as jlong;
        env.set_long_array_region(&out, 0, &[handle]).map_err(|e| e.to_string())?;
        Ok(pages)
    })();
    let json = answer(result);
    to_jstring(&mut env, json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeClose(_: JNIEnv, _: JClass, handle: jlong) {
    if handle != 0 {
        drop(unsafe { Box::from_raw(handle as *mut Session) });
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeBlocks(mut env: JNIEnv, _: JClass, handle: jlong, page: jint) -> jstring {
    let json = guarded(|| unsafe { session(handle) }?.blocks(page as usize));
    to_jstring(&mut env, json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeEdit(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    block: jint,
    text: JString,
    style: JString,
) -> jstring {
    let args = read_string(&mut env, &text).and_then(|t| Ok((t, read_string(&mut env, &style)?)));
    let json = guarded(|| {
        let (text, style) = args?;
        let style: Style = serde_json::from_str(&style).map_err(|e| e.to_string())?;
        unsafe { session(handle) }?.edit(page as usize, block as usize, &text, &style)
    });
    to_jstring(&mut env, json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeFonts(mut env: JNIEnv, _: JClass, handle: jlong, page: jint) -> jstring {
    let json = guarded(|| unsafe { session(handle) }?.fonts(page as usize));
    to_jstring(&mut env, json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeAddFont(mut env: JNIEnv, _: JClass, handle: jlong, page: jint, font: JByteArray) -> jstring {
    let bytes = env.convert_byte_array(&font).map_err(|e| e.to_string());
    let json = guarded(|| unsafe { session(handle) }?.add_font(page as usize, &bytes?));
    to_jstring(&mut env, json)
}

/// `rects` is a JSON array of `[x0, y0, x1, y1]` in PDF user space.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeRedact(mut env: JNIEnv, _: JClass, handle: jlong, page: jint, rects: JString) -> jstring {
    let rects = read_string(&mut env, &rects);
    let json = guarded(|| {
        let rects: Vec<[f64; 4]> = serde_json::from_str(&rects?).map_err(|e| e.to_string())?;
        unsafe { session(handle) }?.redact(page as usize, &rects)
    });
    to_jstring(&mut env, json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeInsertBlankPage(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    at: jint,
    width: jdouble,
    height: jdouble,
) -> jstring {
    let json = guarded(|| unsafe { session(handle) }?.insert_blank_page(at as usize, width, height));
    to_jstring(&mut env, json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeNeedsFullSave(_: JNIEnv, _: JClass, handle: jlong) -> jboolean {
    unsafe { session(handle) }.map_or(true, |s| s.needs_full_save) as jboolean
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeUndo(_: JNIEnv, _: JClass, handle: jlong) -> jboolean {
    let undone = catch_unwind(AssertUnwindSafe(|| unsafe { session(handle) }.map(|s| s.undo()).unwrap_or(false))).unwrap_or(false);
    undone as jboolean
}

/// The saved bytes, or null with nothing written when saving failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeSave(env: JNIEnv, _: JClass, handle: jlong) -> jbyteArray {
    let saved = catch_unwind(AssertUnwindSafe(|| unsafe { session(handle) }.and_then(|s| s.save())));
    match saved {
        Ok(Ok(bytes)) => env.byte_array_from_slice(&bytes).map(|a| a.into_raw()).unwrap_or(std::ptr::null_mut()),
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeOcrLoad(mut env: JNIEnv, _: JClass, detection: JByteArray, recognition: JByteArray) -> jstring {
    let json = guarded(|| {
        let det = env.convert_byte_array(&detection).map_err(|e| e.to_string())?;
        let rec = env.convert_byte_array(&recognition).map_err(|e| e.to_string())?;
        crate::ocr::load(det, rec)
    });
    to_jstring(&mut env, json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeOcrUnload(_: JNIEnv, _: JClass) {
    crate::ocr::unload();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeOcrPage(mut env: JNIEnv, _: JClass, rgba: JByteArray, width: jint, height: jint) -> jstring {
    let json = guarded(|| {
        let px = env.convert_byte_array(&rgba).map_err(|e| e.to_string())?;
        crate::ocr::recognize(&px, width as u32, height as u32)
    });
    to_jstring(&mut env, json)
}

/// The paragraphs of `page` the in-place editor can open (see [`crate::preview`]).
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeInlineBlocks(mut env: JNIEnv, _: JClass, handle: jlong, page: jint) -> jstring {
    let json = guarded(|| unsafe { session(handle) }?.inline_blocks(page as usize));
    to_jstring(&mut env, json)
}

/// Opens a paragraph for typing; writes the textless page to `preview` and its font program to `font`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeInlineOpen(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    block: jint,
    grouped: jboolean,
    preview: JString,
    font: JString,
) -> jstring {
    let paths = read_string(&mut env, &preview).and_then(|p| Ok((p, read_string(&mut env, &font)?)));
    let json = guarded(|| {
        let (preview, font) = paths?;
        unsafe { session(handle) }?.inline_open(
            page as usize,
            block as usize,
            grouped != 0,
            std::path::Path::new(&preview),
            std::path::Path::new(&font),
        )
    });
    to_jstring(&mut env, json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeInlineLayout(mut env: JNIEnv, _: JClass, handle: jlong, text: JString, style: JString) -> jstring {
    let args = read_string(&mut env, &text).and_then(|t| Ok((t, read_string(&mut env, &style)?)));
    let json = guarded(|| {
        let (text, style) = args?;
        let style: Style = serde_json::from_str(&style).map_err(|e| e.to_string())?;
        unsafe { session(handle) }?.inline_layout(&text, &style)
    });
    to_jstring(&mut env, json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeInlineCommit(mut env: JNIEnv, _: JClass, handle: jlong, text: JString, style: JString) -> jstring {
    let args = read_string(&mut env, &text).and_then(|t| Ok((t, read_string(&mut env, &style)?)));
    let json = guarded(|| {
        let (text, style) = args?;
        let style: Style = serde_json::from_str(&style).map_err(|e| e.to_string())?;
        unsafe { session(handle) }?.inline_commit(&text, &style)
    });
    to_jstring(&mut env, json)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeInlineClose(_: JNIEnv, _: JClass, handle: jlong) {
    let _ = catch_unwind(AssertUnwindSafe(|| unsafe { session(handle) }.map(|s| s.inline_close())));
}

/// The saved bytes, which the session then reads as its new original; null when saving failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeSaveRebased(env: JNIEnv, _: JClass, handle: jlong) -> jbyteArray {
    let saved = catch_unwind(AssertUnwindSafe(|| unsafe { session(handle) }.and_then(|s| s.save_rebased())));
    match saved {
        Ok(Ok(bytes)) => env.byte_array_from_slice(&bytes).map(|a| a.into_raw()).unwrap_or(std::ptr::null_mut()),
        _ => std::ptr::null_mut(),
    }
}

/// Apply paragraph replacements together, returning counts and reasons for refusals.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_xnotes_platform_PdfKitNative_nativeSearchReplace(
    mut env: JNIEnv, _: JClass, handle: jlong, edits: JString,
) -> jstring {
    let edits = read_string(&mut env, &edits);
    let json = guarded(|| {
        let edits: Vec<crate::search_replace::SearchEdit> = serde_json::from_str(&edits?).map_err(|e| e.to_string())?;
        unsafe { session(handle) }?.search_replace(edits)
    });
    to_jstring(&mut env, json)
}
