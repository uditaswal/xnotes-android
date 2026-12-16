package com.xnotes.core.search

import com.xnotes.core.history.BoxEdit
import com.xnotes.core.history.Command
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.history.EditLabel
import com.xnotes.core.model.Document
import com.xnotes.core.model.Labelled
import com.xnotes.core.model.TextItem
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.TextFlow

/** Applies replacements to editable note content and returns one command for the history. */
object NoteReplace {
    data class Edit(val command: Command?, val replaced: Int, val skipped: Int)

    fun apply(document: Document, query: SearchQuery, text: String, current: SearchHit?): Edit {
        if (query.isEmpty) return Edit(null, 0, 0)
        val commands = mutableListOf<Command>()
        var replaced = 0
        var skipped = 0

        fun match(target: SearchTarget, source: String, locked: Boolean = false): List<IntRange> {
            if (current != null && target != current.target) return emptyList()
            val searchable = SearchText.of(source)
            val offsets = searchable.find(query)
            // Find can match part of one expanded source character (fi in a ligature,
            // or part of a fraction). Replacing that part would remove the rest too.
            var before = source.length
            return (offsets.size - 2 downTo 0 step 2).mapNotNull { i ->
                val from = offsets[i]
                val to = offsets[i + 1]
                val start = searchable.sourceStart(from)
                val end = searchable.sourceEnd(to)
                if (current != null && (start != current.sourceStart || end != current.sourceEnd ||
                        from != current.start || to != current.end)
                ) return@mapNotNull null
                val original = source.substring(start, end)
                if (locked || end > before || SearchText.of(original).text != searchable.text.substring(from, to)) {
                    skipped++
                    return@mapNotNull null
                }
                before = start
                if (original == text) null else start until end
            }
        }

        fun replaceFlow(flow: TextFlow, ranges: List<IntRange>, position: (Int) -> FlowPos): List<Command> {
            val editor = FlowEditor(flow)
            return ranges.mapNotNull { offsets ->
                val range = FlowRange(position(offsets.first), position(offsets.last + 1))
                editor.replaceRange(range, text, editor.styleAtRangeStart(range)).first?.also { replaced++ }
            }
        }

        val flow = document.flow
        for (i in flow.paragraphs.indices.reversed()) {
            val ranges = match(SearchTarget.Flow(i), flow.paragraphs[i].plainText())
            commands += replaceFlow(flow, ranges) { FlowPos(i, it) }
        }
        for (page in document.pages) for (item in page.items) {
            when (item) {
                is TextItem -> {
                    val ranges = match(SearchTarget.Box(item), item.text, item.locked)
                    val edits = replaceFlow(item.flow, ranges, item.flow::posAtGlobal)
                    if (edits.isNotEmpty()) {
                        item.retype()
                        commands += BoxEdit(item, CompositeCommand(edits))
                    }
                }
                is Labelled -> {
                    val label = item.label ?: continue
                    val ranges = match(SearchTarget.Label(item), label.text, item.locked)
                    if (ranges.isNotEmpty()) {
                        val next = StringBuilder(label.text)
                        for (range in ranges) next.replace(range.first, range.last + 1, text)
                        val updated = next.toString().takeIf(String::isNotBlank)?.let(label::withText)
                        commands += EditLabel(item, label, updated).also { it.redo() }
                        replaced += ranges.size
                    }
                }
            }
        }
        return Edit(if (commands.isEmpty()) null else CompositeCommand(commands), replaced, skipped)
    }
}
