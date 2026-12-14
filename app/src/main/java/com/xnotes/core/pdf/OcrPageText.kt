package com.xnotes.core.pdf

/** One recognised word and its box in page points (72 per inch), top-left origin. */
data class OcrBox(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Turns the words an OCR run read on a page into a [PageText], so a scanned page can be selected,
 * copied and searched like one with a real text layer.
 *
 * A word's letters share its box evenly. A space or line break between words has no ink, so it is
 * a point at the end of the word before it and carries the [PageText.GENERATED] bit, as PDFium
 * marks the ones it infers.
 */
object OcrPageText {
    fun of(words: List<OcrBox>): PageText {
        val cps = ArrayList<Int>()
        val boxes = ArrayList<Float>()
        val flags = ArrayList<Byte>()
        fun add(cp: Int, l: Float, t: Float, r: Float, b: Float, flag: Int) {
            cps += cp; boxes += l; boxes += t; boxes += r; boxes += b; flags += flag.toByte()
        }
        var prev: OcrBox? = null
        for (w in words) {
            val letters = w.text.codePoints().toArray()
            if (letters.isEmpty() || w.right <= w.left || w.bottom <= w.top) continue
            prev?.let { p ->
                add(if (newLine(p, w)) '\n'.code else ' '.code, p.right, p.top, p.right, p.bottom, PageText.GENERATED)
            }
            val step = (w.right - w.left) / letters.size
            for ((i, cp) in letters.withIndex()) add(cp, w.left + i * step, w.top, w.left + (i + 1) * step, w.bottom, 0)
            prev = w
        }
        return PageText(cps.toIntArray(), boxes.toFloatArray(), flags.toByteArray(), null)
    }

    /** Whether [next] starts a new line: it sits left of where [prev] ended, or its middle is a half line lower. */
    internal fun newLine(prev: OcrBox, next: OcrBox): Boolean {
        val height = prev.bottom - prev.top
        val shift = (next.top + next.bottom) / 2 - (prev.top + prev.bottom) / 2
        return next.left < prev.left || shift > height / 2 || shift < -height / 2
    }
}
