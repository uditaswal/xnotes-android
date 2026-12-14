package com.xnotes.platform

/**
 * The JNI surface over the Rust form filler (`rust/xnotes-pdfkit/src/forms.rs`), in the same
 * library as [PdfKitNative]. Every call but [nativeClose] and [nativeSaveRebased] answers JSON,
 * `{"ok": value}` or `{"error": "message"}`; [PdfForms] is the only caller and keeps each session
 * to one thread at a time.
 */
internal object PdfFormsNative {
    /** The library is the editor's; loading it once there is enough. */
    val loaded: Boolean get() = PdfKitNative.loaded

    /** Opens [bytes]; the answer is the page count and [out] receives the session handle. */
    @JvmStatic external fun nativeOpen(bytes: ByteArray, out: LongArray): String

    @JvmStatic external fun nativeClose(handle: Long)

    @JvmStatic external fun nativeFields(handle: Long): String

    /** [value] is `{"text": …}`, `{"check": …}`, `{"widget": …}`, `{"radio": …}` or `{"choice": […]}`. */
    @JvmStatic external fun nativeSetValue(handle: Long, name: String, value: String): String

    @JvmStatic external fun nativeReset(handle: Long): String

    @JvmStatic external fun nativeFlatten(handle: Long): String

    @JvmStatic external fun nativeDetect(handle: Long, page: Int): String

    /** [blanks] is a JSON array of `{"kind", "rect", "name", "cells"}`. */
    @JvmStatic external fun nativeAddFields(handle: Long, page: Int, blanks: String): String

    /** The saved PDF, which the session then reads as its new original; null when saving failed. */
    @JvmStatic external fun nativeSaveRebased(handle: Long): ByteArray?
}
