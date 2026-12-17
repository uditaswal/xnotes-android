package com.xnotes.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.legal.PdfBatchKind
import com.xnotes.core.legal.PdfMarkSource
import com.xnotes.core.legal.tagPdfMarks
import com.xnotes.core.model.Rgba
import com.xnotes.core.legal.BatesNumbering
import com.xnotes.core.legal.MarkSlot
import com.xnotes.core.legal.PageNumberFormat
import com.xnotes.core.legal.PageParity
import com.xnotes.core.legal.PageSelection
import com.xnotes.core.legal.PlacedMark
import com.xnotes.core.legal.StampAnchor
import com.xnotes.core.legal.parsePageRange
import com.xnotes.core.legal.planHeaderFooter
import com.xnotes.core.legal.planPageNumbers
import com.xnotes.core.model.Page
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The three tools that write the same kind of page mark. */
internal enum class PdfMarkKind { WATERMARK, HEADER_FOOTER, PAGE_NUMBERS }

internal val headerFooterSlots = listOf(
    StampAnchor.TOP_LEFT to R.string.pdf_marks_header_left,
    StampAnchor.TOP_CENTER to R.string.pdf_marks_header_centre,
    StampAnchor.TOP_RIGHT to R.string.pdf_marks_header_right,
    StampAnchor.BOTTOM_LEFT to R.string.pdf_marks_footer_left,
    StampAnchor.BOTTOM_CENTER to R.string.pdf_marks_footer_centre,
    StampAnchor.BOTTOM_RIGHT to R.string.pdf_marks_footer_right,
)

internal val numberFormats = listOf(
    PageNumberFormat.PLAIN to R.string.pdf_marks_format_plain,
    PageNumberFormat.PAGE_N to R.string.pdf_marks_format_page_n,
    PageNumberFormat.PAGE_N_OF_M to R.string.pdf_marks_format_page_n_of_m,
    PageNumberFormat.DASHED to R.string.pdf_marks_format_dashed,
    PageNumberFormat.ROMAN_LOWER to R.string.pdf_marks_format_roman_lower,
    PageNumberFormat.ROMAN_UPPER to R.string.pdf_marks_format_roman_upper,
)

private val numberAnchors = listOf(
    StampAnchor.BOTTOM_CENTER to R.string.pdf_pages_bottom_center,
    StampAnchor.BOTTOM_RIGHT to R.string.pdf_pages_bottom_right,
    StampAnchor.BOTTOM_LEFT to R.string.pdf_pages_bottom_left,
    StampAnchor.TOP_CENTER to R.string.pdf_pages_top_center,
    StampAnchor.TOP_RIGHT to R.string.pdf_pages_top_right,
    StampAnchor.TOP_LEFT to R.string.pdf_pages_top_left,
)

/**
 * One dialog for watermarks, headers and footers, and page numbers. It shares a live preview of
 * the first marked page, and Apply adds the marks as real page items in one undo step.
 */
@Composable
internal fun PdfPagesMarksDialog(editor: Editor, page: Page, kind: PdfMarkKind, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pages = remember(editor, page) { editor.pagesSnapshot() }
    val dpi = editor.state.document.dpi
    val date = remember { LocalDate.now() }

    var range by remember { mutableStateOf("") }
    var parity by remember { mutableStateOf(PageParity.ALL) }
    var skipFirst by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf("10") }
    var opacity by remember { mutableStateOf("25") }
    var ink by remember(kind) { mutableStateOf(if (kind == PdfMarkKind.WATERMARK) Rgba(110, 110, 110) else Rgba(0, 0, 0)) }
    var underline by remember { mutableStateOf(false) }
    var watermarkSize by remember { mutableStateOf("100") }
    var error by remember { mutableStateOf<Int?>(null) }

    // Watermark
    var useImage by remember { mutableStateOf(false) }
    var words by remember { mutableStateOf(context.getString(R.string.pdf_pages_draft)) }
    var diagonal by remember { mutableStateOf(true) }
    var picture by remember { mutableStateOf<ByteArray?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            picture = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (picture == null) editor.message = context.getString(R.string.err_read_image)
        }
    }

    // Header and footer
    val slotText = remember { mutableStateOf(headerFooterSlots.associate { it.first to "" }) }
    var batesPrefix by remember { mutableStateOf("") }

    // Page numbers
    var format by remember { mutableStateOf(PageNumberFormat.PLAIN) }
    var anchor by remember { mutableStateOf(StampAnchor.BOTTOM_CENTER) }
    var first by remember { mutableStateOf("1") }

    val indices = if (range.isBlank()) null else parsePageRange(range, pages.size)
    val rangeValid = range.isBlank() || indices != null
    val selection = PageSelection(indices, parity, skipFirst)
    val pointSize = size.toDoubleOrNull()?.takeIf { it in 6.0..72.0 }
    val percent = opacity.toIntOrNull()?.takeIf { it in 5..100 }
    val firstNumber = first.toIntOrNull()?.takeIf { it in 0..99999 }

    val watermark = if (kind == PdfMarkKind.WATERMARK && percent != null) {
        val art = if (useImage) picture?.let { WatermarkArt.Picture(it) } else words.trim().takeIf { it.isNotEmpty() }?.let { WatermarkArt.Words(it) }
        art?.let { WatermarkLook(it, diagonal, percent / 100.0, ink, underline, watermarkSize.toDoubleOrNull() ?: 100.0) }
    } else {
        null
    }
    val planned: List<PlacedMark> = when (kind) {
        PdfMarkKind.WATERMARK -> emptyList()
        PdfMarkKind.HEADER_FOOTER -> planHeaderFooter(
            slots = headerFooterSlots.map { MarkSlot((slotText.value[it.first] ?: ""), it.first) },
            selection = selection, pageCount = pages.size, fileName = editor.title, date = date,
            bates = BatesNumbering(batesPrefix, 1, 6),
        )
        PdfMarkKind.PAGE_NUMBERS -> planPageNumbers(format, anchor, selection, pages.size, firstNumber ?: 1)
    }
    val targets = selection.pages(pages.size)
    val valid = rangeValid && targets.isNotEmpty() && when (kind) {
        PdfMarkKind.WATERMARK -> watermark != null && (useImage || watermarkSize.toDoubleOrNull()?.let { it in 6.0..120.0 } == true)
        PdfMarkKind.HEADER_FOOTER -> pointSize != null && planned.isNotEmpty()
        PdfMarkKind.PAGE_NUMBERS -> pointSize != null && firstNumber != null
    }
    val previewIndex = targets.firstOrNull() ?: pages.indexOf(page).coerceAtLeast(0)

    SheetDialog(
        title = stringResource(kind.title),
        onDismiss = onDismiss,
        text = error?.let { stringResource(it) },
        foot = {
            ConfirmButtons(stringResource(R.string.apply), onDismiss, enabled = valid) {
                val source = PdfMarkSource(
                    kind = when (kind) {
                        PdfMarkKind.WATERMARK -> PdfBatchKind.TEXT_WATERMARK
                        PdfMarkKind.HEADER_FOOTER -> PdfBatchKind.HEADER_FOOTER
                        PdfMarkKind.PAGE_NUMBERS -> PdfBatchKind.PAGE_NUMBERS
                    },
                    text = if (kind == PdfMarkKind.HEADER_FOOTER) batesPrefix else words,
                    slots = slotText.value, format = format, anchor = anchor,
                    first = (firstNumber ?: 1).toLong(), sizePt = if (kind == PdfMarkKind.WATERMARK) (watermarkSize.toDoubleOrNull() ?: 100.0) else checkNotNull(pointSize),
                    colour = ink, underline = underline, diagonal = diagonal,
                    opacity = (percent ?: 25) / 100.0, date = date.toString(), fileName = editor.title,
                )
                val added = editor.placePdfMarkItems { measurer, dir ->
                    val items = when (kind) {
                        PdfMarkKind.WATERMARK -> buildWatermarkItems(pages, targets, checkNotNull(watermark), measurer, dir)
                        else -> buildTextMarkItems(editor, pages, planned, checkNotNull(pointSize), measurer, source)
                    } ?: return@placePdfMarkItems null
                    if (kind != PdfMarkKind.WATERMARK || !useImage) {
                        val anchors = if (kind == PdfMarkKind.WATERMARK) List(items.size) { StampAnchor.TOP_CENTER } else planned.map { it.anchor }
                        tagPdfMarks(items, source, pages, targets, anchors)
                    }
                    items
                }
                if (added) onDismiss() else error = R.string.pdf_marks_failed
            }
        },
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.pdf_marks_preview), color = LocalPalette.current.textDim.toComposeColor())
            val shown = pages.getOrNull(previewIndex) ?: page
            val previewMarks = planned.filter { it.pageIndex == previewIndex }
                .map { PreviewMark(it.text, it.anchor, pointSize ?: 10.0, ink, underline) }
            PdfMarksPreview(shown, dpi, previewMarks, watermark)
        }
        when (kind) {
            PdfMarkKind.WATERMARK -> {
                Row {
                    SheetButton(stringResource(R.string.pdf_marks_text), Modifier.weight(1f), if (!useImage) ButtonKind.CHOICE else ButtonKind.PLAIN) { useImage = false }
                    SheetButton(stringResource(R.string.pdf_marks_image), Modifier.weight(1f), if (useImage) ButtonKind.CHOICE else ButtonKind.PLAIN) { useImage = true }
                }
                if (useImage) {
                    SheetButton(
                        stringResource(if (picture == null) R.string.pdf_marks_pick_image else R.string.pdf_marks_image_chosen),
                        Modifier.fillMaxWidth(),
                    ) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                } else {
                    DialogField(words, { words = it.take(60) }, label = stringResource(R.string.pdf_marks_custom_text))
                    Column {
                        for (preset in listOf(R.string.pdf_pages_draft, R.string.pdf_pages_confidential)) {
                            val label = stringResource(preset)
                            PdfPagesChoice(label, words == label) { words = label }
                        }
                    }
                }
                Row {
                    SheetButton(stringResource(R.string.pdf_marks_diagonal), Modifier.weight(1f), if (diagonal) ButtonKind.CHOICE else ButtonKind.PLAIN) { diagonal = true }
                    SheetButton(stringResource(R.string.pdf_marks_flat), Modifier.weight(1f), if (!diagonal) ButtonKind.CHOICE else ButtonKind.PLAIN) { diagonal = false }
                }
                DialogField(opacity, { opacity = it.take(3) }, label = stringResource(R.string.pdf_marks_opacity))
            }
            PdfMarkKind.HEADER_FOOTER -> {
                Text(stringResource(R.string.pdf_marks_tokens_hint), color = LocalPalette.current.textDim.toComposeColor())
                for ((slot, label) in headerFooterSlots) {
                    DialogField(
                        (slotText.value[slot] ?: ""),
                        { slotText.value = slotText.value + (slot to it.take(120)) },
                        label = stringResource(label),
                    )
                }
                if (slotText.value.values.any { "{bates}" in it }) {
                    DialogField(batesPrefix, { batesPrefix = it.take(100) }, label = stringResource(R.string.pdf_pages_bates_prefix))
                }
                DialogField(size, { size = it }, label = stringResource(R.string.pdf_marks_size))
            }
            PdfMarkKind.PAGE_NUMBERS -> {
                Text(stringResource(R.string.pdf_marks_format), color = LocalPalette.current.textDim.toComposeColor())
                Column {
                    for ((option, label) in numberFormats) {
                        PdfPagesChoice(stringResource(label), option == format) { format = option }
                    }
                }
                Text(stringResource(R.string.pdf_marks_position), color = LocalPalette.current.textDim.toComposeColor())
                Column {
                    for ((option, label) in numberAnchors) {
                        PdfPagesChoice(stringResource(label), option == anchor) { anchor = option }
                    }
                }
                DialogField(first, { first = it.take(5) }, label = stringResource(R.string.pdf_marks_start_number))
                DialogField(size, { size = it }, label = stringResource(R.string.pdf_marks_size))
            }
        }
        if (kind != PdfMarkKind.WATERMARK || !useImage) {
            PdfMarkColor(ink) { ink = it }
            PdfPagesChoice(stringResource(R.string.underline), underline) { underline = !underline }
            if (kind == PdfMarkKind.WATERMARK) {
                DialogField(watermarkSize, { watermarkSize = it }, label = stringResource(R.string.pdf_marks_watermark_size))
            }
        }
        DialogField(range, { range = it }, label = stringResource(R.string.pdf_marks_range))
        Row {
            for ((option, label) in parityChoices) {
                SheetButton(
                    stringResource(label), Modifier.weight(1f),
                    if (parity == option) ButtonKind.CHOICE else ButtonKind.PLAIN,
                ) { parity = option }
            }
        }
        if (kind != PdfMarkKind.WATERMARK) {
            PdfPagesChoice(stringResource(R.string.pdf_marks_skip_first), skipFirst) { skipFirst = !skipFirst }
        }
    }
}

private val parityChoices = listOf(
    PageParity.ALL to R.string.pdf_marks_parity_all,
    PageParity.ODD to R.string.pdf_marks_parity_odd,
    PageParity.EVEN to R.string.pdf_marks_parity_even,
)

@get:StringRes
private val PdfMarkKind.title: Int
    get() = when (this) {
        PdfMarkKind.WATERMARK -> R.string.pdf_tools_watermark
        PdfMarkKind.HEADER_FOOTER -> R.string.pdf_tools_header_footer
        PdfMarkKind.PAGE_NUMBERS -> R.string.pdf_tools_page_numbers
    }
