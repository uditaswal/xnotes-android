package com.xnotes.core.md

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The save path asks one question of a typed note on disk: does its body differ from what this
 * editor read or wrote last? Its own saves must never answer yes, or the editor forks a copy.
 */
class MarkdownSaveStampTest {
    @Test fun ownSaveIsNotAChange() {
        val opened = MarkdownSource("# Title\n\nbody\n")
        val saved = MarkdownSource("# Title\n\nbody and more\n")
        opened.rememberSaved(saved)
        // The next save reads the file back: it holds exactly what was written.
        assertFalse(MarkdownSource("# Title\n\nbody and more\n").changedSince(opened))
    }

    @Test fun anOutsideEditIsAChange() {
        val opened = MarkdownSource("one\n")
        opened.rememberSaved(MarkdownSource("two\n"))
        assertTrue(MarkdownSource("three\n").changedSince(opened))
    }

    @Test fun frontmatterOnlyEditsAreNotBodyChanges() {
        val opened = MarkdownSource("---\nxnotes:\n  pinned: true\n---\nbody\n")
        val reread = MarkdownSource("---\nxnotes:\n  pinned: false\n---\nbody\n")
        assertFalse(reread.changedSince(opened))
    }

    @Test fun windowsLineEndingsRoundTripUnchanged() {
        val text = "a\r\nb\r\n"
        val opened = MarkdownSource(text)
        opened.rememberSaved(MarkdownSource(text))
        assertFalse(MarkdownSource(text).changedSince(opened))
    }
}
