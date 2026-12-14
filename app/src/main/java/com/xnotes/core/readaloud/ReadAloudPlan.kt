package com.xnotes.core.readaloud

import com.xnotes.core.search.SearchTarget
import com.xnotes.core.search.SearchText

/** One run of text read in turn: a PDF page's text, a typed paragraph, a text box. [text] is the search view of it, so a sentence can be lit like a match. */
class ReadBlock(val page: Int, val target: SearchTarget, val text: SearchText)

/** One sentence of block [block]: chars [start, end) of that block's [SearchText.text]. */
class ReadSentence(val block: Int, val start: Int, val end: Int, val text: String)

/** Turns blocks into the sentences read, and finds the one a reader points at. */
object ReadAloudPlan {
    /** Blocks put in page order, a page's PDF text before what is typed on it; [typed] and [pdf] each keep their own order. */
    fun merge(pdf: List<ReadBlock>, typed: List<ReadBlock>): List<ReadBlock> = (pdf + typed).sortedBy { it.page }

    /** Block [index]'s sentences, numbered as block [index] of the plan. */
    fun sentences(index: Int, block: ReadBlock): List<ReadSentence> {
        val line = block.text.text
        return SentenceSplitter.split(line).map { ReadSentence(index, it.start, it.end, line.substring(it.start, it.end)) }
    }

    /**
     * The sentence that holds source character [sourceIndex] of the block on [page] with [target]
     * (a PDF character index or a char index of the typed text): the first whose end is at or past
     * it. Falls back to the first sentence on or after [page], and to 0.
     */
    fun startAt(blocks: List<ReadBlock>, sentences: List<ReadSentence>, page: Int, target: SearchTarget?, sourceIndex: Int): Int {
        if (target != null) {
            for ((i, s) in sentences.withIndex()) {
                val b = blocks[s.block]
                if (b.page != page || b.target != target) continue
                if (b.text.sourceIndex(s.end - 1) >= sourceIndex) return i
            }
        }
        val onOrAfter = sentences.indexOfFirst { blocks[it.block].page >= page }
        return if (onOrAfter >= 0) onOrAfter else 0
    }
}
