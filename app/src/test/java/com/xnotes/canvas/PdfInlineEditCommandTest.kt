package com.xnotes.canvas

import com.xnotes.core.history.History
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An in-place PDF text edit as one undo step: its revision cut off and put back. */
class PdfInlineEditCommandTest {
    /** A PDF held in memory that refuses a change when it is not the length the step expects. */
    private class FakeFile(var bytes: ByteArray) : PdfRevisionFile {
        override fun cut(length: Long, expected: Long) {
            if (bytes.size.toLong() == expected) bytes = bytes.copyOf(length.toInt())
        }

        override fun append(revision: ByteArray, expected: Long) {
            if (bytes.size.toLong() == expected) bytes += revision
        }
    }

    private val original = "%PDF-1.7 original".toByteArray()
    private val revision = "\nrevision\n%%EOF\n".toByteArray()

    @Test fun undoCutsTheRevisionAndRedoPutsItBack() {
        val file = FakeFile(original + revision)
        val history = History()
        val step = PdfInlineEditCommand(original.size.toLong(), revision, file)
        history.push(step)

        history.undo()
        assertArrayEquals(original, file.bytes)
        assertFalse(step.applied)

        history.redo()
        assertArrayEquals(original + revision, file.bytes)
        assertTrue(step.applied)
    }

    @Test fun aRepeatedUndoChangesNothingMore() {
        val file = FakeFile(original + revision)
        val step = PdfInlineEditCommand(original.size.toLong(), revision, file)
        step.undo()
        step.undo()
        assertArrayEquals(original, file.bytes)
        step.redo()
        step.redo()
        assertArrayEquals(original + revision, file.bytes)
    }

    @Test fun aPdfRewrittenSinceIsLeftAlone() {
        val rewritten = "%PDF-1.7 redacted and rewritten".toByteArray()
        val file = FakeFile(rewritten)
        PdfInlineEditCommand(original.size.toLong(), revision, file).undo()
        assertArrayEquals(rewritten, file.bytes)
    }
}
