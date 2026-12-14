package com.xnotes

import android.net.Uri
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.CommentThread
import com.xnotes.ui.CommentDraft
import com.xnotes.ui.Editor
import com.xnotes.ui.SidePanelTab
import com.xnotes.ui.deleteComment
import com.xnotes.ui.postDraft
import com.xnotes.ui.replyToComment
import com.xnotes.ui.setCommentResolved
import java.io.File
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T23 on the device: comment on a PDF page, reply, resolve, save and reopen, and the thread persists. */
@RunWith(AndroidJUnit4::class)
class CommentsDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    private fun threads(editor: Editor) = ui.runOnIdle { editor.state.document.pages.flatMap { p -> p.items.filterIsInstance<CommentThread>() } }

    @Test fun commentOnAPdfPageRepliesResolvesAndPersists() {
        val editor = openFixture()
        ui.runOnIdle { editor.comments.draft = CommentDraft(0, Pt(500.0, 200.0), null, "quoted words") }
        ui.runOnIdle { editor.postDraft("Is this clause enforceable?") }
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("comment-marker").fetchSemanticsNodes().isNotEmpty() }
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("comment-thread").fetchSemanticsNodes().isNotEmpty() }

        val id = threads(editor).single().id
        ui.runOnIdle { editor.replyToComment(id, "Yes, see clause 4.") }
        ui.onNodeWithText(ui.activity.getString(R.string.comment_resolve)).performClick()
        ui.waitUntil(timeoutMillis = 20_000) { threads(editor).single().resolved }
        assertEquals(2, threads(editor).single().content.messages.size)

        val target = File(ui.activity.cacheDir, "comments.xnote").also { it.delete() }
        ui.runOnIdle { target.outputStream().use { editor.save(it, Uri.fromFile(target).toString(), target.name) } }
        ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(target).toString(), target.name) } }
        ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { threads(editor).size == 1 } }
        ui.runOnIdle { editor.comments.open = null }
        val back = threads(editor).single()
        assertTrue(back.resolved)
        assertEquals(listOf("Is this clause enforceable?", "Yes, see clause 4."), back.content.messages.map { it.text })

        // Side panel, Comments lists it.
        ui.runOnIdle { editor.sidePanelTab = SidePanelTab.COMMENTS; editor.sidebarVisible = true }
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("comment-row").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnIdle { editor.deleteComment(back.id) }
        ui.waitUntil(timeoutMillis = 20_000) { threads(editor).isEmpty() }
    }

    private fun openFixture(): Editor {
        val fixture = TestDocs.fixture("text3.pdf")
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        val activity = ui.activity
        ui.waitUntil(timeoutMillis = 15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also { editor ->
                activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(fixture).toString(), fixture.name) }
            }
        }
        ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.hasPdf && editor.pageCount == 3 } }
        return editor
    }
}
