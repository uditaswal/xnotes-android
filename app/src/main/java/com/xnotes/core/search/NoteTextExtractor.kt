package com.xnotes.core.search

import com.xnotes.core.md.MarkdownSource
import com.xnotes.core.model.Document
import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.SheetJson
import com.xnotes.core.util.DocumentKind
import com.xnotes.format.DocumentCodec
import java.nio.channels.FileChannel

/** A searchable passage and its position in the document. Page and sheet indices start at zero. */
internal data class NoteText(
    val text: String,
    val page: Int = 0,
    val target: Target = Target.PAGE,
    val paragraph: Int? = null,
    val start: Int = 0,
    val cell: CellAddress? = null,
) {
    enum class Target { TITLE, PAGE, FLOW, BOX, PDF, CELL, MARKDOWN }
}

/** [tags] is null when the index should read them from the passages. */
internal data class ExtractedNote(val title: String, val passages: List<NoteText>, val tags: Set<String>? = null)

/** Extracts portable note text. The caller supplies page layout and the platform PDF text reader. */
internal class NoteTextExtractor(
    private val codec: DocumentCodec,
    private val layout: (Document) -> com.xnotes.core.text.FlowFrame,
) {
    fun markdown(name: String, source: MarkdownSource): ExtractedNote {
        val typed = source.flow().paragraphs.mapIndexedNotNull { index, paragraph ->
            paragraph.plainText().takeIf(String::isNotBlank)?.let {
                NoteText(it, target = NoteText.Target.FLOW, paragraph = index)
            }
        }
        return ExtractedNote(
            source.title() ?: DocumentKind.stripSuffix(name),
            typed + NoteText(source.body, target = NoteText.Target.MARKDOWN),
            com.xnotes.core.tags.TagParser.namesIn(source),
        )
    }

    fun bundle(channel: FileChannel, includeInk: Boolean = false): Document =
        codec.readSearchDocument(channel, includeInk)

    fun typed(document: Document): List<NoteText> {
        val frame = document.flow.takeUnless { it.isEmpty }?.let { layout(document) }
        val flowRanges = frame?.pages.orEmpty().withIndex().flatMap { (page, contents) ->
            contents.lines.groupBy { it.paraIndex }.map { (paragraph, lines) ->
                paragraph to Triple(page, lines.minOf { it.startChar }, lines.maxOf { it.endChar })
            }
        }.groupBy({ it.first }, { it.second })

        return buildList {
            for (typed in TypedTexts.of(document.pages, document.flow, frame)) {
                when (val target = typed.target) {
                    is SearchTarget.Flow -> {
                        val ranges = flowRanges[target.para].orEmpty()
                        for ((page, start, end) in ranges) {
                            val from = start.coerceIn(0, typed.source.length)
                            val passage = typed.source.substring(from, end.coerceIn(from, typed.source.length))
                            add(NoteText(passage, page, NoteText.Target.FLOW, target.para, from))
                        }
                        if (ranges.isEmpty()) add(NoteText(typed.source, target = NoteText.Target.FLOW, paragraph = target.para))
                    }
                    is SearchTarget.Box -> add(NoteText(typed.source, typed.pageOf(0), NoteText.Target.BOX))
                    else -> add(NoteText(typed.source, typed.pageOf(0)))
                }
            }
        }
    }

    fun pdf(pageCount: Int, pageText: (Int) -> String, ocr: List<String> = emptyList()): List<NoteText> = buildList {
        repeat(pageCount) { page ->
            val text = pageText(page)
            if (text.isNotBlank()) add(NoteText(text, page, NoteText.Target.PDF))
            val recognized = ocr.getOrNull(page).orEmpty()
            if (recognized.isNotBlank() && recognized != text) add(NoteText(recognized, page))
        }
    }

    fun sheet(bytes: ByteArray): List<NoteText> {
        val book = SheetJson.read(bytes.toString(Charsets.UTF_8))
        return buildList {
            for ((index, sheet) in book.sheets.withIndex()) {
                add(NoteText(sheet.name, index))
                for ((address, cell) in sheet.cells()) {
                    val value = book.formulas.value(index, address)?.display().orEmpty()
                    val input = cell.value?.display().orEmpty()
                    val text = if (value == input) value else "$value\n$input"
                    if (text.isNotBlank()) add(NoteText(text, index, NoteText.Target.CELL, cell = address))
                }
            }
        }
    }
}
