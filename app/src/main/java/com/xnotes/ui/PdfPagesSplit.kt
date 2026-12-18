package com.xnotes.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.core.legal.parseSplitRanges
import com.xnotes.platform.PdfPageOps
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PdfPagesSplitDialog(editor: Editor, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version = remember(editor) { editor.contentVersion }
    val count = remember(editor) { editor.pageCount }
    var input by remember { mutableStateOf("") }
    var requested by remember { mutableStateOf<List<IntRange>?>(null) }
    var part by remember { mutableIntStateOf(0) }
    val cancel = remember { AtomicBoolean(false) }
    val ranges = parseSplitRanges(input, count)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        val selected = requested
        if (folder == null || selected == null || editor.contentVersion != version) {
            requested = null
        } else {
            val title = editor.title
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    val active = { isActive }
                    val stopped = { cancel.get() || !active() || editor.contentVersion != version }
                    PdfPageOps.split(context, folder, title, editor.browseRoot, selected, stopped, { part = it }) { range, out ->
                        editor.exportPagesToPdf(range.toList(), out, isCancelled = stopped)
                    }
                }
                val message = when (result) {
                    PdfPageOps.Result.SAVED -> context.getString(R.string.pdf_pages_split_done, selected.size)
                    PdfPageOps.Result.FAILED -> context.getString(R.string.pdf_pages_split_failed)
                    PdfPageOps.Result.INCOMPLETE_CLEANUP -> context.getString(R.string.pdf_pages_split_cleanup)
                    PdfPageOps.Result.CANCELLED -> null
                }
                if (message != null) editor.message = message
                onDismiss()
            }
        }
    }
    val pending = requested
    if (pending == null) {
        SheetDialog(
            title = stringResource(R.string.pdf_pages_split),
            onDismiss = onDismiss,
            text = stringResource(R.string.pdf_pages_split_help),
            foot = {
                ConfirmButtons(stringResource(R.string.pdf_pages_split_folder), onDismiss, enabled = ranges != null) {
                    requested = ranges
                    picker.launch(null)
                }
            },
        ) {
            DialogField(input, { input = it }, label = stringResource(R.string.pdf_pages_split_ranges))
        }
    } else {
        SheetDialog(
            title = stringResource(R.string.pdf_pages_split),
            onDismiss = { cancel.set(true) },
            text = if (part > 0) stringResource(R.string.pdf_pages_split_progress, part, pending.size) else null,
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            foot = { SheetButton(stringResource(R.string.cancel)) { cancel.set(true) } },
        )
    }
}
