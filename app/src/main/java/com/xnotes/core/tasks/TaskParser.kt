package com.xnotes.core.tasks

import com.xnotes.core.text.WikiLinks
import java.time.LocalDate

enum class TaskPriority { HIGHEST, HIGH, MEDIUM, LOW, LOWEST }

data class TaskProgress(val done: Int, val total: Int)

/** A task's offsets are UTF-16 offsets into the original Markdown. The line number is zero-based. */
data class MarkdownTask(
    val line: Int,
    val range: IntRange,
    val indent: Int,
    val checked: Boolean,
    val text: String,
    val due: LocalDate?,
    val start: LocalDate?,
    val scheduled: LocalDate?,
    val done: LocalDate?,
    val priority: TaskPriority?,
    val recurrence: String?,
    val id: String?,
    val links: List<String>,
    val parentLine: Int?,
    val children: List<MarkdownTask>,
    val lastLine: Int,
    val progress: TaskProgress,
)

object TaskParser {
    private val lines = Regex("[^\\r\\n]*(?:\\r\\n|\\r|\\n|$)")
    private val marker = Regex("""^([ \t]*)([-*+])[ \t]+\[([ xX])]([ \t]+|$)""")
    private val frontMatterEnd = Regex("""[\r\n](?:---|\.\.\.)(?=[\r\n]|$)""")
    private val fence = Regex("""^([ \t]*)(`{3,}|~{3,})(.*)$""")
    private val metadata = Regex(
        """(?<!\S)(?:(📅|🛫|⏳|✅)\uFE0F?[ \t]*(\d{4}-\d{2}-\d{2})(?=\s|$)|""" +
            """(🆔)\uFE0F?[ \t]+([a-zA-Z0-9_-]+)(?=\s|$)|(🔺|⏫|🔼|🔽|⏬)\uFE0F?(?=\s|$)|🔁\uFE0F?[ \t]+(every\b.*?)(?=[ \t]+(?:📅|🛫|⏳|✅|🔺|⏫|🔼|🔽|⏬|➕|❌|🆔|⛔|🏁|🔁|#|\^)|[ \t]*$))""",
        RegexOption.IGNORE_CASE,
    )
    private val literals = Regex("""(`+).*?\1|\[\[[^\[\]\r\n]+]]""")

    internal data class Field(val symbol: String, val range: IntRange, val value: String, val dateRange: IntRange?)
    internal data class Header(val indent: Int, val status: Int, val prefixLength: Int)

    internal fun fields(body: String): List<Field> {
        val protected = literals.findAll(body).map { it.range }.toList()
        return metadata.findAll(body).filter { match -> protected.none { match.range.first in it } }.map {
            when {
                it.groups[1] != null -> Field(it.groupValues[1], it.range, it.groupValues[2], it.groups[2]?.range)
                it.groups[3] != null -> Field("🆔", it.range, it.groupValues[4], null)
                it.groups[5] != null -> Field(it.groupValues[5], it.range, "", null)
                else -> Field("🔁", it.range, it.groupValues[6].trimEnd(), null)
            }
        }.toList()
    }

    internal fun date(value: String): LocalDate? = runCatching { LocalDate.parse(value) }.getOrNull()

    internal fun header(line: String): Header? = marker.find(line)?.let {
        Header(indentOf(it.groupValues[1]), it.groups[3]!!.range.first, it.range.last + 1)
    }

    private fun indentOf(line: String): Int = line.takeWhile { it == ' ' || it == '\t' }
        .fold(0) { col, ch -> if (ch == '\t') col + (4 - col % 4) else col + 1 }

    /** Parse tasks in document order, with references to their nested children. */
    fun parse(markdown: String): List<MarkdownTask> {
        data class Row(val line: Int, val range: IntRange, val body: String, val header: Header, val parent: Row?) {
            val children = mutableListOf<Row>()
            var last = line
        }

        val rows = mutableListOf<Row>()
        val stack = mutableListOf<Row>()
        var openFence: String? = null
        var fenceOwner: Row? = null
        var frontMatter = false
        for ((index, match) in lines.findAll(markdown).withIndex()) {
            val line = match.value.trimEnd('\r', '\n')
            if (index == 0 && line.removePrefix("\uFEFF") == "---" && frontMatterEnd.containsMatchIn(markdown)) {
                frontMatter = true
                continue
            }
            if (frontMatter) {
                if (line == "---" || line == "...") frontMatter = false
                continue
            }
            val atFence = fence.matchEntire(line)
            val opening = openFence
            if (opening != null) {
                fenceOwner?.last = index
                val token = atFence?.groupValues?.get(2)
                if (token != null && token.first() == opening.first() &&
                    token.length >= opening.length && atFence?.groupValues?.get(3).orEmpty().isBlank()
                ) openFence = null
                continue
            }
            val head = header(line)
            if (line.isBlank()) continue
            val indent = head?.indent ?: indentOf(line)
            while (stack.isNotEmpty() && stack.last().header.indent >= indent) stack.removeAt(stack.lastIndex)
            stack.lastOrNull()?.last = index
            if (atFence != null) {
                openFence = atFence.groupValues[2]
                fenceOwner = stack.lastOrNull()
                continue
            }
            if (head == null) continue
            val row = Row(index, match.range.first until (match.range.first + line.length),
                line.substring(head.prefixLength), head, stack.lastOrNull())
            row.parent?.children?.add(row)
            rows.add(row)
            stack.add(row)
        }

        val parsed = HashMap<Int, MarkdownTask>()
        for (row in rows.asReversed()) {
            val fields = fields(row.body)
            fun dateFor(symbol: String) = fields.firstNotNullOfOrNull {
                if (it.symbol == symbol) date(it.value) else null
            }
            val children = row.children.map { parsed.getValue(it.line) }
            val title = StringBuilder(row.body)
            for (field in fields.asReversed()) title.delete(field.range.first, field.range.last + 1)
            val rec = fields.firstOrNull { it.symbol == "🔁" }?.value
            val priority = fields.firstNotNullOfOrNull {
                when (it.symbol) {
                    "🔺" -> TaskPriority.HIGHEST
                    "⏫" -> TaskPriority.HIGH
                    "🔼" -> TaskPriority.MEDIUM
                    "🔽" -> TaskPriority.LOW
                    "⏬" -> TaskPriority.LOWEST
                    else -> null
                }
            }
            parsed[row.line] = MarkdownTask(
                row.line, row.range, row.header.indent, markdown[row.range.first + row.header.status] != ' ',
                title.toString().trim(), dateFor("📅"), dateFor("🛫"), dateFor("⏳"), dateFor("✅"),
                priority, rec, fields.firstOrNull { it.symbol == "🆔" }?.value, WikiLinks.find(row.body).mapNotNull { WikiLinks.target(it.uri) },
                row.parent?.line, children, maxOf(row.last, children.maxOfOrNull { it.lastLine } ?: row.line),
                TaskProgress(children.sumOf { it.progress.done + if (it.checked) 1 else 0 },
                    children.sumOf { it.progress.total + 1 }),
            )
        }
        return rows.map { parsed.getValue(it.line) }
    }
}

enum class TaskSection {
    TODAY, UPCOMING, OVERDUE, NO_DATE, DONE;

    companion object {
        fun of(checked: Boolean, due: LocalDate?, today: LocalDate): TaskSection = when {
            checked -> DONE
            due == null -> NO_DATE
            due < today -> OVERDUE
            due == today -> TODAY
            else -> UPCOMING
        }
    }
}
