package com.xnotes.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.legal.ExhibitSeries
import com.xnotes.core.legal.StampAnchor
import com.xnotes.core.model.BoxStyle
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TextItem

@Composable
internal fun PdfPagesExhibitDialog(editor: Editor, page: Page, onDismiss: () -> Unit) {
    val prefix = stringResource(R.string.pdf_pages_exhibit_prefix) + " "
    val labels = remember(editor, page) {
        editor.pagesSnapshot().flatMap { it.items.filterIsInstance<TextItem>().map(TextItem::text) }
    }
    fun suggested(series: ExhibitSeries): String =
        series.next(labels.asSequence(), prefix)?.let(series::suffix).orEmpty()

    var series by remember { mutableStateOf(ExhibitSeries.LETTERS) }
    var suffix by remember { mutableStateOf(suggested(series)) }
    var error by remember { mutableStateOf(false) }
    val parsed = series.number(suffix.trim())
    val label = parsed?.let { prefix + series.suffix(it) }
    SheetDialog(
        title = stringResource(R.string.pdf_pages_exhibit),
        onDismiss = onDismiss,
        text = if (error) stringResource(R.string.pdf_pages_stamp_fit) else label,
        foot = {
            ConfirmButtons(stringResource(R.string.insert), onDismiss, enabled = label != null) {
                val frame = BoxStyle(
                    fill = Rgba(255, 255, 255, 255), border = Rgba(0, 0, 0, 255),
                    borderWidth = 1.5, corner = 5.0,
                )
                if (editor.placePdfLabels(listOf(page to checkNotNull(label)), StampAnchor.TOP_RIGHT, 14.0, frame)) {
                    onDismiss()
                } else {
                    error = true
                }
            }
        },
    ) {
        Row {
            SheetButton(
                stringResource(R.string.pdf_pages_exhibit_letters), Modifier.weight(1f),
                if (series == ExhibitSeries.LETTERS) ButtonKind.CHOICE else ButtonKind.PLAIN,
            ) {
                series = ExhibitSeries.LETTERS
                suffix = suggested(series)
            }
            SheetButton(
                stringResource(R.string.pdf_pages_exhibit_numbers), Modifier.weight(1f),
                if (series == ExhibitSeries.NUMBERS) ButtonKind.CHOICE else ButtonKind.PLAIN,
            ) {
                series = ExhibitSeries.NUMBERS
                suffix = suggested(series)
            }
        }
        DialogField(suffix, { suffix = it.uppercase().take(10) }, label = stringResource(R.string.pdf_pages_exhibit_suffix))
    }
}
