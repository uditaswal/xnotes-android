package com.xnotes.core.readaloud

/**
 * Cuts text into the sentences a voice reads one at a time. A full stop does not end a sentence
 * after an abbreviation ("v.", "No.", "Cir."), an initial ("J. Smith"), or inside a citation
 * ("123 U.S. 456"), and a sentence that runs very long is cut at a comma or a space so the speech
 * engine is never handed more than it takes.
 */
object SentenceSplitter {
    /** Chars [start, end) of the source text, with no space at either end. */
    data class Span(val start: Int, val end: Int)

    /** The longest span handed to the voice at once. */
    const val MAX_LEN = 320

    private const val CLOSERS = ")]}\"'”’»"
    private const val OPENERS = "\"'“‘([§¶«"

    /** Words whose full stop is not the end of a sentence; compared in lower case, without the stop. */
    private val ABBREVIATIONS = setOf(
        "v", "vs", "no", "nos", "mr", "mrs", "ms", "dr", "prof", "inc", "corp", "co", "ltd", "mt", "st", "jr", "sr",
        "cf", "e.g", "i.e", "ch", "sec", "secs", "art", "para", "paras", "pp", "p", "fig", "cir", "dist", "ct",
        "stat", "cal", "ann", "hon", "esq", "rev", "ed", "eds", "vol", "op", "supp", "app", "reg", "ex", "approx",
        "dept", "gov", "gen", "col", "lt", "sgt", "cong", "rep", "sen", "fla", "tex", "mass", "pa", "ill", "mich",
        "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec", "cl", "subd", "subsec",
        "mem", "op", "ord", "pt", "pls", "div", "r", "rule", "tit", "cert", "den", "aff", "rev'd",
    )

    fun split(text: String, maxLen: Int = MAX_LEN): List<Span> {
        val out = ArrayList<Span>()
        val n = text.length
        var start = 0
        var i = 0
        while (i < n) {
            val c = text[i]
            if (c == '\n') {
                add(out, text, start, i, maxLen)
                start = i + 1
                i++
                continue
            }
            if (c == '.' || c == '!' || c == '?') {
                var j = i + 1
                while (j < n && (text[j] == '.' || text[j] == '!' || text[j] == '?')) j++
                val single = j == i + 1
                while (j < n && text[j] in CLOSERS) j++
                if (j >= n) {
                    i = n
                    break
                }
                if (text[j].isWhitespace()) {
                    var k = j
                    while (k < n && text[k].isWhitespace() && text[k] != '\n') k++
                    val lineEnds = k >= n || text[k] == '\n'
                    val breaks = lineEnds || (opensSentence(text[k]) && !(c == '.' && single && abbreviationBefore(text, i)))
                    if (breaks) {
                        add(out, text, start, j, maxLen)
                        start = k
                        i = k
                        continue
                    }
                }
                i = j
                continue
            }
            i++
        }
        add(out, text, start, n, maxLen)
        return out
    }

    private fun opensSentence(c: Char): Boolean = c.isUpperCase() || c.isDigit() || c in OPENERS

    /** Whether the word ending at the full stop [dot] is one of the words, initials or dotted forms that keep a sentence going. */
    private fun abbreviationBefore(text: String, dot: Int): Boolean {
        var from = dot
        while (from > 0 && !text[from - 1].isWhitespace() && text[from - 1] !in "([\"'“‘") from--
        val word = text.substring(from, dot)
        if (word.isEmpty()) return false
        if (word.length == 1 && word[0].isLetter()) return true
        if (word.contains('.')) return true
        return word.lowercase() in ABBREVIATIONS
    }

    private fun add(out: MutableList<Span>, text: String, from: Int, to: Int, maxLen: Int) {
        var a = from
        var b = to
        while (a < b && text[a].isWhitespace()) a++
        while (b > a && text[b - 1].isWhitespace()) b--
        if (a >= b) return
        while (b - a > maxLen) {
            val cut = cutPoint(text, a, a + maxLen)
            out += Span(a, cut)
            a = cut
            while (a < b && text[a].isWhitespace()) a++
        }
        if (a < b) out += Span(a, b)
    }

    /** Where to cut a span that is too long: after the last comma, semicolon or colon in its second half, else the last space, else hard. */
    private fun cutPoint(text: String, from: Int, limit: Int): Int {
        val half = from + (limit - from) / 2
        for (k in limit - 1 downTo half) if (text[k] == ',' || text[k] == ';' || text[k] == ':') return k + 1
        for (k in limit - 1 downTo half) if (text[k].isWhitespace()) return k
        return limit
    }
}
