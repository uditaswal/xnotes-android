package com.xnotes.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/**
 * The picture files a scan works on, kept in the cache under `camera/scan/`. The system camera
 * writes its photo to a file made here (through the app's FileProvider, so no camera permission is
 * needed); every picture, taken or picked from the gallery, is then turned upright and shrunk to a
 * working JPEG, which is what the corner and filter steps read. Nothing here outlives the cache.
 */
internal class ScanCapture(private val context: Context) {
    private val root = File(context.cacheDir, "camera/scan").apply { mkdirs() }
    private val pages = File(root, "pages").apply { mkdirs() }

    /** An empty file for the camera app to fill, and the content address it is handed. */
    fun newShot(): Pair<File, Uri> {
        val file = File(root, "shot-${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    /** Turns a photo the camera wrote into a working picture; the photo is deleted. Null when it cannot be read. Off the UI thread. */
    fun adopt(shot: File): File? = try {
        normalise(shot)
    } finally {
        shot.delete()
    }

    /** Copies the picture at [uri] (a gallery pick) into a working picture. Null when it cannot be read. Off the UI thread. */
    fun adopt(uri: Uri): File? {
        val raw = File(root, "raw-${UUID.randomUUID()}")
        return try {
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input -> raw.outputStream().use { input.copyTo(it) } }
            }.isSuccess
            if (copied) normalise(raw) else null
        } finally {
            raw.delete()
        }
    }

    /** Removes working pictures; those named in [keep] stay. */
    fun clear(keep: Set<String> = emptySet()) {
        pages.listFiles()?.filter { it.path !in keep }?.forEach { it.delete() }
        root.listFiles()?.filter { it.isFile }?.forEach { it.delete() }
    }

    private fun normalise(source: File): File? {
        val decoded = ImageDecoder.decodeSampledFile(source.path, WORK_SIDE, WORK_SIDE) ?: return null
        val turn = ImageDecoder.exifTurn(source.path)
        val upright = if (turn == 0) decoded else Bitmap.createBitmap(
            decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(turn.toFloat()) }, true,
        ).also { if (it !== decoded) decoded.recycle() }
        val target = File(pages, "page-${UUID.randomUUID()}.jpg")
        val written = runCatching {
            target.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, WORK_QUALITY, it) }
        }.getOrDefault(false)
        upright.recycle()
        if (!written) target.delete()
        return target.takeIf { written }
    }

    companion object {
        /** Longest side of a working picture, in pixels. */
        const val WORK_SIDE = 2600
        private const val WORK_QUALITY = 92
    }
}
