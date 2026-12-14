package com.xnotes.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.legal.parsePageRange
import com.xnotes.core.model.Page
import com.xnotes.platform.PdfKit

@Composable
internal fun PdfToolsEditEntry(editor: Editor, index: Int, redact: Boolean, onDismiss: () -> Unit) {
    if (!PdfKit.available || editor.pdfEditTarget(index) == null) {
        SheetDialog(
            title = stringResource(if (redact) R.string.pdf_tools_redact else R.string.pdf_tools_edit_text),
            text = stringResource(if (PdfKit.available) R.string.pdf_tools_source_page else R.string.pdf_tools_engine_missing),
            onDismiss = onDismiss,
            foot = { SheetButton(stringResource(R.string.done), onClick = onDismiss) },
        )
    } else {
        LaunchedEffect(editor, index, redact) {
            editor.openPdfToolsEditor(index, redact)
            onDismiss()
        }
    }
}

@Composable
internal fun PdfToolsRotateDialog(editor: Editor, page: Page, onDismiss: () -> Unit) {
    var turns by remember { mutableIntStateOf(1) }
    PdfToolsRangeDialog(
        editor, page, R.string.pdf_tools_rotate, onDismiss,
        apply = { editor.rotatePages(it, turns) },
    ) {
        PdfPagesChoice(stringResource(R.string.rotate_right), turns == 1) { turns = 1 }
        PdfPagesChoice(stringResource(R.string.rotate_left), turns == 3) { turns = 3 }
        PdfPagesChoice(stringResource(R.string.rotate_upside_down), turns == 2) { turns = 2 }
    }
}

@Composable
internal fun PdfToolsDeleteDialog(editor: Editor, page: Page, onDismiss: () -> Unit) {
    PdfToolsRangeDialog(
        editor, page, R.string.pdf_tools_delete, onDismiss, delete = true,
        apply = editor::deletePages,
    )
}

@Composable
private fun PdfToolsRangeDialog(
    editor: Editor,
    page: Page,
    @StringRes title: Int,
    onDismiss: () -> Unit,
    delete: Boolean = false,
    apply: (List<Int>) -> Unit,
    content: @Composable () -> Unit = {},
) {
    var range by remember(page) { mutableStateOf((editor.pageIndexOf(page) + 1).toString()) }
    val indices = parsePageRange(range, editor.pageCount)
    val emptyDocument = delete && indices?.count() == editor.pageCount
    SheetDialog(
        title = stringResource(title),
        text = if (emptyDocument) stringResource(R.string.err_keep_one_page) else null,
        onDismiss = onDismiss,
        foot = {
            ConfirmButtons(
                stringResource(if (delete) R.string.delete else R.string.apply), onDismiss,
                kind = if (delete) ButtonKind.DESTROY else ButtonKind.CONFIRM,
                enabled = indices != null && !emptyDocument,
            ) {
                apply(checkNotNull(indices).toList())
                onDismiss()
            }
        },
    ) {
        DialogField(range, { range = it }, label = stringResource(R.string.pdf_tools_range))
        content()
    }
}
