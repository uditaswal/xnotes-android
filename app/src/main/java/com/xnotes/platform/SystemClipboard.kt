package com.xnotes.platform

import android.content.ClipboardManager
import android.content.Context

/**
 * What the Android clipboard is holding, in the terms this app cares about: an image.
 *
 * Both canvases paste images and both ask the same two questions, so they ask them here rather than
 * each keeping its own copy of the answer.
 */
object SystemClipboard {

    private fun manager(context: Context) = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    /** Whether the clip declares an image. Asks only the clipboard service, never the app that copied it, so a touch can afford it. */
    fun hasImage(context: Context): Boolean = manager(context)?.primaryClipDescription?.hasMimeType("image/*") == true

    /** Whether the clip declares text, asked as cheaply as [hasImage]. */
    fun hasText(context: Context): Boolean = manager(context)?.primaryClipDescription?.hasMimeType("text/*") == true

    /**
     * The clip's text, or null. A clip that is only an address is read only when it is another
     * app's content, never a `file:` path or the app's own notes (see [clipImageUri]).
     */
    fun text(context: Context): String? {
        val clip = manager(context)?.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
        val item = clip.getItemAt(0)
        if (item.text == null && item.uri?.isIncomingDocument(context) == false) return null
        return item.coerceToText(context)?.toString()?.takeIf { it.isNotEmpty() }
    }

    /** SVG markup sitting on the clipboard as plain text (copied source), as insertable bytes. */
    private fun svgBytes(clip: android.content.ClipData): ByteArray? {
        val text = clip.getItemAt(0).text?.toString() ?: return null
        val t = text.trimStart('﻿').trimStart()
        val looksSvg = t.startsWith("<svg") || ((t.startsWith("<?xml") || t.startsWith("<!")) && t.contains("<svg"))
        return if (looksSvg) text.toByteArray() else null
    }

    /**
     * Puts [text] on the clipboard; false when that failed. A [sensitive] clip (from a locked note
     * or a password-protected PDF) is marked so Android 13 and later hide its preview, and
     * keyboards that honour the mark keep it out of their clipboard history.
     */
    fun putText(context: Context, label: String, text: String, sensitive: Boolean): Boolean = runCatching {
        val clip = android.content.ClipData.newPlainText(label, text)
        if (sensitive) {
            clip.description.extras = android.os.PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
        }
        requireNotNull(manager(context)).setPrimaryClip(clip)
        true
    }.getOrDefault(false)

    // ClipDescription.EXTRA_IS_SENSITIVE, spelled out: older Android ignores it.
    private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

    /** Write [bmp] as a PNG to the FileProvider-exposed cache and make it the primary clip; false when that failed. */
    fun putImage(context: Context, bmp: android.graphics.Bitmap, label: String): Boolean = runCatching {
        val dir = java.io.File(context.cacheDir, "clipboard").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = java.io.File(dir, "capture.png")
        java.io.FileOutputStream(file).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newUri(context.contentResolver, label, uri))
        true
    }.getOrDefault(false)

    /**
     * The clip's image address when it may be read: another app's content, or the capture [putImage]
     * made. Any other address (a `file:` path, the app's own notes or files) is refused, so a
     * planted clip cannot make the app read its private files on another app's behalf.
     */
    private fun clipImageUri(context: Context, clip: android.content.ClipData): android.net.Uri? {
        val uri = clip.getItemAt(0).uri?.takeIf { clip.description.hasMimeType("image/*") } ?: return null
        if (uri.isIncomingDocument(context)) return uri
        val own = runCatching {
            androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", java.io.File(java.io.File(context.cacheDir, "clipboard"), "capture.png"),
            )
        }.getOrNull()
        return uri.takeIf { it == own }
    }

    /** Open the declared image or copied SVG for an off-thread import. */
    fun openImage(context: Context): java.io.InputStream? {
        val clip = manager(context)?.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
        val uri = clipImageUri(context, clip)
        return uri?.let { runCatching { context.contentResolver.openInputStream(it) }.getOrNull() }
            ?: svgBytes(clip)?.inputStream()
    }

    /** The declared image's bytes, or copied SVG source. Reads from the app that copied it, so never call it on the main thread. */
    fun imageBytes(context: Context): ByteArray? {
        val clip = manager(context)?.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
        val uri = clipImageUri(context, clip)
        if (uri != null) {
            runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                .getOrNull()
                ?.let { return it }
        }
        return svgBytes(clip)
    }
}
