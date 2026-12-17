package com.xnotes.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import com.xnotes.R
import com.xnotes.core.legal.PdfBatchKind
import com.xnotes.core.legal.PdfMarkSource
import com.xnotes.core.model.CanvasItem
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Edit or remove the selected PDF mark, with an explicit scope for a whole batch. */
@Composable
internal fun PdfMarkEditDialog(editor: Editor, item: CanvasItem, deleting: Boolean, onDismiss: () -> Unit) {
    val tag = item.pdfMark ?: return
    val original = tag.source
    var whole by remember(item) { mutableStateOf(false) }
    var text by remember(item) { mutableStateOf(original.text) }
    var slots by remember(item) { mutableStateOf(original.slots) }
    var first by remember(item) { mutableStateOf(original.first.toString()) }
    var digits by remember(item) { mutableStateOf(original.digits.toString()) }
    var size by remember(item) { mutableStateOf(original.sizePt.toString()) }
    var colour by remember(item) { mutableStateOf(original.colour) }
    var underline by remember(item) { mutableStateOf(original.underline) }
    var diagonal by remember(item) { mutableStateOf(original.diagonal) }
    var format by remember(item) { mutableStateOf(original.format) }
    var opacity by remember(item) { mutableStateOf((original.opacity * 100).toInt().toString()) }
    var failed by remember(item) { mutableStateOf(false) }
    val maxSize = if (original.kind == PdfBatchKind.TEXT_WATERMARK) 120.0 else 72.0
    val points = size.toDoubleOrNull()?.takeIf { it in 6.0..maxSize }
    val start = first.toLongOrNull()?.takeIf { it in 0..(Long.MAX_VALUE - Int.MAX_VALUE) }
    val padding = digits.toIntOrNull()?.takeIf { it in 1..18 }
    val alpha = opacity.toIntOrNull()?.takeIf { it in 5..100 }
    val source = if (points != null && start != null && padding != null && alpha != null) original.copy(
        text = text, slots = slots, first = start, digits = padding, sizePt = points,
        colour = colour, underline = underline, diagonal = diagonal, format = format, opacity = alpha / 100.0,
    ) else null
    val hasText = when (original.kind) {
        PdfBatchKind.HEADER_FOOTER -> if (whole) slots.values.any { it.isNotBlank() } else slots[tag.anchor]?.isNotBlank() == true
        PdfBatchKind.PAGE_NUMBERS -> true
        PdfBatchKind.BATES -> true
        else -> text.isNotBlank()
    }
    SheetDialog(
        title = stringResource(if (deleting) R.string.pdf_mark_delete else R.string.pdf_mark_edit),
        onDismiss = onDismiss,
        text = if (failed) stringResource(R.string.pdf_marks_failed) else null,
        foot = {
            ConfirmButtons(stringResource(if (deleting) R.string.delete else R.string.apply), onDismiss,
                enabled = deleting || (source != null && hasText)) {
                if (editor.changePdfMarks(item, whole, if (deleting) null else source)) onDismiss() else failed = true
            }
        },
    ) {
        PdfPagesChoice(stringResource(R.string.pdf_mark_this), !whole) { whole = false }
        PdfPagesChoice(stringResource(R.string.pdf_mark_batch), whole) { whole = true }
        if (!deleting) {
            when (original.kind) {
                PdfBatchKind.HEADER_FOOTER -> {
                    for ((anchor, label) in headerFooterSlots) {
                        if (whole || anchor == tag.anchor) DialogField(slots[anchor].orEmpty(),
                            { slots = slots + (anchor to it.take(120)) }, label = stringResource(label))
                    }
                    if (slots.values.any { "{bates}" in it }) {
                        DialogField(text, { text = it.take(100) }, label = stringResource(R.string.pdf_pages_bates_prefix))
                        DialogField(first, { first = it }, label = stringResource(R.string.pdf_pages_bates_start))
                        DialogField(digits, { digits = it }, label = stringResource(R.string.pdf_pages_bates_digits))
                    }
                }
                PdfBatchKind.PAGE_NUMBERS -> {
                    for ((option, label) in numberFormats) {
                        PdfPagesChoice(stringResource(label), option == format) { format = option }
                    }
                    DialogField(first, { first = it }, label = stringResource(R.string.pdf_marks_start_number))
                }
                PdfBatchKind.BATES -> {
                    DialogField(text, { text = it.take(100) }, label = stringResource(R.string.pdf_pages_bates_prefix))
                    DialogField(first, { first = it }, label = stringResource(R.string.pdf_pages_bates_start))
                    DialogField(digits, { digits = it }, label = stringResource(R.string.pdf_pages_bates_digits))
                }
                else -> DialogField(text, { text = it.take(160) }, label = stringResource(R.string.pdf_marks_custom_text))
            }
            DialogField(size, { size = it }, label = stringResource(
                if (original.kind == PdfBatchKind.TEXT_WATERMARK) R.string.pdf_marks_watermark_size else R.string.pdf_marks_size,
            ))
            PdfMarkColor(colour) { colour = it }
            PdfPagesChoice(stringResource(R.string.underline), underline) { underline = !underline }
            if (original.kind == PdfBatchKind.TEXT_WATERMARK) {
                PdfPagesChoice(stringResource(R.string.pdf_marks_diagonal), diagonal) { diagonal = !diagonal }
                DialogField(opacity, { opacity = it.take(3) }, label = stringResource(R.string.pdf_marks_opacity))
            }
            val preview = source?.let { runCatching { it.words(tag) }.getOrNull() }.orEmpty()
            Column(Modifier.fillMaxWidth()) {
                Text(preview, color = colour.toComposeColor(),
                    textDecoration = if (underline) TextDecoration.Underline else TextDecoration.None)
            }
        }
    }
}
