package com.xnotes.core.calendar

import org.junit.Assert.assertEquals
import org.junit.Test

class DailyDefaultsTest {
    @Test fun resetKeepsDateSpecificSchedulesAndUnrelatedKeys() {
        val keys = setOf("folder", "template", "hours.default", "hours.weekday.1", "hours.weekday.7", "hours.date.2026-12-20", "other")
        assertEquals(setOf("folder", "template", "hours.default", "hours.weekday.1", "hours.weekday.7"), DailyDefaults.keysToReset(keys))
    }
}
