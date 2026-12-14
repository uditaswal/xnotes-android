package com.xnotes.core.readaloud

import com.xnotes.core.search.SearchTarget
import com.xnotes.core.search.SearchText
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadAloudPlanTest {
    private fun typed(page: Int, para: Int, text: String) = ReadBlock(page, SearchTarget.Flow(para), SearchText.of(text))

    private fun plan(vararg blocks: ReadBlock): Pair<List<ReadBlock>, List<ReadSentence>> {
        val list = blocks.toList()
        return list to list.withIndex().flatMap { (i, b) -> ReadAloudPlan.sentences(i, b) }
    }

    @Test fun blocksAreMergedInPageOrderWithPdfTextFirstOnAPage() {
        val pdf = ReadBlock(1, SearchTarget.Pdf, SearchText.of("pdf one"))
        val pdf0 = ReadBlock(0, SearchTarget.Pdf, SearchText.of("pdf zero"))
        val t = typed(1, 0, "typed")
        val merged = ReadAloudPlan.merge(listOf(pdf0, pdf), listOf(t))
        assertEquals(listOf(pdf0, pdf, t), merged)
    }

    @Test fun eachBlockGivesItsSentencesWithTheirOffsets() {
        val (_, sentences) = plan(typed(0, 0, "First one. Second one."))
        assertEquals(listOf("First one.", "Second one."), sentences.map { it.text })
        assertEquals(listOf(0, 11), sentences.map { it.start })
    }

    @Test fun startAtFindsTheSentenceHoldingTheCharacter() {
        val (blocks, sentences) = plan(typed(0, 0, "First one. Second one."), typed(0, 1, "Third."))
        assertEquals(1, ReadAloudPlan.startAt(blocks, sentences, 0, SearchTarget.Flow(0), 14))
        assertEquals(2, ReadAloudPlan.startAt(blocks, sentences, 0, SearchTarget.Flow(1), 0))
        assertEquals(0, ReadAloudPlan.startAt(blocks, sentences, 0, SearchTarget.Flow(0), 0))
    }

    @Test fun startAtFallsBackToTheFirstSentenceOnOrAfterThePage() {
        val (blocks, sentences) = plan(typed(0, 0, "Zero."), typed(2, 1, "Two."))
        assertEquals(1, ReadAloudPlan.startAt(blocks, sentences, 1, null, 0))
        assertEquals(0, ReadAloudPlan.startAt(blocks, sentences, 5, null, 0))
    }

    @Test fun pdfCharactersMapBackThroughTheSearchText() {
        // A PDF page whose characters 0 and 1 have no text: the sentence starts at source index 2.
        val text = SearchText.ofPdf(intArrayOf(0, 0, 'H'.code, 'i'.code, '.'.code, ' '.code, 'Y'.code, 'o'.code, '.'.code), ByteArray(9))
        val block = ReadBlock(0, SearchTarget.Pdf, text)
        val sentences = ReadAloudPlan.sentences(0, block)
        assertEquals(listOf("Hi.", "Yo."), sentences.map { it.text })
        assertEquals(1, ReadAloudPlan.startAt(listOf(block), sentences, 0, SearchTarget.Pdf, 7))
    }
}
