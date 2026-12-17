package com.xnotes

import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.StickyItem
import org.junit.Assert.assertNotEquals
import com.xnotes.ui.Editor
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfSelectionMenuDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun moveAndArrowBothKeepTextActionsInANarrowPane() {
        val fixture = TestDocs.fixture("text3.pdf")
        val activity = ui.activity
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        ui.waitUntil(15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also {
                activity.lifecycleScope.launch { it.openAsync(Uri.fromFile(fixture).toString(), fixture.name) }
            }
        }
        ui.waitUntil(20_000) { ui.runOnIdle { editor.hasPdf && editor.pageCount == 3 } }
        val original = ui.runOnIdle { editor.preferences }
        val originalWidth = ui.runOnIdle { editor.state.viewportW }
        val narrowWidth = (250 * activity.resources.displayMetrics.density).toInt()
        ui.runOnIdle { editor.applyPreferences(original.copy(fingerDraws = true)) }
        try {
            for (tool in listOf(R.string.tool_pan, R.string.tool_select)) {
                ui.runOnIdle { editor.pdfText.clear() }
                ui.onNodeWithContentDescription(activity.getString(tool)).performScrollTo().performClick()
                ui.runOnIdle { editor.state.viewportW = narrowWidth }
                holdPdfText(editor)
                val copy = activity.getString(R.string.copy)
                ui.waitUntil(10_000) { ui.onAllNodesWithContentDescription(copy).fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithContentDescription(copy).assertIsDisplayed()
                ui.onNodeWithContentDescription(activity.getString(R.string.source_split_quote)).assertIsDisplayed()
                ui.onNode(
                    hasAnyAncestor(hasTestTag("pdf-selection-more")) and
                        hasContentDescription(activity.getString(R.string.more)),
                ).performClick()
                ui.onNodeWithText(activity.getString(R.string.markup_squiggly)).assertIsDisplayed()
            }
        } finally {
            ui.runOnIdle {
                editor.pdfText.clear()
                editor.state.viewportW = originalWidth
                editor.applyPreferences(original)
            }
        }
    }

    @Test fun stickyCanBeCopiedAndPastedBesidePdfText() {
        val fixture = TestDocs.fixture("text3.pdf")
        val activity = ui.activity
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        ui.waitUntil(15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also {
                activity.lifecycleScope.launch { it.openAsync(Uri.fromFile(fixture).toString(), fixture.name) }
            }
        }
        ui.waitUntil(20_000) { ui.runOnIdle { editor.hasPdf && editor.pageCount == 3 } }

        fun moreActions() {
            ui.onNode(hasAnyAncestor(hasTestTag("pdf-selection-more")) and
                hasContentDescription(activity.getString(R.string.more))).performClick()
        }

        holdPdfText(editor)
        moreActions()
        ui.onNodeWithText(activity.getString(R.string.sticky_note_add)).performClick()
        ui.waitUntil(20_000) { ui.onAllNodesWithContentDescription(activity.getString(R.string.sticky_collapse)).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasAnyAncestor(hasTestTag("sticky-card")) and
            hasContentDescription(activity.getString(R.string.copy))).performClick()
        holdPdfText(editor)
        moreActions()
        ui.onNodeWithText(activity.getString(R.string.paste_here)).performClick()
        ui.waitUntil(20_000) {
            ui.runOnIdle { editor.state.document.pages.sumOf { page -> page.items.count { it is StickyItem } } == 2 }
        }
        val ids = ui.runOnIdle {
            editor.state.document.pages.flatMap { it.items }.filterIsInstance<StickyItem>().map { it.id }
        }
        assertNotEquals(ids[0], ids[1])
    }

    @Test fun markupColourIsAvailableFromTheSelection() {
        val fixture = TestDocs.fixture("text3.pdf")
        val activity = ui.activity
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        ui.waitUntil(15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also {
                activity.lifecycleScope.launch { it.openAsync(Uri.fromFile(fixture).toString(), fixture.name) }
            }
        }
        ui.waitUntil(20_000) { ui.runOnIdle { editor.hasPdf && editor.pageCount == 3 } }
        holdPdfText(editor)
        ui.onNode(hasAnyAncestor(hasTestTag("pdf-selection-more")) and
            hasContentDescription(activity.getString(R.string.more))).performClick()
        ui.onNodeWithText(activity.getString(R.string.markup_colour)).performClick()
        ui.onNodeWithContentDescription(activity.getString(R.string.selection_markup_swatch, 1)).performClick()
        ui.onNodeWithContentDescription(activity.getString(R.string.markup_highlight)).performClick()
        ui.waitUntil(20_000) {
            ui.runOnIdle { editor.state.document.pages.any { it.markups.isNotEmpty() } }
        }
    }

    private fun holdPdfText(editor: Editor) {
        val down = SystemClock.uptimeMillis()
        val at = ui.runOnIdle {
            val state = editor.state
            val pxPerPt = state.document.dpi / 72.0
            state.contentToViewport(state.fromPageSpace(0, Pt(110.0 * pxPerPt, (792.0 - 724.0) * pxPerPt)))
        }
        fun send(action: Int) = ui.runOnIdle {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.x.toFloat(), at.y.toFloat(), 0)
            editor.view.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN)
        try {
            ui.waitUntil(10_000) { ui.runOnIdle { editor.pdfText.selection != null } }
        } finally {
            send(MotionEvent.ACTION_UP)
        }
    }
}
