package com.xnotes.core.inbox

import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxEntryTest {
    @Test fun stampIsMinutePrecision() {
        assertEquals("1970-01-01 00:01", InboxEntry.stamp(60_000L, ZoneOffset.UTC))
    }

    @Test fun entryHasHeadingCommentTextAndEmbeds() {
        val entry = InboxEntry.format("2026-12-15 14:30", " https://example.com/a ", "Read later", listOf("![](attachments/a.png)", "[b.pdf](b.pdf)"))
        assertEquals(
            "### 2026-12-15 14:30\n\nRead later\n\nhttps://example.com/a\n\n![](attachments/a.png)\n[b.pdf](b.pdf)\n",
            entry,
        )
    }

    @Test fun blankPartsAreSkipped() {
        assertEquals("### t\n\nhello\n", InboxEntry.format("t", "hello", "  "))
        assertEquals("hello\n", InboxEntry.format(null, "hello", null))
    }

    @Test fun newInboxGetsOneHeader() {
        val entry = InboxEntry.format("t", "one", null)
        val first = InboxEntry.append(null, entry)
        assertTrue(first.startsWith("# Inbox\n\n### t"))
        assertEquals(first, InboxEntry.append("", entry))
        assertEquals(first, InboxEntry.append("\n\n", entry))
    }

    @Test fun appendingNeverRepeatsTheHeader() {
        var text = InboxEntry.append(null, InboxEntry.format("a", "one", null))
        text = InboxEntry.append(text, InboxEntry.format("b", "two", null))
        text = InboxEntry.append(text, InboxEntry.format("c", "three", null))
        assertEquals(1, Regex("(?m)^# Inbox$").findAll(text).count())
        assertEquals("# Inbox\n\n### a\n\none\n\n### b\n\ntwo\n\n### c\n\nthree\n", text)
    }

    @Test fun existingTextIsKeptVerbatim() {
        val old = "---\ntitle: mine\n---\nHello\n\n\n"
        val out = InboxEntry.append(old, "### t\n\nx\n")
        assertTrue(out.startsWith("---\ntitle: mine\n---\nHello\n\n\n### t"))
        assertFalse(out.contains("# Inbox"))
    }

    @Test fun additionIsOnlyTheTail() {
        assertEquals("\n\n### t\n", InboxEntry.addition("Hello", "### t\n"))
        assertEquals("\n### t\n", InboxEntry.addition("Hello\n", "### t\n"))
        assertEquals("### t\n", InboxEntry.addition("Hello\n\n", "### t\n"))
        assertEquals("# Inbox\n\n### t\n", InboxEntry.addition(null, "### t\n"))
        assertEquals("body\n", InboxEntry.addition("", "body\n", header = false))
    }

    @Test fun linksAreRecognised() {
        assertTrue(InboxEntry.isLink(" https://example.com/a?b=1 "))
        assertFalse(InboxEntry.isLink("see https://example.com"))
        assertFalse(InboxEntry.isLink("example.com"))
    }

    @Test fun titleComesFromTheFirstLine() {
        assertEquals("example.com a", InboxEntry.title("https://example.com/a\nmore", "Shared"))
        assertEquals("Shared", InboxEntry.title("  \n ", "Shared"))
        assertEquals(10, InboxEntry.title("x".repeat(100), "Shared", 10).length)
    }
}
