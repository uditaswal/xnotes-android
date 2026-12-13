package com.xnotes.core.legal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExhibitLabelsTest {
    @Test fun lettersContinuePastZ() {
        assertEquals("A", ExhibitSeries.LETTERS.suffix(1))
        assertEquals("Z", ExhibitSeries.LETTERS.suffix(26))
        assertEquals("AA", ExhibitSeries.LETTERS.suffix(27))
        assertEquals(703, ExhibitSeries.LETTERS.number("AAA"))
        assertNull(ExhibitSeries.LETTERS.number("ZZZZZZZZ"))
    }

    @Test fun findsNextNumberForEachSeries() {
        val labels = sequenceOf("Exhibit C", "Exhibit 12", "Exhibit A", "Exhibit 2", "Index 90")
        assertEquals(4, ExhibitSeries.LETTERS.next(labels, "Exhibit "))
        assertEquals(13, ExhibitSeries.NUMBERS.next(labels, "Exhibit "))
        assertEquals(1, ExhibitSeries.NUMBERS.next(emptySequence(), "Exhibit "))
        assertNull(ExhibitSeries.NUMBERS.next(sequenceOf("Exhibit ${Int.MAX_VALUE}"), "Exhibit "))
    }
}
