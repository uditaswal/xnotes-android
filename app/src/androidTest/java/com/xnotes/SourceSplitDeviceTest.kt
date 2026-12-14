package com.xnotes

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.md.Citation
import com.xnotes.core.md.MarkdownLinks
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.Editor
import com.xnotes.ui.followMarkdownLink
import com.xnotes.ui.insertQuoteMarkdown
import com.xnotes.ui.noteBesideTarget
import java.io.File
import java.util.UUID
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T27 on the device: open a PDF, open a note beside it from PDF tools, quote a passage from page 3
 * into the note, follow the citation in the note and check the PDF pane moves to that page.
 */
@RunWith(AndroidJUnit4::class)
class SourceSplitDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun quotesIntoANoteBesideThePdfAndTheLinkMovesThePdfPane() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "source-${UUID.randomUUID()}").apply { mkdir() }
        TestDocs.fixture("text3.pdf").copyTo(File(folder, "text3.pdf"))
        val folderId = "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}"
        val tree = DocumentsContract.buildTreeDocumentUri(requireNotNull(appTree.authority), folderId)
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = false)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            val editor = openPdf(DocumentsContract.buildDocumentUriUsingTree(tree, "$folderId/text3.pdf"))

            ui.onNodeWithContentDescription(ui.activity.getString(R.string.pdf_tools_title)).performClick()
            ui.onNodeWithTag("pdf-tools-tiles").assertExists()
            ui.onNodeWithText(ui.activity.getString(R.string.source_split_tile)).performScrollTo().performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.source_split_open)).performClick()

            val note = File(folder, "text3 – source notes.md")
            ui.waitUntil(timeoutMillis = 20_000) { note.exists() }
            ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.noteBesideTarget() != null } }
            val pane = ui.runOnIdle { requireNotNull(editor.noteBesideTarget()) }

            ui.runOnIdle { pane.insertQuoteMarkdown(Citation.quoteBlock("Hello page three", "text3.pdf", 3)) }
            val flow = ui.runOnIdle { pane.state.document.flow.plainText() }
            assertTrue(flow, "Hello page three" in flow)

            // The citation in the note moves the PDF pane to page 3.
            ui.runOnIdle { pane.followMarkdownLink(MarkdownLinks.wiki("text3.pdf#page=3|p. 3")) }
            ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.pageIndex == 2 && editor.shownName == "text3.pdf" } }
            assertNotNull(ui.runOnIdle { editor.noteBesideTarget() })
            assertEquals(2, ui.runOnIdle { editor.pageIndex })
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    private fun openPdf(uri: Uri): Editor {
        val editor = editorOf()
        ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(uri.toString(), "text3.pdf") } }
        ui.waitUntil(timeoutMillis = 20_000) {
            ui.onAllNodesWithContentDescription(ui.activity.getString(R.string.pdf_tools_title)).fetchSemanticsNodes().isNotEmpty()
        }
        ui.runOnIdle { assertEquals(3, editor.pageCount) }
        return editor
    }

    private fun editorOf(): Editor {
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        ui.waitUntil(timeoutMillis = 15_000) { ui.runOnIdle { field.get(ui.activity) != null } }
        return ui.runOnIdle { field.get(ui.activity) as Editor }
    }
}
