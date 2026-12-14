package com.xnotes.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfCompressPresetsTest {
    @Test fun presetsCarryTheNamesAndResolutionsTheOptimizerReads() {
        assertEquals(listOf("email", "print", "smallest"), PdfCompressPreset.entries.map { it.id })
        assertEquals(listOf(150, 300, 100), PdfCompressPreset.entries.map { it.dpi })
        assertEquals(PdfCompressPreset.EMAIL, PdfCompressPreset.DEFAULT)
    }

    @Test fun unknownNamesFallBackToTheDefault() {
        assertEquals(PdfCompressPreset.PRINT, PdfCompressPreset.of("print"))
        assertEquals(PdfCompressPreset.EMAIL, PdfCompressPreset.of("tiny"))
        assertEquals(PdfCompressPreset.EMAIL, PdfCompressPreset.of(null))
    }

    @Test fun savedPercentIsWholeAndNeverNegative() {
        assertEquals(60, PdfCompressMath.savedPercent(1000, 400))
        assertEquals(33, PdfCompressMath.savedPercent(3000, 2001))
        assertEquals(0, PdfCompressMath.savedPercent(1000, 1000))
        assertEquals(0, PdfCompressMath.savedPercent(1000, 1500))
        assertEquals(0, PdfCompressMath.savedPercent(0, 0))
    }

    @Test fun aCopyIsKeptOnlyWhenItSavesEnough() {
        assertTrue(PdfCompressMath.worthKeeping(1_000_000, 400_000))
        // Under 4 KB saved: not worth losing the original's exact bytes.
        assertFalse(PdfCompressMath.worthKeeping(10_000, 7_000))
        // Under 2 %: the same.
        assertFalse(PdfCompressMath.worthKeeping(10_000_000, 9_900_000))
        assertFalse(PdfCompressMath.worthKeeping(5_000, 6_000))
    }

    @Test fun theCopyNameKeepsTheStemAndEndsInPdf() {
        val suffix = { stem: String -> "$stem (smaller)" }
        assertEquals("Brief (smaller).pdf", PdfCompressMath.copyName("Brief", suffix))
        assertEquals("Brief (smaller).pdf", PdfCompressMath.copyName("Brief.pdf", suffix))
        assertEquals("Document (smaller).pdf", PdfCompressMath.copyName(" ", suffix))
    }
}
