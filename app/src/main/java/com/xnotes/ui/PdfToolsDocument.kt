package com.xnotes.ui

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.platform.PdfPageOps
import com.xnotes.platform.PdfOcr
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val ocrLock = Mutex()

@Composable
internal fun PdfToolsOcrDialog(editor: Editor, index: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ocr = remember(context) { PdfOcr(context.applicationContext) }
    val available = remember(ocr) { ocr.available() }
    val target = editor.pdfEditTarget(index)
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var result by remember { mutableStateOf<String?>(null) }

    val status = when {
        failed -> stringResource(R.string.pdf_tools_ocr_failed)
        !available -> stringResource(R.string.pdf_tools_ocr_missing)
        target == null -> stringResource(R.string.pdf_tools_source_page)
        busy -> progress?.let { stringResource(R.string.pdf_tools_ocr_progress, it.first, it.second) }
            ?: stringResource(R.string.pdf_tools_ocr_preparing)
        result?.isEmpty() == true -> stringResource(R.string.pdf_tools_ocr_empty)
        result == null -> stringResource(R.string.pdf_tools_ocr_help)
        else -> null
    }
    val close: () -> Unit = { if (!busy) onDismiss() }
    SheetDialog(
        title = stringResource(R.string.pdf_tools_ocr),
        text = status,
        onDismiss = close,
        foot = {
            if (!busy && available && target != null && result == null) {
                ConfirmButtons(stringResource(R.string.pdf_tools_ocr), close) {
                    failed = false
                    busy = true
                    progress = null
                    scope.launch {
                        val text = withContext(Dispatchers.IO) {
                            ocrLock.withLock {
                                runCatching {
                                    ensureActive()
                                    val key = PdfPageOps.contentHash(target.first)
                                    val pages = ocr.run(target.first, key) { done, count ->
                                        ensureActive()
                                        progress = done to count
                                    }
                                    pages[target.second].joinToString(" ") { it.text }
                                }.getOrNull()
                            }
                        }
                        failed = text == null
                        result = text
                        busy = false
                    }
                }
            } else if (!busy) {
                SheetButton(stringResource(R.string.done), onClick = close)
            }
        },
    ) {
        result?.takeIf(String::isNotEmpty)?.let { text ->
            SelectionContainer { Text(text, color = LocalPalette.current.text.toComposeColor()) }
        }
    }
}

@Composable
internal fun PdfToolsPasswordDialog(editor: Editor, onDismiss: () -> Unit) =
    PdfPasswordTool(editor, onDismiss)
