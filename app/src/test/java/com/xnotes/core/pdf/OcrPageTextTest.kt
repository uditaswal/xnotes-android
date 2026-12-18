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

    @Test fun turnedWordsKeepTheirTextAndFollowThePage() {
        val original = OcrPageText.of(listOf(OcrBox("ab", 10f, 20f, 30f, 30f)))
        val expected = listOf(
            TextQuad(10f, 20f, 30f, 30f, 0),
            TextQuad(70f, 10f, 80f, 30f, 1),
            TextQuad(70f, 70f, 90f, 80f, 2),
            TextQuad(20f, 70f, 30f, 90f, 3),
        )
        for (turn in 0..3) {
            val text = OcrPageText.turned(original, 100f, 100f, turn)
            assertEquals("ab", text.text())
            assertEquals(listOf(expected[turn]), TextQuads.of(text, 0, text.length))
            val first = when (turn) {
                1 -> TextHit.charAt(text, 75f, 15f)
                2 -> TextHit.charAt(text, 85f, 75f)
                3 -> TextHit.charAt(text, 25f, 85f)
                else -> TextHit.charAt(text, 15f, 25f)
            }
            assertEquals(0, first)
        }
    }

    @Test fun emptyInputGivesEmptyText() {
        assertEquals(0, OcrPageText.of(emptyList()).length)
    }
}
