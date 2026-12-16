package com.xnotes.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoveLedgerTest {

    /** Test uris are "doc:<key>", so the key is everything after the prefix. */
    private val keyOf: (String) -> String = { it.removePrefix("doc:") }
    private val rebuild: (String, String) -> String? = { _, key -> "doc:$key" }

    @Test
    fun `the moved document itself follows`() {
        val ledger = MoveLedger()
        ledger.record("doc:a|Work/Brief.xnote", "doc:a|Archive/Brief.xnote", "a|Work/Brief.xnote", "a|Archive/Brief.xnote", 0)
        assertEquals("doc:a|Archive/Brief.xnote", ledger.follow("doc:a|Work/Brief.xnote", 10, keyOf, rebuild))
    }

    @Test
    fun `a note inside a moved folder follows its folder`() {
        val ledger = MoveLedger()
        ledger.record("doc:a|Work", "doc:a|Archive/Work", "a|Work", "a|Archive/Work", 0)
        assertEquals("doc:a|Archive/Work/Brief.md", ledger.follow("doc:a|Work/Brief.md", 10, keyOf, rebuild))
    }

    @Test
    fun `a renamed folder and its open descendants follow the new path`() {
        val ledger = MoveLedger()
        ledger.record("doc:a|Drafts", "doc:a|Final", "a|Drafts", "a|Final", 0)
        assertEquals("doc:a|Final", ledger.follow("doc:a|Drafts", 10, keyOf, rebuild))
        assertEquals("doc:a|Final/Typed.md", ledger.follow("doc:a|Drafts/Typed.md", 10, keyOf, rebuild))
    }

    @Test
    fun `a sibling with a longer name is not taken along`() {
        val ledger = MoveLedger()
        ledger.record("doc:a|Work", "doc:a|Archive/Work", "a|Work", "a|Archive/Work", 0)
        assertEquals("doc:a|Workshop/x.md", ledger.follow("doc:a|Workshop/x.md", 10, keyOf, rebuild))
    }

    @Test
    fun `moves chain in order and an undo comes back`() {
        val ledger = MoveLedger()
        ledger.record("doc:a|Work", "doc:a|Archive/Work", "a|Work", "a|Archive/Work", 0)
        ledger.record("doc:a|Archive/Work", "doc:a|Work", "a|Archive/Work", "a|Work", 1)
        assertEquals("doc:a|Work/Brief.md", ledger.follow("doc:a|Work/Brief.md", 10, keyOf, rebuild))
        assertEquals("doc:a|Work/Brief.md", ledger.follow("doc:a|Archive/Work/Brief.md", 10, keyOf, rebuild))
    }

    @Test
    fun `an old move is forgotten`() {
        val ledger = MoveLedger(window = 100)
        ledger.record("doc:a|Work/x.md", "doc:a|Archive/x.md", "a|Work/x.md", "a|Archive/x.md", 0)
        assertEquals("doc:a|Work/x.md", ledger.follow("doc:a|Work/x.md", 500, keyOf, rebuild))
    }

    @Test
    fun `a document whose uri cannot be rebuilt stays where it was`() {
        val ledger = MoveLedger()
        ledger.record("doc:a|Work", "doc:a|Archive/Work", "a|Work", "a|Archive/Work", 0)
        assertEquals("doc:a|Work/x.md", ledger.follow("doc:a|Work/x.md", 10, keyOf) { _, _ -> null })
    }

    @Test
    fun `a step that does not touch the uri is null`() {
        assertNull(MoveLedger.step("doc:a|Other/x.md", "doc:a|Work", "doc:a|Archive/Work", "a|Work", "a|Archive/Work", keyOf, rebuild))
    }
}
