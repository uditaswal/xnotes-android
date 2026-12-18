package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.platform.OcrWord
import com.xnotes.platform.PdfOcr
import com.xnotes.platform.PdfPageOps
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class OcrPhase { IDLE, BUSY, DONE, FAILED }

/**
 * PDF tools, Recognise text: reads this page or all pages of the open PDF, with a progress bar and
 * a Stop button. The words go to the open PDF's text, so selecting, copying and searching use them,
 * and are kept beside the app's own files so the PDF itself is left as it was.
 */
@Composable
internal fun PdfToolsOcrDialog(editor: Editor, index: Int, allPages: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ocr = remember(context) { PdfOcr(context.applicationContext) }
    val available = remember(ocr) { ocr.available() }
    val target = editor.pdfEditTarget(index)
    var all by remember { mutableStateOf(allPages && editor.pageCount > 1) }
    var phase by remember { mutableStateOf(OcrPhase.IDLE) }
    var progress by remember { mutableStateOf(0 to 0) }
    var words by remember { mutableIntStateOf(0) }
    val stop = remember { AtomicBoolean(false) }
    var stopping by remember { mutableStateOf(false) }
    val busy = phase == OcrPhase.BUSY
    val canRun = (phase == OcrPhase.IDLE || phase == OcrPhase.FAILED) && available && target != null

    val status = when {
        phase == OcrPhase.FAILED -> stringResource(R.string.ocr_failed)
        !available -> stringResource(R.string.pdf_tools_ocr_missing)
        target == null -> stringResource(R.string.pdf_tools_source_page)
        stopping -> stringResource(R.string.ocr_stopping)
        busy -> stringResource(R.string.ocr_progress, minOf(progress.first + 1, progress.second.coerceAtLeast(1)), progress.second.coerceAtLeast(1))
        phase == OcrPhase.DONE && words == 0 -> stringResource(R.string.ocr_nothing)
        phase == OcrPhase.DONE -> stringResource(R.string.ocr_done, words)
        else -> stringResource(R.string.ocr_help)
    }
    val close: () -> Unit = { if (!busy) onDismiss() }
    SheetDialog(
        title = stringResource(R.string.pdf_tools_ocr),
        text = status,
        onDismiss = close,
        foot = {
            when {
                busy -> SheetButton(stringResource(R.string.ocr_stop), enabled = !stopping) {
                    stopping = true
                    stop.set(true)
                }
                canRun && target != null ->
                    ConfirmButtons(stringResource(R.string.ocr_run), close) {
                        val (file, pdfPage) = target
                        stop.set(false)
                        stopping = false
                        progress = 0 to 0
                        phase = OcrPhase.BUSY
                        val source = editor.ocrSource
                        val doc = editor.state.document
                        val protected = PdfPasswordSessions[doc]?.protection != null
                        scope.launch {
                            val pages = withContext(Dispatchers.IO) {
                                val job = currentCoroutineContext()
                                runCatching {
                                    // The words of a protected PDF or a locked note are not kept in plain text.
                                    val keep = !protected && doc.path?.let { com.xnotes.platform.VaultFiles.isLocked(context, it) } != true
                                    ocr.run(file, PdfPageOps.contentHash(file), if (all) null else setOf(pdfPage),
                                        isCancelled = { stop.get() || !job.isActive }, keep = keep, sourceUri = doc.path,
                                    ) { done, count -> progress = done to count }
                                }.getOrNull()
                            }
                            if (pages == null) {
                                phase = OcrPhase.FAILED
                            } else {
                                if (editor.ocrSource === source) editor.applyOcrWords(pages)
                                words = if (all) pages.sumOf { it.size } else pages.getOrNull(pdfPage)?.size ?: 0
                                phase = OcrPhase.DONE
                            }
                        }
                    }
                else -> SheetButton(stringResource(R.string.done), onClick = close)
            }
        },
    ) {
        if (canRun && editor.pageCount > 1) {
            PdfPagesChoice(stringResource(R.string.ocr_scope_page), !all) { all = false }
            PdfPagesChoice(stringResource(R.string.ocr_scope_all), all) { all = true }
        }
        if (busy) {
            val palette = LocalPalette.current
            val fraction = if (progress.second > 0) progress.first.toFloat() / progress.second else 0f
            Box(
                Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                    .background(palette.border.toComposeColor()).testTag("ocr-progress"),
            ) {
                Box(
                    Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight()
                        .background(palette.accent.toComposeColor()),
                )
            }
        }
    }
}

/**
 * Called when a PDF has been opened: puts back the words an earlier OCR run read, or, for a PDF
 * with no text layer that was never offered, shows the one-time "make it searchable?" chip.
 */
internal fun Editor.ocrOnOpen() {
    if (VaultPdfOwners.contains(state.document)) return
    val file = state.document.pdfFile ?: return
    val src = ocrSource ?: return
    autosaveScope.launch {
        val found = withContext(Dispatchers.IO) { runCatching { OcrProbe.look(appContext, file, src) }.getOrNull() }
        if (found == null || ocrSource !== src) return@launch
        found.pages?.let { applyOcrWords(it) }
        if (found.offer) say(
            appContext.getString(R.string.ocr_offer),
            appContext.getString(R.string.ocr_offer_action) to { pdfOcrRequested = true },
        )
    }
}

/** What opening a PDF found out about its text: words read before, and whether to offer reading it. */
internal class OcrFound(val pages: List<List<OcrWord>>?, val offer: Boolean)

internal object OcrProbe {
    private const val OFFERED = "ocr_offered"
    private const val PROBE_PAGES = 3

    /** IO. Looks for words kept from an earlier run, else judges whether the PDF is scanned. */
    fun look(context: android.content.Context, file: File, src: com.xnotes.platform.PdfSource): OcrFound? {
        val ocr = PdfOcr(context)
        val kept = !PdfOcr.folder(context).list().isNullOrEmpty()
        val key by lazy { PdfPageOps.contentHash(file) }
        if (kept) ocr.cached(key)?.takeIf { p -> p.any { it.isNotEmpty() } }?.let { return OcrFound(it, false) }
        if (!ocr.available()) return null
        val count = src.pageCount
        if (count == 0 || (0 until minOf(count, PROBE_PAGES)).any { src.searchText(it)?.text?.isNotBlank() == true }) return null
        val prefs = context.getSharedPreferences("ocr_offers", android.content.Context.MODE_PRIVATE)
        val seen = prefs.getStringSet(OFFERED, emptySet()).orEmpty()
        if (key in seen) return null
        prefs.edit().putStringSet(OFFERED, seen + key).apply()
        return OcrFound(null, true)
    }
}
