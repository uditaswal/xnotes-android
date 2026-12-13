package com.xnotes.core.tasks

import java.time.LocalDate
import java.time.temporal.ChronoUnit

object TaskEdit {
    /** A replacement in the original text, with an exclusive end. */
    internal data class Change(val start: Int, val end: Int, val text: String)

    internal fun apply(text: String, changes: List<Change>): String =
        changes.sortedByDescending { it.start }.fold(text) { result, edit ->
            result.replaceRange(edit.start, edit.end, edit.text)
        }

    fun toggleDone(markdown: String, line: Int, today: LocalDate): String {
        val task = TaskParser.parse(markdown).firstOrNull { it.line == line } ?: return markdown
        val raw = markdown.substring(task.range)
        val head = TaskParser.header(raw) ?: return markdown
        val body = raw.substring(head.prefixLength)
        val changes = completion(body, task.checked, today).map {
            it.copy(start = it.start + task.range.first + head.prefixLength, end = it.end + task.range.first + head.prefixLength)
        }
        val status = task.range.first + head.status
        val next = if (task.checked) null else recurrence(body, today)
        val insertion = next?.let {
            val prefix = raw.take(head.prefixLength).replaceRange(head.status, head.status + 1, " ")
            appendAfter(markdown, task.lastLine, prefix + (if (head.prefixLength == head.status + 2 && it.isNotEmpty()) " " else "") + it)
        }
        val completed = if (head.prefixLength == head.status + 2 && changes.isNotEmpty() && !task.checked) {
            changes.map { it.copy(text = " " + it.text) }
        } else changes
        // An insertion at the line end shares the completion field's offset on an unterminated line.
        val edits = listOfNotNull(insertion) + completed + Change(status, status + 1, if (task.checked) " " else "x")
        return apply(markdown, edits)
    }

    fun setDueDate(markdown: String, line: Int, due: LocalDate?): String {
        val task = TaskParser.parse(markdown).firstOrNull { it.line == line } ?: return markdown
        val raw = markdown.substring(task.range)
        val head = TaskParser.header(raw) ?: return markdown
        val body = raw.substring(head.prefixLength)
        val edits = dueDate(body, due)
        val offset = task.range.first + head.prefixLength
        return apply(markdown, edits.map {
            val text = if (head.prefixLength == head.status + 2 && due != null) " " + it.text else it.text
            it.copy(start = it.start + offset, end = it.end + offset, text = text)
        })
    }

    fun addSubtask(markdown: String, line: Int, text: String): String {
        val task = TaskParser.parse(markdown).firstOrNull { it.line == line } ?: return markdown
        val raw = markdown.substring(task.range)
        val leading = raw.takeWhile { it == ' ' || it == '\t' }
        val indentation = task.children.firstOrNull()?.let { markdown.substring(it.range).takeWhile { ch -> ch == ' ' || ch == '\t' } }
            ?: (leading + if ('\t' in leading) "\t" else "  ")
        val child = text.replace(Regex("[\\r\\n]+"), " ")
        return apply(markdown, listOf(appendAfter(markdown, task.lastLine, "$indentation- [ ] $child")))
    }

    internal fun dueDate(body: String, date: LocalDate?): List<Change> = fieldDate(body, "📅", date)

    internal fun completion(body: String, checked: Boolean, today: LocalDate): List<Change> =
        fieldDate(body, "✅", if (checked) null else today)

    private fun fieldDate(body: String, symbol: String, date: LocalDate?): List<Change> {
        val fields = TaskParser.fields(body).filter { it.symbol == symbol }
        if (date == null) return fields.map { removeField(body, it) }
        val range = fields.firstOrNull()?.dateRange
        if (range != null) return listOf(Change(range.first, range.last + 1, date.toString()))
        return listOf(insertMetadata(body, "$symbol $date"))
    }

    private val blockId = Regex("""(?:^|[ \t]+)\^[a-zA-Z0-9-]+[ \t]*$""")

    internal fun insertMetadata(body: String, value: String): Change {
        val at = blockId.find(body)?.range?.first ?: body.trimEnd().length
        val before = if (at > 0) " " else ""
        val after = if (body.getOrNull(at) == '^') " " else ""
        return Change(at, at, before + value + after)
    }

    private fun removeField(body: String, field: TaskParser.Field): Change {
        val left = field.range.first
        val separator = if (left > 0 && body[left - 1] == ' ') 1 else 0
        return Change(left - separator, field.range.last + 1, "")
    }

    private val simpleRule = Regex(
        """every(?: ([1-9][0-9]{0,3}))? (day|week|month|year)s?(?: when done)?""", RegexOption.IGNORE_CASE,
    )

    internal fun recurrenceEdits(body: String, today: LocalDate): List<Change>? {
        val fields = TaskParser.fields(body)
        val rule = fields.firstOrNull { it.symbol == "🔁" }?.value ?: return null
        val match = simpleRule.matchEntire(rule) ?: return null
        val count = match.groupValues[1].toLongOrNull() ?: 1
        val dates = fields.filter { it.symbol in setOf("📅", "⏳", "🛫") && TaskParser.date(it.value) != null }
        val reference = listOf("📅", "⏳", "🛫").firstNotNullOfOrNull { symbol ->
            dates.firstOrNull { it.symbol == symbol }?.let { TaskParser.date(it.value) }
        }
        val shift = if (reference == null) 0L else {
            val base = if (rule.endsWith(" when done", ignoreCase = true)) today else reference
            val next = runCatching {
                when (match.groupValues[2].lowercase()) {
                    "day" -> base.plusDays(count)
                    "week" -> base.plusWeeks(count)
                    "month" -> base.plusMonths(count)
                    else -> base.plusYears(count)
                }
            }.getOrNull() ?: return null
            if (next.year !in 1..9999) return null
            ChronoUnit.DAYS.between(reference, next)
        }
        return buildList {
            blockId.find(body)?.range?.let { add(Change(it.first, it.last + 1, "")) }
            for (field in fields) {
                if (field.symbol == "✅" || field.symbol == "🆔") add(removeField(body, field))
                else if (field in dates) {
                    val date = TaskParser.date(field.value) ?: continue
                    val next = date.plusDays(shift)
                    if (next.year !in 1..9999) return null
                    val range = field.dateRange ?: continue
                    add(Change(range.first, range.last + 1, next.toString()))
                }
            }
        }
    }

    private fun recurrence(body: String, today: LocalDate): String? =
        recurrenceEdits(body, today)?.let { apply(body, it) }

    private val newline = Regex("\\r\\n|\\r|\\n")

    private fun appendAfter(markdown: String, line: Int, content: String): Change {
        val endings = newline.findAll(markdown).iterator()
        var separator = "\n"
        for (i in 0..line) {
            if (!endings.hasNext()) return Change(markdown.length, markdown.length, separator + content)
            val match = endings.next()
            separator = match.value
            if (i == line) {
                val at = match.range.last + 1
                return Change(at, at, content + separator)
            }
        }
        error("Invalid line number")
    }
}
