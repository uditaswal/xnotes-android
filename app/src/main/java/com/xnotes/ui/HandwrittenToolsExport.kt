package com.xnotes.ui

import android.content.Context
import com.xnotes.core.pdf.PdfCompressPreset
import com.xnotes.platform.PdfCompress
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** Render a separate PDF and compress it. The source note is never saved or rebound here. */
internal fun exportCompressedHandwrittenPdf(
    context: Context,
    editor: Editor,
    preset: PdfCompressPreset,
    out: OutputStream,
    progress: (Int, Int) -> Unit,
    cancelled: () -> Boolean,
) {
    val input = File.createTempFile("handwritten-", ".pdf", context.cacheDir)
    val output = File.createTempFile("handwritten-small-", ".pdf", context.cacheDir)
    try {
        input.outputStream().use { editor.exportPdf(it, progress, cancelled) }
        if (cancelled()) throw IOException("Export cancelled")
        val control = IntArray(2)
        val result = runBlocking {
            val watcher = launch(Dispatchers.Default) {
                while (isActive) {
                    if (cancelled()) control[0] = 1
                    delay(50)
                }
            }
            try {
                PdfCompress.compress(input, output, null, preset, control)
            } finally {
                watcher.cancelAndJoin()
            }
        }
        if (cancelled() || result !is PdfCompress.Outcome.Ok) throw IOException("PDF compression failed")
        output.inputStream().use { it.copyTo(out) }
    } finally {
        input.delete()
        output.delete()
    }
}
