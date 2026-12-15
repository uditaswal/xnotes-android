package com.xnotes

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.xnotes.ui.Editor
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfToolsHubTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun appliesConsecutiveBatesNumbersToTheThreePagesInOneUndoStep() {
        val editor = openFixture()
        tapTool(R.string.pdf_tools_bates)
        val fields = ui.onAllNodes(hasSetTextAction())
        fields[0].performScrollTo().performTextReplacement("ABC")
        fields[3].performScrollTo().performTextReplacement("1-3")
        ui.onNodeWithText(label(R.string.apply)).performClick()

        PDDocument.load(exportVisiblePages(editor)).use { pdf ->
            assertEquals(3, pdf.numberOfPages)
            for (page in 1..3) {
                val text = PDFTextStripper().apply { startPage = page; endPage = page }.getText(pdf)
                assertTrue(text, text.contains("ABC00000$page"))
            }
        }

        tapUndo()
        PDDocument.load(exportVisiblePages(editor)).use { pdf ->
            assertFalse(PDFTextStripper().getText(pdf).contains("ABC00000"))
        }
    }

    @Test fun redactingThenUndoingDoesNotExportAnUnappliedMark() {
        val editor = openFixture()
        tapTool(R.string.pdf_tools_redact)
        waitForEditIdle()
        ui.onNode(hasSetTextAction()).performTextReplacement("Hello page one")
        ui.onNodeWithText(label(R.string.pdf_edit_mark_matches)).performClick()
        ui.onNodeWithText(ui.activity.getString(R.string.pdf_edit_apply_redactions, 1)).performClick()
        ui.onNodeWithText(label(R.string.pdf_edit_redact_confirm)).performClick()
        waitForEditIdle()

        ui.onNodeWithText(label(R.string.pdf_edit_undo)).performClick()
        waitForEditIdle()
        ui.onNodeWithText(label(R.string.pdf_edit_done)).performClick()
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText(label(R.string.pdf_edit_title)).fetchSemanticsNodes().isEmpty()
        }

        PDDocument.load(exportVisiblePages(editor)).use { pdf ->
            assertTrue(PDFTextStripper().getText(pdf).contains("Hello page one"))
            assertTrue(pdf.getPage(0).annotations.none { it.subtype == "Redact" })
        }
    }

    @Test fun compressDoesNotStageTheStoredCopyAfterAnUnsavedRedaction() {
        val editor = openFixture()
        val original = ui.runOnIdle {
            editor.autosaveUri = null
            requireNotNull(editor.state.document.pdfFile)
        }
        tapTool(R.string.pdf_tools_redact)
        waitForEditIdle()
        ui.onNode(hasSetTextAction()).performTextReplacement("Hello page one")
        ui.onNodeWithText(label(R.string.pdf_edit_mark_matches)).performClick()
        ui.onNodeWithText(ui.activity.getString(R.string.pdf_edit_apply_redactions, 1)).performClick()
        ui.onNodeWithText(label(R.string.pdf_edit_redact_confirm)).performClick()
        waitForEditIdle()
        ui.onNodeWithText(label(R.string.pdf_edit_done)).performClick()
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText(label(R.string.pdf_edit_title)).fetchSemanticsNodes().isEmpty()
        }
        val redacted = ui.runOnIdle { requireNotNull(editor.state.document.pdfFile) }
        assertTrue(redacted != original)
        PDDocument.load(redacted).use { pdf ->
            assertFalse(PDFTextStripper().getText(pdf).contains("Hello page one"))
            assertEquals(3, pdf.numberOfPages)
        }
        tapTool(R.string.pdf_compress_tile)
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText(label(R.string.pdf_handoff_save_first)).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("pdf-compress-presets").assertDoesNotExist()
    }

    private fun waitForEditIdle() {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText(label(R.string.pdf_edit_loading)).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test fun insertsABlankPageAndUndoesIt() {
        val editor = openFixture()
        tapTool(R.string.pdf_tools_blank)
        ui.onNodeWithText(label(R.string.add_page)).performClick()
        ui.runOnIdle { assertEquals(4, editor.pageCount) }
        tapUndo()
        ui.runOnIdle { assertEquals(3, editor.pageCount) }
    }

    @Test fun splitsTheFixtureIntoTwoPdfFiles() {
        val editor = openFixture()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val folder = "split-" + UUID.randomUUID()
        val resolver = ui.activity.contentResolver
        val tree = DocumentsContract.buildTreeDocumentUri("com.xnotes.pdf-tools-test", folder)
        val result = Intent().setData(tree)
        val monitor = Instrumentation.ActivityMonitor(
            IntentFilter(Intent.ACTION_OPEN_DOCUMENT_TREE),
            Instrumentation.ActivityResult(Activity.RESULT_OK, result),
            true,
        )
        instrumentation.addMonitor(monitor)
        try {
            tapTool(R.string.pdf_pages_split)
            ui.onNode(hasSetTextAction()).performTextReplacement("1–2 / 3")
            ui.onNodeWithText(label(R.string.pdf_pages_split_folder)).performClick()
            val saved = ui.activity.getString(R.string.pdf_pages_split_done, 2)
            ui.waitUntil(timeoutMillis = 30_000) {
                ui.onAllNodesWithText(saved).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(1, monitor.hits)
            val parts = resolver.call(tree, "test:listParts", folder, null)
                ?.getStringArray("names").orEmpty().sorted()
            assertEquals(2, parts.size)
            assertTrue(parts[0].endsWith("-p1-2.pdf"))
            assertTrue(parts[1].endsWith("-p3-3.pdf"))
            for ((index, pages) in listOf(2, 1).withIndex()) {
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, "$folder/${parts[index]}")
                checkNotNull(resolver.openInputStream(uri)).use { input ->
                    PDDocument.load(input).use { assertEquals(pages, it.numberOfPages) }
                }
            }
            ui.runOnIdle { assertEquals(3, editor.pageCount) }
        } finally {
            instrumentation.removeMonitor(monitor)
            resolver.call(tree, "test:cleanup", folder, null)
        }
    }

    private fun openFixture(): Editor {
        val fixture = TestDocs.fixture("text3.pdf")
        // Use the real activity's editor and file-open path without depending on a configured SAF root.
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        val activity = ui.activity
        ui.waitUntil(timeoutMillis = 15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also { editor ->
                activity.lifecycleScope.launch {
                    editor.openAsync(Uri.fromFile(fixture).toString(), fixture.name)
                }
            }
        }
        ui.waitUntil(timeoutMillis = 20_000) {
            ui.onAllNodesWithContentDescription(label(R.string.pdf_tools_title)).fetchSemanticsNodes().isNotEmpty()
        }
        ui.runOnIdle { assertEquals(3, editor.pageCount) }
        return editor
    }

    private fun exportVisiblePages(editor: Editor): ByteArray {
        val pages = ui.runOnIdle { (0 until editor.pageCount).toList() }
        return ByteArrayOutputStream().use { out ->
            editor.exportPagesToPdf(pages, out)
            out.toByteArray()
        }
    }

    private fun tapTool(resource: Int) {
        ui.onNodeWithContentDescription(label(R.string.pdf_tools_title)).performClick()
        ui.onNodeWithTag("pdf-tools-tiles").assertExists()
        ui.onNodeWithText(label(resource)).performScrollTo().performClick()
    }

    private fun tapUndo() {
        ui.onNodeWithContentDescription(label(R.string.undo)).performScrollTo().performClick()
    }

    private fun label(resource: Int): String = ui.activity.getString(resource)
}
