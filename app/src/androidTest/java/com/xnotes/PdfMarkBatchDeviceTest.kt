package com.xnotes

import android.net.Uri
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xnotes.core.model.TextItem
import com.xnotes.ui.Editor
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfMarkBatchDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun batesBatchSurvivesEditablePdfSaveAndCanBeEditedAndDeleted() {
        val fixture = TestDocs.fixture("text3.pdf")
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        ui.waitUntil(15_000) { ui.runOnIdle { field.get(ui.activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(ui.activity) as Editor).also {
                ui.activity.lifecycleScope.launch { it.openAsync(Uri.fromFile(fixture).toString(), fixture.name) }
            }
        }
        ui.waitUntil(20_000) { ui.runOnIdle { editor.hasPdf && editor.pageCount == 3 } }
        fun label(id: Int) = ui.activity.getString(id)
        ui.onNodeWithContentDescription(label(R.string.pdf_tools_title)).performClick()
        ui.onNodeWithText(label(R.string.pdf_tools_bates)).performScrollTo().performClick()
        // Prefix, start, digits, size, page range.
        ui.onAllNodes(hasSetTextAction())[0].performTextReplacement("CASE-")
        ui.onAllNodes(hasSetTextAction())[4].performScrollTo().performTextReplacement("1-3")
        ui.onNodeWithText(label(R.string.apply)).performClick()
        fun marks() = editor.state.document.pages.flatMap { it.items }.filter { it.pdfMark != null }
        ui.waitUntil(10_000) { ui.runOnIdle { marks().size == 3 } }
        fun selectFirst() {
            ui.runOnIdle {
                val item = editor.state.document.pages[0].items.first { it.pdfMark != null }
                editor.controller.selectPlaced(0, listOf(item))
            }
        }
        selectFirst()
        ui.onNodeWithContentDescription(label(R.string.edit_text)).performClick()
        ui.onNodeWithText(label(R.string.pdf_mark_batch)).performClick()
        ui.onAllNodes(hasSetTextAction())[0].performScrollTo().performTextReplacement("NEW-")
        ui.onNodeWithText(label(R.string.apply)).performClick()
        ui.runOnIdle {
            assertTrue(marks().all { (it as TextItem).text.startsWith("NEW-") })
            editor.undo()
            assertTrue(marks().all { (it as TextItem).text.startsWith("CASE-") })
            editor.redo()
            assertTrue(marks().all { (it as TextItem).text.startsWith("NEW-") })
        }
        val target = File(ui.activity.cacheDir, "batch-editable.pdf").also { it.delete() }
        val saved = CountDownLatch(1)
        var ok = false
        ui.runOnIdle { editor.savePdfAs(Uri.fromFile(target).toString(), target.name) { ok = it; saved.countDown() } }
        check(saved.await(30, TimeUnit.SECONDS))
        assertTrue(ok)
        val before = ui.runOnIdle { editor.state.document }
        ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(target).toString(), target.name) } }
        ui.waitUntil(20_000) { ui.runOnIdle { editor.state.document !== before && marks().size == 3 } }
        assertEquals(1, ui.runOnIdle { marks().map { it.pdfMark!!.id }.distinct().size })
        selectFirst()
        ui.onNodeWithContentDescription(label(R.string.delete)).performClick()
        ui.onNodeWithText(label(R.string.pdf_mark_batch)).performClick()
        ui.onNodeWithText(label(R.string.delete)).performClick()
        ui.runOnIdle {
            assertTrue(marks().isEmpty())
            editor.undo()
            assertEquals(3, marks().size)
            editor.redo()
            assertTrue(marks().isEmpty())
        }
        target.delete()
    }
}
