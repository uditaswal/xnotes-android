package com.xnotes

import android.net.Uri
import androidx.compose.ui.test.hasSetTextAction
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
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.xnotes.ui.Editor
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfMarksDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun footerWithPageAndPagesIsWrittenOnAllThreePagesAndUndoes() {
        val editor = openFixture()
        tapTool(R.string.pdf_tools_header_footer)
        // Fields in order: six slots, then the font size, then the page range.
        ui.onAllNodes(hasSetTextAction())[4].performScrollTo().performTextReplacement("Page {page} of {pages}")
        ui.onNodeWithText(label(R.string.apply)).performScrollTo().performClick()

        PDDocument.load(exportVisiblePages(editor)).use { pdf ->
            assertEquals(3, pdf.numberOfPages)
            for (page in 1..3) {
                val text = PDFTextStripper().apply { startPage = page; endPage = page }.getText(pdf)
                assertTrue(text, text.contains("Page $page of 3"))
            }
        }

        ui.onNodeWithContentDescription(label(R.string.undo)).performScrollTo().performClick()
        PDDocument.load(exportVisiblePages(editor)).use { pdf ->
            assertFalse(PDFTextStripper().getText(pdf).contains("of 3"))
        }
    }

    @Test fun pageNumbersSkipTheFirstPage() {
        val editor = openFixture()
        tapTool(R.string.pdf_tools_page_numbers)
        ui.onNodeWithText(label(R.string.pdf_marks_skip_first)).performScrollTo().performClick()
        ui.onNodeWithText(label(R.string.apply)).performScrollTo().performClick()
        PDDocument.load(exportVisiblePages(editor)).use { pdf ->
            val first = PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(pdf)
            val second = PDFTextStripper().apply { startPage = 2; endPage = 2 }.getText(pdf)
            assertFalse(first, first.trim().endsWith("1"))
            assertTrue(second, second.contains("2"))
        }
    }

    @Test fun flatTextWatermarkIsSearchableOnEveryPage() {
        val editor = openFixture()
        tapTool(R.string.pdf_tools_watermark)
        ui.onNodeWithText(label(R.string.pdf_marks_flat)).performScrollTo().performClick()
        ui.onNodeWithText(label(R.string.apply)).performScrollTo().performClick()
        PDDocument.load(exportVisiblePages(editor)).use { pdf ->
            for (page in 1..3) {
                val text = PDFTextStripper().apply { startPage = page; endPage = page }.getText(pdf)
                assertTrue(text, text.contains(label(R.string.pdf_pages_draft)))
            }
        }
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

    private fun label(resource: Int): String = ui.activity.getString(resource)
}
