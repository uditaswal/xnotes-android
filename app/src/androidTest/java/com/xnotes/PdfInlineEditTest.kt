package com.xnotes

import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.xnotes.core.search.SearchQuery
import com.xnotes.ui.replacePdfSearchMatches
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.TextItem
import com.xnotes.core.tools.Tool
import com.xnotes.ui.Editor
import java.io.File
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T6 on the device: open the fixture, arm the Text tool, tap a word of the PDF's own text, type
 * "X", Done; the PDF's text has the X. Undo takes it out, redo puts it back, and the note saved and
 * opened again still has it.
 */
@RunWith(AndroidJUnit4::class)
class PdfInlineEditTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun opensPdfFromAContentGrantWithoutATreeComponent() {
        val editor = openFixture()
        val root = com.xnotes.platform.AppStorageDocumentsProvider.treeUri(ui.activity)
        val file = File(com.xnotes.platform.AppStorageDocumentsProvider.rootDir(ui.activity), "external-${java.util.UUID.randomUUID()}.pdf")
        val uri = android.provider.DocumentsContract.buildDocumentUri(
            checkNotNull(root.authority), "${android.provider.DocumentsContract.getTreeDocumentId(root)}/${file.name}",
        )
        try {
            TestDocs.fixture("text3.pdf").copyTo(file)
            ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(uri.toString(), file.name) } }
            ui.waitUntil(20_000) { ui.runOnIdle { editor.state.document.path == uri.toString() && editor.hasPdf } }
            assertTrue(firstPageText(editor).contains("Hello page one"))
        } finally {
            file.delete()
        }
    }

    @Test fun editsTheTextOfThePdfInPlaceUndoesAndKeepsIt() {
        val editor = openFixture()
        ui.runOnIdle { editor.selectTool(Tool.TEXT) }
        ui.waitForIdle()

        // "Hello page one" starts at (72, 720) on page 1; tap inside "page".
        tapPdf(editor, 0, 110.0, 724.0)
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("pdf-inline-field").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("pdf-inline-field").performTextInput("X")
        ui.onNodeWithTag("pdf-inline-done").performClick()
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("pdf-inline-field").fetchSemanticsNodes().isEmpty() }
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("X") }
        assertTrue(firstPageText(editor).contains("The quick brown fox"))

        tapToolbar(R.string.undo)
        ui.waitUntil(timeoutMillis = 20_000) { !firstPageText(editor).contains("X") }
        assertTrue(firstPageText(editor).contains("Hello page one"))

        tapToolbar(R.string.redo)
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("X") }

        // Saved as a note and opened again, the edit is still in its PDF.
        val target = ui.activity.targetFile("inline-edit.xnote")
        val saved = java.util.concurrent.CountDownLatch(1)
        ui.runOnIdle { editor.saveAs(Uri.fromFile(target).toString(), target.name) { saved.countDown() } }
        check(saved.await(30, java.util.concurrent.TimeUnit.SECONDS)) { "the save did not finish" }
        ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(target).toString(), target.name) } }
        ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.state.document.path == Uri.fromFile(target).toString() && editor.hasPdf } }
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("X") }
    }

    @Test fun searchReplacementWritesOneUndoStepAndSurvivesReopen() {
        val editor = openFixture()
        val finished = java.util.concurrent.CountDownLatch(1)
        var failure: Throwable? = null
        ui.runOnIdle {
            ui.activity.lifecycleScope.launch {
                try {
                    val applied = editor.replacePdfSearchMatches(SearchQuery("Hello"), "Goodbye")
                    assertTrue(applied.report.replaced > 0)
                    assertEquals(0, applied.report.skipped)
                    editor.history.push(checkNotNull(applied.command))
                } catch (e: Throwable) {
                    failure = e
                } finally {
                    finished.countDown()
                }
            }
        }
        check(finished.await(30, java.util.concurrent.TimeUnit.SECONDS))
        failure?.let { throw it }
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("Goodbye") }
        tapToolbar(R.string.undo)
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("Hello page one") }
        tapToolbar(R.string.redo)
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("Goodbye") }
        val target = ui.activity.targetFile("pdf-search-replace.xnote")
        val saved = java.util.concurrent.CountDownLatch(1)
        ui.runOnIdle { editor.saveAs(Uri.fromFile(target).toString(), target.name) { saved.countDown() } }
        check(saved.await(30, java.util.concurrent.TimeUnit.SECONDS))
        ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(target).toString(), target.name) } }
        ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.state.document.path == Uri.fromFile(target).toString() && editor.hasPdf } }
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("Goodbye") }
    }

    @Test fun findPanelReplacesPdfAndNoteTextInTheSameUndoStep() {
        val editor = openFixture()
        ui.runOnIdle {
            val (add, _) = com.xnotes.core.text.FlowEditor(editor.state.document.flow)
                .insertText(com.xnotes.core.text.FlowPos.START, "Hello annotation")
            editor.flowText.commitEdit(add, null)
        }
        tapToolbar(R.string.search)
        ui.onNodeWithTag("find-query").performTextReplacement("Hello")
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.find_replace_show)).performClick()
        ui.onNode(hasAnyAncestor(hasTestTag("replace-with")) and hasSetTextAction()).performTextReplacement("Goodbye")
        ui.waitUntil(20_000) { ui.runOnIdle { editor.searchResults?.done == true } }
        ui.onNodeWithText(ui.activity.getString(R.string.find_replace_all)).performClick()

        ui.waitUntil(20_000) { firstPageText(editor).contains("Goodbye") }
        ui.runOnIdle {
            assertEquals("Goodbye annotation", editor.state.document.flow.plainText().trim())
            editor.undo()
        }
        ui.waitUntil(20_000) { firstPageText(editor).contains("Hello page one") }
        ui.runOnIdle { assertEquals("Hello annotation", editor.state.document.flow.plainText().trim()) }
    }

    @Test fun deletesOriginalAndPreviouslyEditedText() {
        val editor = openFixture()
        ui.runOnIdle { editor.selectTool(Tool.TEXT) }
        ui.waitForIdle()

        fun openParagraph() {
            tapPdf(editor, 0, 110.0, 724.0)
            ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("pdf-inline-field").fetchSemanticsNodes().isNotEmpty() }
        }

        fun done() {
            ui.onNodeWithTag("pdf-inline-done").performClick()
            ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("pdf-inline-field").fetchSemanticsNodes().isEmpty() }
        }

        openParagraph()
        ui.onNodeWithTag("pdf-inline-field").performTextClearance()
        done()
        ui.waitUntil(timeoutMillis = 20_000) { !firstPageText(editor).contains("Hello page one") }
        assertTrue(firstPageText(editor).contains("The quick brown fox"))
        tapToolbar(R.string.undo)
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("Hello page one") }
        tapToolbar(R.string.redo)
        ui.waitUntil(timeoutMillis = 20_000) { !firstPageText(editor).contains("Hello page one") }
        tapToolbar(R.string.undo)
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("Hello page one") }

        openParagraph()
        ui.onNodeWithTag("pdf-inline-field").performTextReplacement("Hello page two")
        done()
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("Hello page two") }
        openParagraph()
        ui.onNodeWithTag("pdf-inline-field").performTextReplacement("Hello page")
        done()
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("Hello page") && !firstPageText(editor).contains("Hello page two") }
        tapToolbar(R.string.undo)
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("Hello page two") }
        tapToolbar(R.string.redo)
        ui.waitUntil(timeoutMillis = 20_000) { !firstPageText(editor).contains("Hello page two") }

        val target = ui.activity.targetFile("inline-delete.xnote")
        val saved = java.util.concurrent.CountDownLatch(1)
        ui.runOnIdle { editor.saveAs(Uri.fromFile(target).toString(), target.name) { saved.countDown() } }
        check(saved.await(30, java.util.concurrent.TimeUnit.SECONDS)) { "the save did not finish" }
        ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(target).toString(), target.name) } }
        ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.state.document.path == Uri.fromFile(target).toString() && editor.hasPdf } }
        ui.waitUntil(timeoutMillis = 20_000) { firstPageText(editor).contains("Hello page") && !firstPageText(editor).contains("Hello page two") }
        assertTrue(firstPageText(editor).contains("The quick brown fox"))
    }

    @Test fun retriesDeletionAfterTheStagedSaveFails() {
        val editor = openFixture()
        ui.runOnIdle { editor.selectTool(Tool.TEXT) }
        tapPdf(editor, 0, 110.0, 724.0)
        ui.waitUntil(20_000) { ui.onAllNodesWithTag("pdf-inline-field").fetchSemanticsNodes().isNotEmpty() }
        val file = ui.runOnIdle { checkNotNull(editor.state.document.pdfFile) }
        // A nonempty directory prevents staging the replacement without changing the PDF.
        val blockedStage = File(file.parentFile, file.name + ".edit")
        check(blockedStage.mkdir())
        File(blockedStage, "blocker").writeText("Keep staging blocked")
        try {
            ui.runOnIdle { editor.message = null }
            ui.onNodeWithTag("pdf-inline-delete").performClick()
            ui.waitUntil(20_000) { ui.runOnIdle { editor.message != null } }
            ui.onNodeWithTag("pdf-inline-field").assertIsDisplayed()
            assertTrue(firstPageText(editor).contains("Hello page one"))
        } finally {
            check(blockedStage.deleteRecursively())
        }
        ui.onNodeWithTag("pdf-inline-done").performClick()
        ui.waitUntil(20_000) { ui.onAllNodesWithTag("pdf-inline-field").fetchSemanticsNodes().isEmpty() }
        ui.waitUntil(20_000) { !firstPageText(editor).contains("Hello page one") }
        assertTrue(firstPageText(editor).contains("The quick brown fox"))
        tapToolbar(R.string.undo)
        ui.waitUntil(20_000) { firstPageText(editor).contains("Hello page one") }
        tapToolbar(R.string.redo)
        ui.waitUntil(20_000) { !firstPageText(editor).contains("Hello page one") }
    }

    @Test fun aChangedFileCannotBeOverwrittenByRetryingDeletion() {
        val editor = openFixture()
        ui.runOnIdle { editor.selectTool(Tool.TEXT) }
        tapPdf(editor, 0, 110.0, 724.0)
        ui.waitUntil(20_000) { ui.onAllNodesWithTag("pdf-inline-field").fetchSemanticsNodes().isNotEmpty() }
        val file = ui.runOnIdle { checkNotNull(editor.state.document.pdfFile) }
        check(file.setLastModified(file.lastModified() + 10_000))
        ui.runOnIdle { editor.message = null }
        ui.onNodeWithTag("pdf-inline-delete").performClick()
        ui.waitUntil(20_000) { ui.runOnIdle { editor.message == ui.activity.getString(R.string.pdf_inline_changed) } }
        ui.onNodeWithTag("pdf-inline-field").assertIsDisplayed()
        assertTrue(firstPageText(editor).contains("Hello page one"))
        ui.onNodeWithTag("pdf-inline-cancel").performClick()
    }

    @Test fun deletesType3ParagraphAndKeepsTheOtherTextAfterReopen() {
        val editor = openFixture("type3-text.pdf", 1)
        ui.runOnIdle { editor.selectTool(Tool.TEXT) }
        tapPdf(editor, 0, 80.0, 705.0)
        ui.waitUntil(20_000) { ui.onAllNodesWithTag("pdf-inline-delete").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("pdf-inline-delete").assertIsDisplayed()
        ui.onNodeWithTag("pdf-inline-cancel").assertIsDisplayed()
        ui.onNodeWithTag("pdf-inline-done").assertIsDisplayed()
        ui.onNodeWithTag("pdf-inline-delete").performClick()
        ui.waitUntil(20_000) { firstPageText(editor).contains("BA") && !firstPageText(editor).contains("AB") }
        tapToolbar(R.string.undo)
        ui.waitUntil(20_000) { firstPageText(editor).contains("AB") }
        tapToolbar(R.string.redo)
        ui.waitUntil(20_000) { !firstPageText(editor).contains("AB") && firstPageText(editor).contains("BA") }

        val target = ui.activity.targetFile("type3-delete.xnote")
        val saved = java.util.concurrent.CountDownLatch(1)
        ui.runOnIdle { editor.saveAs(Uri.fromFile(target).toString(), target.name) { saved.countDown() } }
        check(saved.await(30, java.util.concurrent.TimeUnit.SECONDS))
        ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(target).toString(), target.name) } }
        ui.waitUntil(20_000) {
            ui.runOnIdle { editor.state.document.path == Uri.fromFile(target).toString() && editor.hasPdf }
        }
        ui.waitUntil(20_000) { firstPageText(editor).contains("BA") && !firstPageText(editor).contains("AB") }
    }

    @Test fun oneTapEditsATextBoxOnAPdfAndClearingItCanBeUndone() {
        val editor = openFixture()
        ui.runOnIdle { editor.selectTool(Tool.TEXT) }

        // Warm the native paragraph listing before tapping the empty region below the PDF text.
        tapPdf(editor, 0, 110.0, 724.0)
        ui.waitUntil(20_000) { ui.onAllNodesWithTag("pdf-inline-field").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("pdf-inline-cancel").performClick()
        ui.waitUntil(20_000) { ui.onAllNodesWithTag("pdf-inline-field").fetchSemanticsNodes().isEmpty() }

        val words = "New note text"
        fun boxes() = editor.state.document.pages[0].items.filterIsInstance<TextItem>()
        tapPdf(editor, 0, 110.0, 600.0)
        ui.waitUntil(10_000) { ui.runOnIdle { editor.view.onCheckIsTextEditor() } }
        val box = ui.runOnIdle {
            val input = requireNotNull(editor.view.onCreateInputConnection(EditorInfo()))
            assertTrue(input.commitText(words, 1))
            editor.selectTool(Tool.SELECT)
            boxes().single().also { assertEquals(words, it.text) }
        }

        ui.runOnIdle { editor.selectTool(Tool.TEXT) }
        val at = ui.runOnIdle {
            val pxPerPt = editor.state.document.dpi / 72.0
            val center = box.bounds().center
            Pt(center.x / pxPerPt, 792.0 - center.y / pxPerPt)
        }
        tapPdf(editor, 0, at.x, at.y)
        ui.waitUntil(10_000) { ui.runOnIdle { editor.view.onCheckIsTextEditor() } }
        ui.runOnIdle {
            val input = requireNotNull(editor.view.onCreateInputConnection(EditorInfo()))
            assertTrue(input.performContextMenuAction(android.R.id.selectAll))
            assertTrue(input.commitText("", 1))
            editor.selectTool(Tool.SELECT)
            assertTrue(boxes().isEmpty())
            editor.undo()
            assertEquals(words, boxes().single().text)
            editor.redo()
            assertTrue(boxes().isEmpty())
        }
        assertTrue(firstPageText(editor).contains("Hello page one"))

        // Keyboard context-menu Cut must edit the model, not only the IME mirror.
        ui.runOnIdle { editor.undo(); editor.selectTool(Tool.TEXT) }
        tapPdf(editor, 0, at.x, at.y)
        ui.waitUntil(10_000) { ui.runOnIdle { editor.view.onCheckIsTextEditor() } }
        ui.runOnIdle {
            val input = requireNotNull(editor.view.onCreateInputConnection(EditorInfo()))
            assertTrue(input.performContextMenuAction(android.R.id.selectAll))
            assertTrue(input.performContextMenuAction(android.R.id.cut))
            editor.selectTool(Tool.SELECT)
            assertTrue(boxes().isEmpty())
            editor.undo()
            assertEquals(words, boxes().single().text)
        }
    }

    private fun EditorActivity.targetFile(name: String): File = File(cacheDir, name).also { it.delete() }

    private fun openFixture(name: String = "text3.pdf", pages: Int = 3): Editor {
        val fixture = TestDocs.fixture(name)
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        val activity = ui.activity
        ui.waitUntil(timeoutMillis = 15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also { editor ->
                activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(fixture).toString(), fixture.name) }
            }
        }
        ui.waitUntil(timeoutMillis = 20_000) {
            ui.onAllNodesWithContentDescription(ui.activity.getString(R.string.pdf_tools_title)).fetchSemanticsNodes().isNotEmpty()
        }
        ui.runOnIdle { assertEquals(pages, editor.pageCount) }
        return editor
    }

    /** A finger tap on the canvas at user-space point ([x], [y]) of an upright letter-size PDF page [page]. */
    private fun tapPdf(editor: Editor, page: Int, x: Double, y: Double) {
        ui.runOnIdle {
            val state = editor.state
            val pxPerPt = state.document.dpi / 72.0
            val local = Pt(x * pxPerPt, (792.0 - y) * pxPerPt)
            val at = state.contentToViewport(state.fromPageSpace(page, local))
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, at.x.toFloat(), at.y.toFloat(), 0)
            val up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, at.x.toFloat(), at.y.toFloat(), 0)
            editor.view.dispatchTouchEvent(down)
            editor.view.dispatchTouchEvent(up)
            down.recycle()
            up.recycle()
        }
    }

    /** Page 1's text as PDFBox reads it from the note's PDF on disk. */
    private fun firstPageText(editor: Editor): String {
        val file = ui.runOnIdle { editor.state.document.pdfFile } ?: return ""
        PDFBoxResourceLoader.init(ui.activity.applicationContext)
        return runCatching {
            PDDocument.load(file).use { pdf -> PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(pdf) }
        }.getOrDefault("")
    }

    private fun tapToolbar(label: Int) {
        ui.onNodeWithContentDescription(ui.activity.getString(label)).performScrollTo().performClick()
    }
}
