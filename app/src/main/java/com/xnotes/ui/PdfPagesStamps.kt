package com.xnotes.ui

import androidx.annotation.StringRes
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
import com.xnotes.R
import com.xnotes.core.legal.BatesNumbering
import com.xnotes.core.legal.StampAnchor
import com.xnotes.core.legal.pageStampText
import com.xnotes.core.legal.parsePageRange
import com.xnotes.core.legal.PdfBatchKind
import com.xnotes.core.legal.PdfMarkSource
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Page
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.time.LocalDate

@Composable
internal fun PdfPagesStampDialog(
    editor: Editor,
    page: Page,
    startInBates: Boolean = false,
    onDismiss: () -> Unit,
) {
    val pages = remember(editor, page) { editor.pagesSnapshot() }
    var bates by remember { mutableStateOf(startInBates) }
    var text by remember { mutableStateOf("") }
    var includeDate by remember { mutableStateOf(false) }
    val date = remember { LocalDate.now() }
    val stamp = pageStampText(text, date.takeIf { includeDate })
    var prefix by remember { mutableStateOf("") }
    var start by remember { mutableStateOf("1") }
    var digits by remember { mutableStateOf("6") }
    var size by remember { mutableStateOf("12") }
    var ink by remember { mutableStateOf(Rgba(0, 0, 0)) }
    var underline by remember { mutableStateOf(false) }
    var range by remember { mutableStateOf((editor.pageIndexOf(page) + 1).toString()) }
    var anchor by remember { mutableStateOf(StampAnchor.BOTTOM_RIGHT) }
    var picking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }

    val indices = if (range.isBlank()) pages.indices else parsePageRange(range, pages.size)
    val pointSize = size.toDoubleOrNull()?.takeIf { it in 6.0..72.0 }
    val first = start.toLongOrNull()?.takeIf { it >= 0 }
    val padding = digits.toIntOrNull()?.takeIf { it in 1..18 }
    val numbering = if (first != null && padding != null) BatesNumbering(prefix, first, padding) else null
    val valid = indices != null && pointSize != null && if (bates) {
        numbering?.covers(indices.count()) == true
    } else {
        stamp.isNotEmpty()
    }
    SheetDialog(
        title = stringResource(if (bates) R.string.pdf_pages_bates else R.string.pdf_pages_stamp),
        onDismiss = onDismiss,
        text = if (error) stringResource(R.string.pdf_pages_stamp_fit) else null,
        foot = {
            ConfirmButtons(stringResource(R.string.apply), onDismiss, enabled = valid) {
                val labels = checkNotNull(indices).mapIndexed { offset, index ->
                    pages[index] to if (bates) checkNotNull(numbering).label(offset) else stamp
                }
                val source = PdfMarkSource(
                    kind = if (bates) PdfBatchKind.BATES else PdfBatchKind.STAMP,
                    text = if (bates) prefix else stamp, first = first ?: 1, digits = padding ?: 6,
                    sizePt = checkNotNull(pointSize), colour = ink, underline = underline, anchor = anchor,
                )
                if (editor.placePdfLabels(labels, anchor, checkNotNull(pointSize), source = source)) onDismiss() else error = true
            }
        },
    ) {
        val previewPage = indices?.firstOrNull()?.let { pages.getOrNull(it) } ?: page
        val previewText = if (bates) numbering?.label(0).orEmpty() else stamp
        if (previewText.isNotEmpty()) {
            PdfMarksPreview(previewPage, editor.state.document.dpi,
                listOf(PreviewMark(previewText, anchor, pointSize ?: 12.0, ink, underline)), null)
        }
        Row {
            SheetButton(stringResource(R.string.pdf_pages_stamp), Modifier.weight(1f), if (!bates) ButtonKind.CHOICE else ButtonKind.PLAIN) { bates = false }
            SheetButton(stringResource(R.string.pdf_pages_bates), Modifier.weight(1f), if (bates) ButtonKind.CHOICE else ButtonKind.PLAIN) { bates = true }
        }
        if (bates) {
            DialogField(prefix, { prefix = it.take(100) }, label = stringResource(R.string.pdf_pages_bates_prefix))
            DialogField(start, { start = it }, label = stringResource(R.string.pdf_pages_bates_start))
            DialogField(digits, { digits = it }, label = stringResource(R.string.pdf_pages_bates_digits))
        } else {
            DialogField(text, { text = it.take(160) }, label = stringResource(R.string.pdf_pages_stamp_text))
            val presets = listOf(
                R.string.pdf_tools_stamp_received, R.string.pdf_tools_stamp_filed,
                R.string.pdf_pages_confidential, R.string.pdf_pages_draft, R.string.pdf_tools_stamp_copy,
            )
            Column {
                for (preset in presets) {
                    val label = stringResource(preset)
                    PdfPagesChoice(label, text == label) { text = label }
                }
            }
            PdfPagesChoice(stringResource(R.string.pdf_tools_include_date, date.toString()), includeDate) {
                includeDate = !includeDate
            }
        }
        DialogField(range, { range = it }, label = stringResource(R.string.pdf_pages_range_all))
        DialogField(size, { size = it }, label = stringResource(R.string.pdf_pages_stamp_size))
        PdfMarkColor(ink) { ink = it }
        PdfPagesChoice(stringResource(R.string.underline), underline) { underline = !underline }
        if (bates && numbering != null && indices != null && numbering.covers(indices.count())) {
            val initial = numbering.label(0)
            val preview = if (indices.first == indices.last) initial else stringResource(
                R.string.pdf_tools_bates_preview_range, initial, numbering.label(indices.count() - 1),
            )
            Text(
                stringResource(R.string.pdf_tools_bates_preview, preview),
                color = LocalPalette.current.text.toComposeColor(),
            )
        }
        SheetButton(stringResource(anchor.label), Modifier.fillMaxWidth()) { picking = !picking }
        if (picking) {
            for (option in StampAnchor.entries) {
                PdfPagesChoice(stringResource(option.label), option == anchor) {
                    anchor = option
                    picking = false
                }
            }
        }
    }
}

@get:StringRes
private val StampAnchor.label: Int
    get() = when (this) {
        StampAnchor.TOP_LEFT -> R.string.pdf_pages_top_left
        StampAnchor.TOP_CENTER -> R.string.pdf_pages_top_center
        StampAnchor.TOP_RIGHT -> R.string.pdf_pages_top_right
        StampAnchor.BOTTOM_LEFT -> R.string.pdf_pages_bottom_left
        StampAnchor.BOTTOM_CENTER -> R.string.pdf_pages_bottom_center
        StampAnchor.BOTTOM_RIGHT -> R.string.pdf_pages_bottom_right
    }
