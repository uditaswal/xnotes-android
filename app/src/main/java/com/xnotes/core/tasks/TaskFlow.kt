package com.xnotes.core.tasks

import com.xnotes.core.history.Command
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.ListKind
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.TextFlow
import java.time.LocalDate

/** Adapts styled paragraphs to Markdown while keeping live edits in the flow's undo history. */
object TaskFlow {
    fun isTask(p: Paragraph) = p.list == ListKind.CHECK && p.table == null && p.codeLang == null

    /** One line per paragraph, so a task line indexes the flow directly. */
    fun markdown(flow: TextFlow): String = flow.paragraphs.joinToString("\n") { para ->
        val indent = "  ".repeat(para.indent.coerceIn(0, Paragraph.MAX_INDENT))
        val body = para.plainText().replace('\r', ' ').replace('\n', ' ')
        when {
            isTask(para) -> indent + (if (para.checked) "- [x] " else "- [ ] ") + body
            para.length == 0 && para.isDefaultStyle() -> ""
            else -> "$indent<!-- -->"
        }
    }

    fun due(para: Paragraph): LocalDate? = TaskParser.fields(para.plainText())
        .firstNotNullOfOrNull { if (it.symbol == "📅") TaskParser.date(it.value) else null }

    fun dueSpan(para: Paragraph): IntRange? = TaskParser.fields(para.plainText())
        .firstOrNull { it.symbol == "📅" && TaskParser.date(it.value) != null }?.range

    fun taskId(para: Paragraph): String? = TaskParser.fields(para.plainText())
        .firstOrNull { it.symbol == "🆔" }?.value

    private fun setId(flow: TextFlow, index: Int, id: String): Command? {
        val p = flow.paragraphs.getOrNull(index)?.takeIf(::isTask) ?: return null
        val body = p.plainText()
        return patch(FlowEditor(flow), index, listOf(TaskEdit.insertMetadata(body, "🆔 $id")))
    }

    private fun setDue(flow: TextFlow, index: Int, date: LocalDate?): Command? {
        val p = flow.paragraphs.getOrNull(index)?.takeIf(::isTask) ?: return null
        return patch(FlowEditor(flow), index, TaskEdit.dueDate(p.plainText(), date))
    }

    fun setDetails(flow: TextFlow, index: Int, date: LocalDate?, newId: String?): Command? {
        val dateEdit = setDue(flow, index, date)
        val idEdit = newId?.let { setId(flow, index, it) }
        return FlowEditor(flow).combined(listOfNotNull(dateEdit, idEdit))
    }

    fun toggle(flow: TextFlow, index: Int, today: LocalDate): Command? {
        val p = flow.paragraphs.getOrNull(index)?.takeIf(::isTask) ?: return null
        val editor = FlowEditor(flow)
        val body = p.plainText()
        val next = if (p.checked) null else TaskEdit.recurrenceEdits(body, today)?.let { edits ->
            p.deepCopy().apply {
                checked = false
                breakBefore = false
                breakToPage = null
                val copy = TextFlow().also { it.paragraphs.add(this) }
                patch(FlowEditor(copy), 0, edits)
            }
        }
        val insertAt = if (next == null) 0 else subtreeEnd(flow, index)
        val text = patch(editor, index, TaskEdit.completion(body, p.checked, today))
        val check = editor.toggleChecked(index)
        val insert = next?.let { editor.insertParagraphs(insertAt, listOf(it)) }
        return editor.combined(listOfNotNull(text, check, insert))
    }

    fun addChild(flow: TextFlow, index: Int): Pair<Command, FlowPos>? {
        val p = flow.paragraphs.getOrNull(index)?.takeIf(::isTask) ?: return null
        if (p.indent >= Paragraph.MAX_INDENT) return null
        val at = subtreeEnd(flow, index)
        val indent = (index + 1 until at).asSequence().map { flow.paragraphs[it] }
            .filter(::isTask).minOfOrNull { it.indent } ?: (p.indent + 1)
        val child = Paragraph(indent = indent, list = ListKind.CHECK, quote = p.quote)
        return FlowEditor(flow).insertParagraphs(at, listOf(child)) to FlowPos(at, 0)
    }

    private fun subtreeEnd(flow: TextFlow, index: Int): Int {
        val paragraphs = flow.paragraphs
        val parent = paragraphs[index]
        var end = index + 1
        for (i in index + 1 until paragraphs.size) {
            val child = paragraphs[i]
            if (child.isDefaultStyle() && child.length == 0) continue
            if (child.indent <= parent.indent || child.quote !== parent.quote) break
            end = i + 1
        }
        return end
    }

    private fun patch(editor: FlowEditor, index: Int, edits: List<TaskEdit.Change>): Command? =
        editor.combined(edits.sortedByDescending { it.start }.mapNotNull {
            val range = FlowRange(FlowPos(index, it.start), FlowPos(index, it.end))
            editor.replaceRange(range, it.text, if (it.start == it.end) CharStyle.DEFAULT else null).first
        })
}
