package com.xnotes.core.template

/**
 * A typed-note template reduced to the few block shapes the gallery thumbnail draws, so a card can
 * show the real structure of a template (its title, sections, tables and tick boxes) without
 * laying out the whole note.
 */
sealed interface SketchBlock {
    data object Title : SketchBlock
    data object Heading : SketchBlock
    data class Text(val lines: Int) : SketchBlock
    data class Check(val done: Boolean) : SketchBlock
    data object Bullet : SketchBlock
    data class Table(val columns: Int, val rows: Int) : SketchBlock
    data class Callout(val lines: Int) : SketchBlock
    data object Rule : SketchBlock
}

object TemplateSketch {

    private val TABLE_RULE = Regex("""^\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)*\|?\s*$""")

    /** The blocks of the Markdown [text], in order. Front matter and blank lines are skipped. */
    fun of(text: String): List<SketchBlock> {
        val out = ArrayList<SketchBlock>()
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val t = line.trim()
            when {
                t.isEmpty() -> i++
                t.startsWith("# ") -> { out += SketchBlock.Title; i++ }
                t.startsWith("#") -> { out += SketchBlock.Heading; i++ }
                t == "---" || t == "***" -> { out += SketchBlock.Rule; i++ }
                t.startsWith("|") -> {
                    val start = i
                    while (i < lines.size && lines[i].trim().startsWith("|")) i++
                    val rows = lines.subList(start, i).filterNot { TABLE_RULE.matches(it) }
                    val columns = rows.first().trim().trim('|').split('|').size
                    out += SketchBlock.Table(columns, rows.size)
                }
                t.startsWith(">") -> {
                    var n = 0
                    while (i < lines.size && lines[i].trim().startsWith(">")) {
                        if (lines[i].trim().removePrefix(">").isNotBlank()) n++
                        i++
                    }
                    out += SketchBlock.Callout(n.coerceAtLeast(1))
                }
                t.startsWith("- [ ]") -> { out += SketchBlock.Check(false); i++ }
                t.startsWith("- [x]") || t.startsWith("- [X]") -> { out += SketchBlock.Check(true); i++ }
                t.startsWith("- ") || t.startsWith("* ") || t.first().isDigit() && t.contains(". ") -> { out += SketchBlock.Bullet; i++ }
                else -> {
                    // The first line is always taken, so the scan moves on whatever it holds.
                    var n = 1
                    i++
                    while (i < lines.size && lines[i].isNotBlank() && !lines[i].trim().let { it.startsWith("#") || it.startsWith("|") || it.startsWith(">") || it.startsWith("- ") }) { n++; i++ }
                    out += SketchBlock.Text(n)
                }
            }
        }
        return out
    }
}
