package com.xnotes.core.tags

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TagRenameTest {
    @Test fun rewritesExactlyTheTagSpans() {
        val text = "Call #client-a now. Code `#client-a` and https://x.y/#client-a stay.\n```\n#client-a\n```\n#client-ab is another."
        val result = TagRename.markdown(text, "client-a", "matter-1")!!
        assertEquals(1, result.count)
        assertEquals(text.replaceFirst("Call #client-a", "Call #matter-1"), result.text)
    }

    @Test fun renamingAParentRenamesItsChildrenAndKeepsTheirTail() {
        val result = TagRename.plain("#court and #Court/High and #courts", "court", "matter")!!
        assertEquals("#matter and #matter/High and #courts", result.text)
        assertEquals(2, result.count)
    }

    @Test fun aTagWrittenDecomposedKeepsItsTailWhole() {
        // "cafe" + combining acute, as synced from macOS, is one letter longer than its canonical form.
        val written = "#cafe\u0301/menu"
        val result = TagRename.plain(written, "caf\u00e9", "bistro")!!
        assertEquals("#bistro/menu", result.text)
    }

    @Test fun aTagWhoseLowerCaseIsLongerStillRenames() {
        // Lower-casing the dotted capital I adds a character.
        val result = TagRename.plain("#\u0130stanbul/x and more", "i\u0307stanbul", "ankara")
        assertEquals("#ankara/x and more", result?.text)
    }

    @Test fun rewritesFrontmatterAndBodyTogether() {
        val text = "---\ntags: [a, court/high]\n---\n\nSee #court/high.\n"
        val result = TagRename.markdown(text, "court/high", "court/low")!!
        assertEquals("---\ntags: [a, court/low]\n---\n\nSee #court/low.\n", result.text)
        assertEquals(2, result.count)
    }

    @Test fun leavesEverythingElseByteForByte() {
        val text = "﻿---\r\ntitle: X\r\ntags:\r\n  - old\r\n---\r\nBody #old\r\n"
        val result = TagRename.markdown(text, "old", "new")!!
        assertEquals(text.replace("old", "new"), result.text)
    }

    @Test fun nullWhenNothingMatchesOrTheNewNameIsInvalid() {
        assertNull(TagRename.plain("no tags here #other", "gone", "new"))
        assertNull(TagRename.plain("#a", "a", "not valid"))
        assertNull(TagRename.plain("#a", "a", "a"))
    }

    @Test fun countsWhatARenameWouldChange() {
        assertEquals(3, TagRename.countIn("---\ntags: [a]\n---\n#a #a/b #c", "a"))
    }
}
