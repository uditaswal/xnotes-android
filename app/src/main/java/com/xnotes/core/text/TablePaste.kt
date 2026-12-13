package com.xnotes.core.text

/** Recognises clipboard tables without interpreting ordinary multiline prose as Markdown. */
object TablePaste {
    private val separator = Regex("""^\s*\|?\s*:?-+:?\s*(?:\|\s*:?-+:?\s*)*\|?\s*$""")

    fun parse(text: String, style: TableStyle): List<Paragraph>? {
        val source = text.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n')
        if (source.lineSequence().any { '|' in it && separator.matches(it) }) {
            val markdown = MarkdownParser.parse(source, style)
            if (markdown.any { it.table != null }) return markdown
        }

        val rows = if ('\t' in source) tableRecords(source, '\t') ?: tableRecords(source, ',')
            else tableRecords(source, ',')
        rows ?: return null
        val cols = rows.first().size
        val table = FlowTable(FlowTable.even(cols), List(rows.size) { 0.0 }, style)
        return rows.flatMap { row ->
            row.flatMap { field ->
                field.split('\n').mapIndexed { i, line ->
                    Paragraph(
                        runs = if (line.isEmpty()) mutableListOf() else mutableListOf(Run(line)),
                        table = table, cellStart = i == 0,
                    )
                }
            }
        }
    }

    private fun tableRecords(source: String, delimiter: Char): List<List<String>>? {
        if (delimiter !in source) return null
        val rows = records(source, delimiter) ?: return null
        val cols = rows.first().size
        if (cols !in 2..TableDefaults.MAX_COLS || rows.any { it.size != cols }) return null
        // A comma followed by a space in a single line usually belongs to a sentence.
        if (delimiter == ',' && rows.size == 1 && ", " in source && !source.startsWith('"')) return null
        return rows
    }

    private fun records(source: String, delimiter: Char): List<List<String>>? {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var closed = false
        var at = 0
        while (at < source.length) {
            val ch = source[at++]
            if (quoted) {
                if (ch != '"') field.append(ch)
                else if (source.getOrNull(at) == '"') {
                    field.append('"')
                    at++
                } else {
                    quoted = false
                    closed = true
                }
            } else when {
                ch == delimiter || ch == '\n' -> {
                    row.add(field.toString())
                    field.clear()
                    closed = false
                    if (row.size > TableDefaults.MAX_COLS) return null
                    if (ch == '\n') {
                        rows.add(row)
                        if (rows.size >= TableDefaults.MAX_ROWS) return null
                        row = mutableListOf()
                    }
                }
                closed -> return null
                ch == '"' && field.isEmpty() -> quoted = true
                else -> field.append(ch)
            }
        }
        if (quoted) return null
        row.add(field.toString())
        rows.add(row)
        return rows
    }
}
