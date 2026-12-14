package com.xnotes.core.calendar

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyNamesTest {
    @Test fun namesAndParsesADay() {
        val day = LocalDate.of(2026, 12, 14)
        assertEquals("2026-12-14.md", DailyNames.fileName(day))
        assertEquals(day, DailyNames.dateOf(DailyNames.fileName(day)))
        assertEquals(day, DailyNames.dateOf("2026-12-14.MD"))
    }

    @Test fun refusesNamesThatAreNotADay() {
        assertNull(DailyNames.dateOf("2026-12-14.xnote"))
        assertNull(DailyNames.dateOf("2026-12-14"))
        assertNull(DailyNames.dateOf("notes.md"))
    }

    @Test fun aFolderPathCanOnlyReachDown() {
        assertEquals(listOf("Journal", "Daily"), DailyNames.folderParts(" Journal / Daily "))
        assertEquals(listOf("Daily"), DailyNames.folderParts("../Daily/./"))
        assertEquals(emptyList<String>(), DailyNames.folderParts(""))
        assertEquals(listOf("a", "b"), DailyNames.folderParts("a\\b"))
    }
}
