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
import com.xnotes.core.md.MarkdownLinks
import com.xnotes.core.model.MarkupType
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TextMarkup
import com.xnotes.core.pdf.TextQuad
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.Editor
import com.xnotes.ui.followMarkdownLink
import java.io.File
import java.util.UUID
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T17 on the device: highlight a passage on page 1 and another on page 3, summarise from PDF tools,
 * read the note written beside the PDF, then follow its link to page 3 and check the PDF opens there.
 */
@RunWith(AndroidJUnit4::class)
class AnnotationSummaryDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    private fun highlight(id: String, text: String) = TextMarkup(
        id, MarkupType.HIGHLIGHT, Rgba(255, 235, 59), 0.4,
        listOf(TextQuad(72f, 72f, 200f, 90f, 0)), text, null, 1L, 1L,
    )

    @Test fun summarisesTwoHighlightsAndTheLinkOpensThePdfOnItsPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "summary-${UUID.randomUUID()}").apply { mkdir() }
        TestDocs.fixture("text3.pdf").copyTo(File(folder, "text3.pdf"))
        val folderId = "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}"
        val tree = DocumentsContract.buildTreeDocumentUri(requireNotNull(appTree.authority), folderId)
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = false)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            val editor = openPdf(DocumentsContract.buildDocumentUriUsingTree(tree, "$folderId/text3.pdf"))
            ui.runOnIdle {
                editor.state.document.pages[0].markups = listOf(
                    highlight("first-passage", "Hello page one"),
                    highlight("underlined", "Underlined passage").copy(type = MarkupType.UNDERLINE, note = "My annotation"),
                )
                editor.state.document.pages[2].markups = listOf(highlight("second-passage", "page three"))
            }

            ui.onNodeWithContentDescription(ui.activity.getString(R.string.pdf_tools_title)).performClick()
            ui.onNodeWithTag("pdf-tools-tiles").assertExists()
            ui.onNodeWithText(ui.activity.getString(R.string.annotation_summary_tile)).performScrollTo().performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.annotation_summary_action)).performClick()

            val note = File(folder, "text3 – notes.md")
            ui.waitUntil(timeoutMillis = 20_000) { note.exists() && note.length() > 0 }
            val text = note.readText()
            assertTrue(text, "> Hello page one" in text)
            assertTrue(text, "[[text3.pdf#page=1&mark=first-passage|p. 1]]" in text)
            assertTrue(text, "[[text3.pdf#page=3&mark=second-passage|p. 3]]" in text)
            assertTrue(text, text.indexOf("## Page 1") < text.indexOf("## Page 3"))

            // A second run adds nothing.
            ui.onNodeWithContentDescription(ui.activity.getString(R.string.pdf_tools_title)).performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.annotation_summary_tile)).performScrollTo().performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.annotation_summary_action)).performClick()
            Thread.sleep(2_000)
            assertEquals(text, note.readText())

            // Changing the selection updates generated blocks and retains personal writing.
            val example = "````markdown\n## Page 1\n```\nMy own code example.\n````"
            val unfinished = "~~~markdown\n## Colour: Underline\nMy unfinished code example.\n"
            note.writeText(text.replace("## Page 1", "$example\n\n## Page 1") + "\nMy own analysis.\n\n$unfinished")
            ui.onNodeWithContentDescription(ui.activity.getString(R.string.pdf_tools_title)).performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.annotation_summary_tile)).performScrollTo().performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.annotation_summary_by_colour)).performScrollTo().performClick()
            ui.onNodeWithTag("summary-kind-HIGHLIGHT").performScrollTo().performClick()
            ui.onNodeWithTag("summary-marked-text").performScrollTo().performClick()
            ui.onNodeWithText(ui.activity.getString(R.string.annotation_summary_action)).performClick()
            ui.waitUntil(timeoutMillis = 20_000) {
                val updated = note.readText()
                "My own analysis." in updated && "mark=first-passage" !in updated
            }
            val filtered = note.readText()
            assertTrue(filtered, example in filtered)
            assertTrue(filtered, filtered.endsWith(unfinished))
            assertTrue(filtered, filtered.indexOf("My annotation") in 0 until filtered.indexOf(unfinished))
            assertTrue(filtered, "Underlined passage" !in filtered)
            assertTrue(filtered, "[[text3.pdf#page=1&mark=underlined|p. 1]]" in filtered)

            // The link opens the PDF at the page of its mark.
            val noteUri = DocumentsContract.buildDocumentUriUsingTree(tree, "$folderId/${note.name}")
            openNote(editor, noteUri)
            ui.runOnIdle { editor.followMarkdownLink(MarkdownLinks.wiki("text3.pdf#page=1&mark=underlined|p. 1")) }
            ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.pageIndex == 0 && editor.shownName == "text3.pdf" } }
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    private fun editorOf(): Editor {
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        ui.waitUntil(timeoutMillis = 15_000) { ui.runOnIdle { field.get(ui.activity) != null } }
        return ui.runOnIdle { field.get(ui.activity) as Editor }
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

    private fun openNote(editor: Editor, uri: Uri) {
        ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(uri.toString(), "text3 – notes.md") } }
        ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.shownName?.endsWith(".md") == true } }
    }
}
