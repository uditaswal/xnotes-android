package com.xnotes.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.xnotes.core.util.NameTemplate
import com.xnotes.platform.PdfOcr
import com.xnotes.platform.PdfPageOps
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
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
internal fun PdfToolsPasswordDialog(editor: Editor, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val document = remember(editor) { editor.state.document }
    val version = remember(editor) { editor.contentVersion }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null) {
            busy = false
        } else {
            val secret = password
            password = ""
            confirmation = ""
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    val stopped = {
                        !isActive ||
                            editor.state.document !== document || editor.contentVersion != version
                    }
                    PdfPageOps.saveProtectedCopy(context, uri, secret, stopped) { out ->
                        editor.exportPagesToPdf(document.pages.indices.toList(), out, isCancelled = stopped)
                    }
                }
                busy = false
                if (saved) {
                    editor.message = context.getString(R.string.pdf_tools_password_saved)
                    onDismiss()
                } else {
                    failed = true
                }
            }
        }
    }
    val close: () -> Unit = { if (!busy) onDismiss() }
    val valid = password.isNotBlank() && password == confirmation &&
        password.toByteArray(Charsets.UTF_8).size <= 127
    SheetDialog(
        title = stringResource(R.string.pdf_tools_password),
        text = stringResource(when {
            failed -> R.string.pdf_tools_password_failed
            busy -> R.string.pdf_tools_password_saving
            else -> R.string.pdf_tools_password_help
        }),
        onDismiss = close,
        foot = {
            if (!busy) {
                ConfirmButtons(stringResource(R.string.pdf_tools_password_save), close, enabled = valid) {
                    failed = false
                    busy = true
                    picker.launch(NameTemplate.sanitize(editor.title).take(100) + "-protected.pdf")
                }
            }
        },
    ) {
        if (!busy) {
            DialogField(password, { password = it }, label = stringResource(R.string.pdf_tools_password), password = true)
            DialogField(
                confirmation, { confirmation = it },
                label = stringResource(R.string.pdf_tools_password_repeat),
                password = true,
            )
        }
    }
}
