package com.xnotes.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xnotes.EditorActivity
import com.xnotes.TestDocs
import android.provider.DocumentsContract
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.MarkdownNoteStore
import com.xnotes.platform.NoteSearchIndexer
import com.xnotes.platform.NoteTagRenamer
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tags, by their tap path: Files drawer, Tags section, a tag, the notes that carry it. Runs on the phone at the
 * end and assumes a notes folder holding the fixtures "Tags A" and "Tags B", which both use #client-a.
 */
@RunWith(AndroidJUnit4::class)
class TagsDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<EditorActivity>()

    @Test fun aTagUsedInTwoNotesCountsTwoAndListsBoth() {
        TestDocs.fixture("tags-a.md")
        TestDocs.fixture("tags-b.md")
        rule.onNodeWithContentDescription("Files").performClick()
        rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("nav-tag-client-a")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("nav-tag-client-a").assertIsDisplayed()
        // The row shows the count after the name.
        rule.onNodeWithTag("nav-tag-client-a").assert(hasText("2", substring = true))
        rule.onNodeWithTag("nav-tag-client-a").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("tag-notes")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("tag-notes").assertIsDisplayed()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Tags A").fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Tags B").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun undoKeepsAnEditWrittenAfterTheRename() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(AppStorageDocumentsProvider.rootDir(context), "tag-undo-${UUID.randomUUID()}").apply { mkdir() }
        val target = TestDocs.fixture("tags-a.md").copyTo(File(dir, "Tags A.md"))
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${dir.name}/${target.name}",
        ).toString()
        val store = MarkdownNoteStore(context, dir)
        val renamer = NoteTagRenamer(store, NoteSearchIndexer.get(context), context)
        val before = target.readText()
        val after = before.replace("client-a", "client-b")
        val plan = NoteTagRenamer.Plan("client-a", "client-b",
            listOf(NoteTagRenamer.Change(uri, target.name, before, after, 1)), emptyList())
        try {
            assertTrue(renamer.apply(plan))
            val external = "$after\nA later edit.\n"
            target.writeText(external)
            assertFalse(renamer.undo(plan))
            assertEquals(external, target.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aNestedTagIsUnderItsParent() {
        TestDocs.fixture("tags-b.md")
        rule.onNodeWithContentDescription("Files").performClick()
        rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("nav-tag-court")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Show nested tags").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("nav-tag-court/high")).fetchSemanticsNodes().isNotEmpty() }
    }
}
