package com.xnotes.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.core.scan.ScanDraft
import com.xnotes.core.scan.ScanImage
import com.xnotes.core.scan.ScanQuad
import com.xnotes.platform.ScanCapture
import com.xnotes.platform.ScanCaptureImage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The state of one scan in progress: its pages ([draft]), the page being worked on, and a small
 * preview of each picture kept in memory so dragging a corner or changing a filter is quick. The
 * pictures themselves live in the cache (see [ScanCapture]) and go when the scan is left.
 */
internal class ScanWorkspace(context: Context) {
    val capture = ScanCapture(context.applicationContext)

    var draft by mutableStateOf(ScanDraft())
    var selected by mutableStateOf<Long?>(null)

    /** Pictures still being read and measured. */
    var reading by mutableIntStateOf(0)
        private set

    /** Set when the last picture could not be read; cleared when the next one is added. */
    var unreadable by mutableStateOf(false)

    private val previews = HashMap<String, ScanImage>()

    /** A preview of the working picture at [file], read once. Off the UI thread. */
    @Synchronized
    fun preview(file: String): ScanImage? =
        previews[file] ?: ScanCaptureImage.load(File(file), PREVIEW_SIDE)?.also { previews[file] = it }

    /** A photo the camera took into [shot], when [taken]; an abandoned shot is deleted. */
    suspend fun addShot(shot: File, taken: Boolean) {
        if (!taken || !shot.exists() || shot.length() == 0L) {
            shot.delete()
            return
        }
        unreadable = false
        reading++
        try {
            register(withContext(Dispatchers.IO) { capture.adopt(shot) })
        } finally {
            reading--
        }
    }

    /** Pictures picked from the gallery, added in the order picked. */
    suspend fun addUris(uris: List<Uri>) {
        unreadable = false
        for (uri in uris) {
            reading++
            try {
                register(withContext(Dispatchers.IO) { capture.adopt(uri) })
            } finally {
                reading--
            }
        }
    }

    private suspend fun register(file: File?) {
        val corners = withContext(Dispatchers.Default) { file?.let { f -> preview(f.path)?.let(ScanCaptureImage::detect) } }
        if (file == null || corners == null) {
            unreadable = true
            return
        }
        draft = draft.add(file.path, corners)
        selected = draft.pages.last().id
    }

    /** The page edges the finder reads from the preview of [file] (the whole picture, pulled in, when it finds none). */
    fun found(file: String): ScanQuad? = preview(file)?.let(ScanCaptureImage::detect)

    /** Drops the preview of a page that was removed. */
    fun forget(file: String) {
        synchronized(this) { previews.remove(file) }
        File(file).delete()
    }

    fun release() {
        synchronized(this) { previews.clear() }
        capture.clear()
    }

    companion object {
        /** Longest side of the preview the corner editor and the result pane work from. */
        const val PREVIEW_SIDE = 1200
    }
}
