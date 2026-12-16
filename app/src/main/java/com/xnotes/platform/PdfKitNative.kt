package com.xnotes.platform

/**
 * The JNI surface over the Rust PDF editor (`rust/xnotes-pdfkit`). Editing calls return JSON.
 * Save calls return bytes and revision checks return booleans. [PdfKit] serializes session access.
 */
internal object PdfKitNative {
    val loaded: Boolean = runCatching { System.loadLibrary("xnotes_pdfkit") }.isSuccess

    /** Opens [bytes]; the answer is the page count and [out] receives the session handle. */
    @JvmStatic external fun nativeOpen(bytes: ByteArray, out: LongArray): String

    @JvmStatic external fun nativeClose(handle: Long)

    @JvmStatic external fun nativeOcrLoad(detection: ByteArray, recognition: ByteArray): String

    @JvmStatic external fun nativeOcrUnload()

    @JvmStatic external fun nativeOcrPage(rgba: ByteArray, width: Int, height: Int): String

    @JvmStatic external fun nativeBlocks(handle: Long, page: Int): String

    @JvmStatic external fun nativeEdit(handle: Long, page: Int, block: Int, text: String, style: String): String

    @JvmStatic external fun nativeFonts(handle: Long, page: Int): String

    @JvmStatic external fun nativeAddFont(handle: Long, page: Int, font: ByteArray): String

    /** [rects] is a JSON array of `[x0, y0, x1, y1]` in PDF user space. */
    @JvmStatic external fun nativeRedact(handle: Long, page: Int, rects: String): String

    @JvmStatic external fun nativeInsertBlankPage(handle: Long, at: Int, width: Double, height: Double): String

    @JvmStatic external fun nativeUndo(handle: Long): Boolean

    @JvmStatic external fun nativeNeedsFullSave(handle: Long): Boolean

    /** The saved PDF, or null when saving failed. */
    @JvmStatic external fun nativeSave(handle: Long): ByteArray?

    /** Applies paragraph replacements as one edit. */
    @JvmStatic external fun nativeSearchReplace(handle: Long, edits: String): String

    // The in-place editor (rust/xnotes-pdfkit/src/preview.rs).

    @JvmStatic external fun nativeInlineBlocks(handle: Long, page: Int): String

    /** Writes the page without that paragraph's glyphs to [preview] and its font program to [font]. */
    @JvmStatic external fun nativeInlineOpen(handle: Long, page: Int, block: Int, grouped: Boolean, preview: String, font: String): String

    @JvmStatic external fun nativeInlineLayout(handle: Long, text: String, style: String): String

    @JvmStatic external fun nativeInlineCommit(handle: Long, text: String, style: String): String

    @JvmStatic external fun nativeInlineClose(handle: Long)

    /** The saved PDF, which the session then reads as its new original; null when saving failed. */
    @JvmStatic external fun nativeSaveRebased(handle: Long): ByteArray?
}
