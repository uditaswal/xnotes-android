package com.xnotes.format

import com.xnotes.core.comments.CommentAnchoring
import com.xnotes.core.model.CommentMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentSidecarTest {
    private val text = "Alpha beta gamma delta."

    private fun thread() = SidecarThread(
        "t1", CommentAnchoring.anchorFor(text, 6, 10),
        listOf(CommentMessage("Udit", 100L, "Why beta?", "m1"), CommentMessage("Ravi", 200L, "Because.", "m2")),
        resolved = true,
    )

    @Test fun nameIsAHiddenSiblingOfTheNote() {
        assertEquals(".Plan.md.comments.json", CommentSidecar.nameFor("Plan.md"))
    }

    @Test fun sidecarNamesAreToldFromNotes() {
        assertTrue(CommentSidecar.isSidecar(CommentSidecar.nameFor("Plan.md")))
        assertTrue(CommentSidecar.isSidecar(CommentSidecar.nameFor("Court (2).md")))
        assertFalse(CommentSidecar.isSidecar("Plan.md"))
        assertFalse(CommentSidecar.isSidecar("trash.json"))
        assertFalse(CommentSidecar.isSidecar(".comments.json"))
    }

    @Test fun renamedNoteGetsItsOwnSidecarName() {
        assertEquals(".Brief.md.comments.json", CommentSidecar.nameFor("Brief.md"))
        assertFalse(CommentSidecar.nameFor("Plan.md") == CommentSidecar.nameFor("Brief.md"))
    }

    @Test fun roundTripKeepsAnchorMessagesAndState() {
        val back = CommentSidecar.read(CommentSidecar.write(listOf(thread()))).single()
        assertEquals(thread(), back)
    }

    @Test fun damagedFileGivesNoThreads() {
        assertTrue(CommentSidecar.read("{ not json").isEmpty())
    }

    @Test fun insertingTextBeforeTheQuoteKeepsTheThreadAndMovesItsOffset() {
        val (moved, found) = CommentSidecar.reanchor("Intro. $text", listOf(thread())).single()
        assertTrue(found)
        assertEquals(13, moved.anchor.offset)
    }

    @Test fun deletedQuoteIsFlagged() {
        assertFalse(CommentSidecar.reanchor("Alpha gamma delta.", listOf(thread())).single().second)
    }
}
