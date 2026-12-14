package com.xnotes.core.pdf

import com.xnotes.core.search.SearchText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrPageTextTest {
    private val words = listOf(
        OcrBox("Hello", 10f, 10f, 60f, 22f),
        OcrBox("world", 66f, 10f, 116f, 22f),
        OcrBox("Second", 10f, 30f, 70f, 42f),
        OcrBox("line", 76f, 30f, 106f, 42f),
    )

    @Test fun joinsWordsWithSpacesAndLinesWithBreaks() {
        assertEquals("Hello world\nSecond line", OcrPageText.of(words).text())
    }

    @Test fun lettersShareTheirWordsBox() {
        val t = OcrPageText.of(words)
        assertEquals(10f, t.left(0), 0.001f)
        assertEquals(20f, t.right(0), 0.001f)
        assertEquals(60f, t.right(4), 0.001f)
        assertTrue(t.hasBox(0))
    }

    @Test fun separatorsAreGeneratedPoints() {
        val t = OcrPageText.of(words)
        assertTrue(t.isGenerated(5))
        assertFalse(t.hasBox(5))
        assertFalse(t.isGenerated(0))
    }

    @Test fun searchFindsAWordInRecognisedText() {
        val found = SearchText.of(OcrPageText.of(words))
        assertTrue(found.text.contains("world"))
    }

    @Test fun skipsEmptyAndBoxlessWords() {
        val t = OcrPageText.of(listOf(OcrBox("", 0f, 0f, 5f, 5f), OcrBox("x", 5f, 5f, 5f, 9f), OcrBox("ok", 0f, 0f, 10f, 10f)))
        assertEquals("ok", t.text())
    }

    @Test fun emptyInputGivesEmptyText() {
        assertEquals(0, OcrPageText.of(emptyList()).length)
    }
}
