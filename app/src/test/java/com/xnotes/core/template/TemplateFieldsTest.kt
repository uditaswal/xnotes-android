package com.xnotes.core.template

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.util.Locale

class TemplateFieldsTest {
    // A Wednesday, so the week's Monday is two days back.
    private val at = LocalDateTime.of(2026, 12, 16, 7, 5)

    private fun fill(s: String) = TemplateFields.fill(s, at, Locale.ENGLISH)

    @Test
    fun datesAndNamesFillForTheMoment() {
        assertEquals("2026-12-16", fill("{{date}}"))
        assertEquals("Wednesday, 16 December 2026", fill("{{longdate}}"))
        assertEquals("16 Dec", fill("{{shortdate}}"))
        assertEquals("Wednesday", fill("{{weekday}}"))
        assertEquals("07:05", fill("{{time}}"))
        assertEquals("December 2026", fill("{{month}} {{year}}"))
        assertEquals("51", fill("{{week}}"))
    }

    @Test
    fun offsetsMoveByWholeDaysAndWeekstartIsMonday() {
        assertEquals("2026-12-17", fill("{{date+1}}"))
        assertEquals("2026-12-09", fill("{{date - 7}}"))
        assertEquals("Friday", fill("{{weekday+2}}"))
        assertEquals("14 Dec", fill("{{weekstart}}"))
        assertEquals("20 Dec", fill("{{weekstart+6}}"))
        assertEquals("2027-01-01", fill("{{date+16}}"))
    }

    @Test
    fun anUnknownFieldStaysAsWrittenAndIsReported() {
        assertEquals("{{nope}} 2026-12-16", fill("{{nope}} {{date}}"))
        assertEquals(listOf("nope", "time"), TemplateFields.unresolved("{{nope}} {{date}} {{time+1}}"))
        assertEquals("plain text, {braces} stay", fill("plain text, {braces} stay"))
    }

    @Test
    fun recentListKeepsNewestFirstWithoutRepeatsUpToTheLimit() {
        var l = emptyList<String>()
        for (x in listOf("a", "b", "c", "a", "d", "e")) l = RecentTemplates.push(l, x)
        assertEquals(listOf("e", "d", "a", "c"), l)
        assertEquals(l, RecentTemplates.decode(RecentTemplates.encode(l)))
        assertEquals(emptyList<String>(), RecentTemplates.decode(null))
    }

    @Test
    fun sketchReadsTheShapesOfATemplate() {
        val blocks = TemplateSketch.of(
            "# Title\n\n*dated*\n\n## Part\n\n- [ ] a\n- [x] b\n\n| A | B |\n| --- | --- |\n| | |\n\n> [!tip]\n> hint\n\n---\n1. one\n",
        )
        assertEquals(
            listOf(
                SketchBlock.Title, SketchBlock.Text(1), SketchBlock.Heading, SketchBlock.Check(false), SketchBlock.Check(true),
                SketchBlock.Table(2, 2), SketchBlock.Callout(2), SketchBlock.Rule, SketchBlock.Bullet,
            ),
            blocks,
        )
    }
}
