package com.xnotes.format

import com.xnotes.core.template.TemplateKind
import java.io.StringReader
import java.io.StringWriter

/** Common paper controls layered beneath the user's template items. */
internal data class TemplateVisual(
    val name: String,
    val kind: TemplateKind,
    val paper: Paper = Paper.INHERIT,
    val pattern: Pattern = Pattern.NONE,
    val spacing: Int = 8,
    val tone: Tone = Tone.INK,
) {
    enum class Paper(val hex: String?) {
        INHERIT(null), WHITE("#ffffff"), CREAM("#fff5dc"), BLUE("#e5f2ff"), GREEN("#e9f4e8"),
    }
    enum class Pattern { NONE, RULED, GRID, DOTS }
    enum class Tone(val color: String) { INK("ink"), ACCENT("accent") }
}

/**
 * Edits only the named properties and paper layers owned by the visual editor.
 * Other JSON values remain in their original spelling, including unknown nodes and expressions.
 */
internal object TemplateVisualSource {
    private const val MARK = "_xnotesVisual"
    private data class Span(val start: Int, val end: Int) {
        fun text(s: String) = s.substring(start, end)
    }

    /** Walks validated JSON to find source ranges without converting numbers or rewriting nodes. */
    private class Ranges(private val s: String) {
        private var at = 0
        private fun ws() { while (at < s.length && s[at].isWhitespace()) at++ }
        private fun stringEnd() {
            check(s[at++] == '"')
            while (at < s.length) {
                when (s[at++]) {
                    '\\' -> at++
                    '"' -> return
                }
            }
            error("Unterminated string")
        }
        private fun value(): Span {
            ws()
            val start = at
            when (s[at]) {
                '"' -> stringEnd()
                '{', '[' -> {
                    val end = if (s[at++] == '{') '}' else ']'
                    ws()
                    while (s[at] != end) {
                        if (s[at] == ',' || s[at] == ':') at++ else value()
                        ws()
                    }
                    at++
                }
                else -> while (at < s.length && s[at] !in ",]} \t\r\n") at++
            }
            check(at > start)
            return Span(start, at)
        }
        fun properties(start: Int = 0): Map<String, Span> {
            at = start
            ws()
            check(s[at++] == '{')
            val out = linkedMapOf<String, Span>()
            ws()
            while (s[at] != '}') {
                val first = at
                stringEnd()
                val key = decode(s.substring(first, at)) ?: error("Invalid key")
                ws()
                check(s[at++] == ':')
                out[key] = value()
                ws()
                if (s[at] == ',') { at++; ws() } else break
            }
            return out
        }
        fun elements(start: Int): List<Span> {
            at = start
            check(s[at++] == '[')
            val out = mutableListOf<Span>()
            ws()
            while (s[at] != ']') {
                out += value()
                ws()
                if (s[at] == ',') { at++; ws() } else break
            }
            return out
        }
    }

    private fun decode(json: String): String? = runCatching { JsonPull(StringReader(json)).nextString() }.getOrNull()
    private fun quote(s: String): String = StringWriter().also { JsonWrite(it).value(s) }.toString()

    private fun managed(s: String, span: Span): Map<String, Span>? {
        if (s[span.start] != '{') return null
        val props = Ranges(s).properties(span.start)
        return props.takeIf { it[MARK]?.text(s)?.let(::decode) in setOf("paper", "pattern") }
    }

    fun read(s: String): TemplateVisual {
        TemplateReader.read(s)
        val props = Ranges(s).properties()
        fun field(key: String) = props[key]?.text(s)?.let(::decode)
        val items = Ranges(s).elements(checkNotNull(props["items"]).start)
        var paper = TemplateVisual.Paper.INHERIT
        var pattern = TemplateVisual.Pattern.NONE
        var spacing = 8
        var tone = TemplateVisual.Tone.INK
        for (item in items) {
            val m = managed(s, item) ?: continue
            fun v(key: String) = m[key]?.text(s)?.let(::decode)
            when (v(MARK)) {
                "paper" -> paper = TemplateVisual.Paper.entries.firstOrNull { it.hex == v("fill") } ?: paper
                "pattern" -> {
                    pattern = TemplateVisual.Pattern.entries.firstOrNull { it.name == v("pattern") } ?: pattern
                    spacing = m["spacing"]?.text(s)?.toIntOrNull()?.coerceIn(3, 20) ?: spacing
                    tone = TemplateVisual.Tone.entries.firstOrNull { it.name == v("tone") } ?: tone
                }
            }
        }
        return TemplateVisual(field("name").orEmpty(), if (field("kind") == "cover") TemplateKind.COVER else TemplateKind.PAGE,
            paper, pattern, spacing, tone)
    }

    fun update(s: String, visual: TemplateVisual): String {
        TemplateReader.read(s)
        val props = Ranges(s).properties()
        val items = checkNotNull(props["items"])
        val original = Ranges(s).elements(items.start).filter { managed(s, it) == null }.map { it.text(s) }
        val layers = mutableListOf<String>()
        visual.paper.hex?.let { hex ->
            layers += """{"$MARK":"paper","type":"rect","fill":"$hex","stroke":"none"}"""
        }
        if (visual.pattern != TemplateVisual.Pattern.NONE) {
            val period = "${visual.spacing.coerceIn(3, 20)}mm"
            val tone = visual.tone.color
            fun repeat(axis: String, child: String) =
                """{"type":"repeat","axis":"$axis","period":"$period","extend":true,"children":[$child]}"""
            val children = when (visual.pattern) {
                TemplateVisual.Pattern.RULED -> repeat("y", """{"type":"hline"}""")
                TemplateVisual.Pattern.GRID -> repeat("y", """{"type":"hline"}""") + "," + repeat("x", """{"type":"vline"}""")
                TemplateVisual.Pattern.DOTS -> repeat("xy", """{"type":"dot","r":"0.35mm","fill":"$tone","stroke":"none"}""")
                TemplateVisual.Pattern.NONE -> ""
            }
            layers += """{"$MARK":"pattern","type":"group","pattern":"${visual.pattern.name}","spacing":${visual.spacing.coerceIn(3, 20)},"tone":"${visual.tone.name}","stroke":"$tone","strokeWidth":"0.25mm","opacity":0.25,"children":[$children]}"""
        }
        val previous = read(s)
        val paperChanged = previous.paper != visual.paper || previous.pattern != visual.pattern ||
            previous.spacing != visual.spacing || previous.tone != visual.tone
        val edits = mutableListOf<Pair<Span, String>>()
        if (paperChanged) edits += items to ("[" + (layers + original).joinToString(",\n") + "]")
        val additions = mutableListOf<String>()
        fun set(key: String, value: String) {
            val span = props[key]
            if (span == null) additions += quote(key) + ":" + value else edits += span to value
        }
        set("name", quote(visual.name))
        set("kind", quote(if (visual.kind == TemplateKind.COVER) "cover" else "page"))
        if (additions.isNotEmpty()) {
            val close = s.indexOf('}', props.values.maxOf { it.end })
            check(close >= 0)
            edits += Span(close, close) to ("," + additions.joinToString(","))
        }
        val result = StringBuilder(s)
        for ((span, value) in edits.sortedByDescending { it.first.start }) result.replace(span.start, span.end, value)
        return result.toString()
    }
}
