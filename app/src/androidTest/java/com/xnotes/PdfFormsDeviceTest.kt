package com.xnotes

import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.xnotes.core.geometry.Pt
import com.xnotes.core.tools.Tool
import com.xnotes.ui.Editor
import com.xnotes.ui.pdfForms
import java.io.File
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T15 on the device: open the AcroForm fixture, tap the name field and type into it, step to the
 * country box with Next and pick France, tick the check box with a tap; save, open again, and the
 * values are in the PDF. Then PDF tools ▸ Forms ▸ Flatten leaves no fields.
 */
@RunWith(AndroidJUnit4::class)
class PdfFormsDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun fillsTheFormKeepsTheValuesAndFlattens() {
        val editor = openFixture()
        ui.runOnIdle { editor.selectTool(Tool.PAN) }
        ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.pdfForms?.fields?.isNotEmpty() == true } }
        // Let the page's display map load before the tap.
        SystemClock.sleep(500)

        // The "name" field is at [20 350 280 372].
        tapPdf(editor, 150.0, 361.0)
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("pdf-form-field").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("pdf-form-field").performTextInput("Udit Aswal")

        // Next, in the PDF's tab order, is the country box (check boxes are tapped, not stepped to).
        ui.onNodeWithTag("pdf-form-next").performClick()
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithText("France").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("France").performClick()
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("pdf-form-editor").fetchSemanticsNodes().isEmpty() }

        // The check box at [20 310 36 326] turns at a tap.
        tapPdf(editor, 28.0, 318.0)
        ui.waitUntil(timeoutMillis = 20_000) { fieldValue(editor, "agree") == "Yes" }
        assertEquals("Udit Aswal", fieldValue(editor, "name"))
        // PDFBox writes a choice value as a list, "[fr]".
        assertTrue(fieldValue(editor, "country").orEmpty().contains("fr"))

        // Saved as a note and opened again, the values are still in its PDF and shown.
        val target = File(ui.activity.cacheDir, "form-filled.xnote").also { it.delete() }
        val saved = java.util.concurrent.CountDownLatch(1)
        ui.runOnIdle { editor.saveAs(Uri.fromFile(target).toString(), target.name) { saved.countDown() } }
        check(saved.await(30, java.util.concurrent.TimeUnit.SECONDS)) { "the save did not finish" }
        ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(target).toString(), target.name) } }
        ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.state.document.path == Uri.fromFile(target).toString() && editor.hasPdf } }
        assertEquals("Udit Aswal", fieldValue(editor, "name"))
        ui.waitUntil(timeoutMillis = 20_000) {
            ui.runOnIdle { editor.pdfForms?.fields?.firstOrNull { it.name == "name" }?.text == "Udit Aswal" }
        }

        // PDF tools ▸ Forms ▸ Flatten: no fields are left.
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.pdf_tools_title)).performScrollTo().performClick()
        ui.onNodeWithText(ui.activity.getString(R.string.pdf_forms_tile)).performScrollTo().performClick()
        ui.waitUntil(timeoutMillis = 10_000) { ui.onAllNodesWithTag("pdf-forms-flatten").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("pdf-forms-flatten").performClick()
        ui.onAllNodesWithText(ui.activity.getString(R.string.pdf_forms_flatten)).onLast().performClick()
        ui.waitUntil(timeoutMillis = 20_000) { fieldCount(editor) == 0 }
        ui.waitUntil(timeoutMillis = 20_000) { ui.runOnIdle { editor.pdfForms?.fields?.isEmpty() == true } }
    }

    private fun openFixture(): Editor {
        val fixture = TestDocs.fixture("acroform.pdf")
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
        ui.runOnIdle { assertEquals(1, editor.pageCount) }
        return editor
    }

    /** A tap on the canvas at user-space point ([x], [y]) of the fixture's one 300 × 400 page. */
    private fun tapPdf(editor: Editor, x: Double, y: Double) {
        ui.runOnIdle {
            val state = editor.state
            val pxPerPt = state.document.dpi / 72.0
            val local = Pt(x * pxPerPt, (PAGE_HEIGHT - y) * pxPerPt)
            val at = state.contentToViewport(state.fromPageSpace(0, local))
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, at.x.toFloat(), at.y.toFloat(), 0)
            val up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, at.x.toFloat(), at.y.toFloat(), 0)
            editor.view.dispatchTouchEvent(down)
            editor.view.dispatchTouchEvent(up)
            down.recycle()
            up.recycle()
        }
    }

    /** Field [name]'s value as PDFBox reads it from the note's PDF on disk; null when it has none. */
    private fun fieldValue(editor: Editor, name: String): String? = withForm(editor) { form ->
        form?.getField(name)?.valueAsString
    }

    /** How many fields the note's PDF has, as PDFBox reads it. */
    private fun fieldCount(editor: Editor): Int = withForm(editor) { form -> form?.fields?.size ?: 0 } ?: -1

    private fun <T> withForm(editor: Editor, read: (com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm?) -> T): T? {
        val file = ui.runOnIdle { editor.state.document.pdfFile } ?: return null
        PDFBoxResourceLoader.init(ui.activity.applicationContext)
        return runCatching { PDDocument.load(file).use { pdf -> read(pdf.documentCatalog.acroForm) } }.getOrNull()
    }

    private companion object {
        const val PAGE_HEIGHT = 400.0
    }
}
