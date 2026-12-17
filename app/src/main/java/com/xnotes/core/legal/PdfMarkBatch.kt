package com.xnotes.core.legal

import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.Rgba
import java.time.LocalDate
import java.util.UUID

/** The tools whose marks can be edited together after a document is reopened. */
enum class PdfBatchKind { STAMP, BATES, HEADER_FOOTER, PAGE_NUMBERS, TEXT_WATERMARK }

/** The settings used to create a set of PDF marks. */
data class PdfMarkSource(
    val kind: PdfBatchKind,
    val text: String = "",
    val slots: Map<StampAnchor, String> = emptyMap(),
    val format: PageNumberFormat = PageNumberFormat.PLAIN,
    val anchor: StampAnchor = StampAnchor.BOTTOM_RIGHT,
    val first: Long = 1,
    val digits: Int = 6,
    val sizePt: Double = 12.0,
    val colour: Rgba = Rgba(0, 0, 0),
    val underline: Boolean = false,
    val diagonal: Boolean = false,
    val opacity: Double = 1.0,
    val date: String = "",
    val fileName: String = "",
) {
    /** The words for one member, using the original page and sequence numbers. */
    fun words(tag: PdfMarkTag): String = when (kind) {
        PdfBatchKind.BATES -> BatesNumbering(text, first.coerceAtLeast(0), digits.coerceIn(1, 18)).label(tag.sequence)
        PdfBatchKind.PAGE_NUMBERS -> format.format((first + tag.page - 1).coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), tag.pages)
        PdfBatchKind.HEADER_FOOTER -> {
            val day = runCatching { LocalDate.parse(date) }.getOrDefault(LocalDate.MIN)
            val bates = BatesNumbering(text, first.coerceAtLeast(0), digits.coerceIn(1, 18)).label(tag.sequence)
            expandMarkTokens(slots[tag.anchor].orEmpty(), MarkContext(tag.page, tag.pages, day, fileName, bates))
        }
        else -> text
    }
}

/** One member's position in a batch. The id is independent of ordinary canvas groups. */
data class PdfMarkTag(
    val id: String,
    val source: PdfMarkSource,
    val page: Int,
    val pages: Int,
    val sequence: Int,
    val anchor: StampAnchor,
)

/** Give copied marks new batch ids while keeping copied members together. */
object PdfMarkBatches {
    fun copyIds(items: Iterable<CanvasItem>) {
        val ids = HashMap<String, String>()
        for (item in items) {
            val tag = item.pdfMark ?: continue
            item.pdfMark = tag.copy(id = ids.getOrPut(tag.id) { UUID.randomUUID().toString() })
        }
    }

    /** Only unlocked members of the selected batch may be changed together. */
    fun members(selected: CanvasItem, all: Iterable<CanvasItem>, whole: Boolean): List<CanvasItem> {
        val tag = selected.pdfMark ?: return emptyList()
        if (selected.locked) return emptyList()
        if (!whole) return listOf(selected)
        return all.filter { !it.locked && it.pdfMark?.id == tag.id }
    }

    /** Add newly filled slots while preserving existing marks and single-page deletions. */
    fun newHeaderFooterAnchors(
        selected: PdfMarkTag,
        source: PdfMarkSource,
        pageItems: Iterable<CanvasItem>,
    ): List<StampAnchor> {
        val occupied = pageItems.mapNotNull { item ->
            item.pdfMark?.takeIf { it.id == selected.id }?.anchor
        }.toSet()
        return source.slots.mapNotNull { (anchor, template) ->
            anchor.takeIf { template.isNotBlank() && selected.source.slots[anchor].isNullOrBlank() && anchor !in occupied }
        }
    }
}

/** Apply the shared text style before measuring the mark. */
fun com.xnotes.core.model.TextItem.stylePdfMark(source: PdfMarkSource) {
    color = source.colour
    for (paragraph in flow.paragraphs) {
        for (run in paragraph.runs) run.style = run.style.copy(underline = source.underline)
        paragraph.touch()
    }
    flow.touch()
    reflow()
}

/** Attach the original settings and page context to every new mark. */
fun tagPdfMarks(
    items: List<Pair<com.xnotes.core.model.Page, com.xnotes.core.model.CanvasItem>>,
    source: PdfMarkSource,
    pages: List<com.xnotes.core.model.Page>,
    targets: List<Int>,
    anchors: List<StampAnchor>,
) {
    require(items.size == anchors.size)
    val id = UUID.randomUUID().toString()
    val sequences = targets.withIndex().associate { it.value to it.index }
    items.forEachIndexed { i, (page, item) ->
        val index = pages.indexOf(page)
        val sequence = sequences[index] ?: return@forEachIndexed
        item.pdfMark = PdfMarkTag(id, source, index + 1, pages.size, sequence, anchors[i])
    }
}
