package com.xnotes.core.timelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeLogTest {
    private val minute = 60_000L

    @Test
    fun startingASecondTimerStopsTheFirst() {
        val log = TimeLog()
        log.start("Smith v Jones", "Call", 0)
        log.start("Acme", "Drafting", 10 * minute)
        assertEquals(10 * minute, log.entries[0].end)
        assertEquals("Acme", log.running()?.matter)
    }

    @Test
    fun billingRoundsUpToTenthsOfAnHour() {
        val log = TimeLog()
        assertEquals(0.1, log.billedHours(1 * minute), 1e-9)
        assertEquals(0.1, log.billedHours(6 * minute), 1e-9)
        assertEquals(0.2, log.billedHours(7 * minute), 1e-9)
        assertEquals(1.0, log.billedHours(60 * minute), 1e-9)
        assertEquals(0.0, log.billedHours(0), 1e-9)
    }

    @Test
    fun quarterHourIncrement() {
        assertEquals(0.5, TimeLog().billedHours(16 * minute, 0.25), 1e-9)
    }

    @Test
    fun hoursSumPerMatterAndSkipNonBillable() {
        val log = TimeLog(listOf(
            TimeEntry(1, "A", "x", 0, 6 * minute),
            TimeEntry(2, "A", "y", 10 * minute, 17 * minute),
            TimeEntry(3, "B", "z", 0, 30 * minute, billable = false),
        ))
        assertEquals(mapOf("A" to 0.3), log.hoursByMatter(0))
    }

    @Test
    fun markdownEscapesPipesAndShowsDashForNonBillable() {
        val log = TimeLog(listOf(TimeEntry(1, "A|B", "line", 0, 6 * minute), TimeEntry(2, "C", "pro bono", 0, minute, billable = false)))
        val md = log.toMarkdown(0, java.time.ZoneOffset.UTC)
        assertTrue(md.contains("A\\|B"))
        assertTrue(md.contains("| – |"))
        assertNull(TimeLog().stop(5))
    }
}
