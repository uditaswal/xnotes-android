package com.xnotes.core.tasks

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskParserTest {
    private val today = LocalDate.of(2026, 12, 14)

    @Test
    fun readsTaskFieldsAndLinksInEitherOrder() {
        val text = "Heading\r\n- [X] Serve [[Client note]] 🔼 🛫 2026-12-10 🔁 every week ⏳ 2026-12-12 📅 2026-12-14 ✅ 2026-12-13  \r\n"
        val task = TaskParser.parse(text).single()
        assertEquals(1, task.line)
        assertEquals(text.substringAfter("\r\n").substringBefore("\r\n"), text.substring(task.range))
        assertEquals("Serve [[Client note]]", task.text)
        assertTrue(task.checked)
        assertEquals(today, task.due)
        assertEquals(today.minusDays(4), task.start)
        assertEquals(today.minusDays(2), task.scheduled)
        assertEquals(today.minusDays(1), task.done)
        assertEquals(TaskPriority.MEDIUM, task.priority)
        assertEquals("every week", task.recurrence)
        assertEquals(listOf("Client note"), task.links)
    }

    @Test
    fun buildsNestedChildrenAndCountsAllDescendants() {
        val text = """
            - [ ] Hearing
                - [x] Draft
                    - [x] Check citations
                - [ ] File
                    - [ ] Notify client
                - [ ] Calendar follow-up
            Notes
            - [ ] Separate
        """.trimIndent()
        val tasks = TaskParser.parse(text)
        assertEquals(7, tasks.size)
        val parent = tasks.first()
        assertEquals(TaskProgress(2, 5), parent.progress)
        assertEquals(listOf(1, 3, 5), parent.children.map { it.line })
        assertSame(tasks[1], parent.children.first())
        assertEquals(1, tasks[2].parentLine)
        assertEquals(5, parent.lastLine)
        assertNull(tasks.last().parentLine)
    }

    @Test
    fun skipsFrontMatterAndFencedExamples() {
        val text = """---
            |example:
            |  - [ ] Data
            |---
            |# Tasks
            |~~~
            |- [x] Example
            |~~~
            |- [ ] Real `📅 2026-01-01` [[Due 📅 2026-12-14]]
        """.trimMargin()
        val task = TaskParser.parse(text).single()
        assertEquals(8, task.line)
        assertNull(task.due)
        assertFalse(task.checked)
    }

    @Test
    fun classifiesDeadlinesAndGivesDonePrecedence() {
        val text = """
            - [ ] Today 📅 2026-12-14
            - [ ] Later 📅 2026-12-15
            - [ ] Late 📅 2026-12-13
            - [ ] Unscheduled 🛫 2026-12-11
            - [x] Filed 📅 2026-12-01
        """.trimIndent()
        val rows = TaskEntry.from(text)
        assertEquals(TaskSection.entries.toList(), rows.map { it.section(today) })
        assertEquals((0..4).toList(), rows.map { it.ordinal })
    }
}
