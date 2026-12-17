package com.xnotes

import android.net.Uri
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.xnotes.core.model.StickyItem
import com.xnotes.ui.Editor
import com.xnotes.ui.SidePanelTab
import java.io.File
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T10 on the device: add a sticky on a PDF page, type, collapse it to its edge tab, save and
 * reopen to see the tab again, find it under Side panel, Bookmarks, and export a PDF with a /Text
 * annotation. The home-screen widget is checked by hand.
 */
@RunWith(AndroidJUnit4::class)
class StickyDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun stickyOnAPdfCollapsesToAnEdgeTabListsInBookmarksAndExports() {
        val editor = openFixture()
        insertFromToolbar()
        ui.onNodeWithTag("sticky-title").performClick().performTextInput("Review")
        ui.onNodeWithTag("sticky-text").performClick().performTextInput("Check clause 4")

        // Collapse: the card goes and the page's edge tab stays, in the same colour.
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.sticky_collapse)).performClick()
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("sticky-card").fetchSemanticsNodes().isEmpty() }
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("sticky-flag").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, ui.runOnIdle { editor.state.document.pages.sumOf { p -> p.items.count { it is StickyItem } } })

        // Saved and opened again, the tab is still there.
        val target = File(ui.activity.cacheDir, "sticky.xnote").also { it.delete() }
        val saved = java.util.concurrent.CountDownLatch(1)
        ui.runOnIdle { editor.saveAs(Uri.fromFile(target).toString(), target.name) { saved.countDown() } }
        check(saved.await(30, java.util.concurrent.TimeUnit.SECONDS)) { "the save did not finish" }
        ui.runOnIdle { ui.activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(target).toString(), target.name) } }
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("sticky-flag").fetchSemanticsNodes().isNotEmpty() }

        // Side panel, Bookmarks lists it; tapping opens its card.
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.bookmarks)).performScrollTo().performClick()
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("sticky-row").fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodesWithTag("sticky-row")[0].performClick()
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("sticky-card").fetchSemanticsNodes().isNotEmpty() }

        assertTrue(ui.runOnIdle { editor.sidebarVisible && editor.sidePanelTab == SidePanelTab.BOOKMARKS })
        ui.onNodeWithTag("sticky-title").performClick().performTextReplacement("Reviewed")
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.sticky_collapse)).performClick()
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("sticky-card").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("Reviewed").fetchSemanticsNode()
        assertTrue(ui.runOnIdle { editor.sidebarVisible && editor.state.document.pages.flatMap { it.items }.filterIsInstance<StickyItem>().single().content.title == "Reviewed" })
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.close)).performClick()
        assertTrue(ui.runOnIdle { !editor.sidebarVisible })

        // The exported PDF carries a /Text annotation with the words.
        val pdf = File(ui.activity.cacheDir, "sticky-export.pdf").also { it.delete() }
        ui.runOnIdle { pdf.outputStream().use { editor.exportPdf(it) } }
        PDFBoxResourceLoader.init(ui.activity.applicationContext)
        PDDocument.load(pdf).use { doc ->
            val notes = (0 until doc.numberOfPages).flatMap { doc.getPage(it).annotations }.filterIsInstance<PDAnnotationText>()
            assertTrue(notes.any { it.contents == "Check clause 4" })
        }
    }

    @Test fun longPressFlagCopiesAndPastesAnIndependentSticky() {
        val editor = openFixture()
        insertFromToolbar()
        ui.onNodeWithTag("sticky-title").performClick().performTextReplacement("Review")
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.sticky_collapse)).performClick()
        ui.waitUntil(20_000) { ui.onAllNodesWithTag("sticky-flag").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("sticky-flag").performTouchInput { longClick() }
        ui.onNodeWithText(ui.activity.getString(R.string.copy)).performClick()
        ui.onNodeWithTag("sticky-flag").performTouchInput { longClick() }
        ui.onNodeWithText(ui.activity.getString(R.string.paste_here)).performClick()
        ui.waitUntil(20_000) {
            ui.runOnIdle { editor.state.document.pages.flatMap { it.items }.filterIsInstance<StickyItem>().size == 2 }
        }
        val notes = ui.runOnIdle { editor.state.document.pages.flatMap { it.items }.filterIsInstance<StickyItem>() }
        assertEquals("Review", notes[1].content.title)
        assertTrue(notes[0].id != notes[1].id)
    }

    @Test fun handwrittenNoteCanCreateAndFindATitledSticky() {
        val editor = openFixture()
        ui.runOnIdle { editor.newNote() }
        insertFromToolbar()
        ui.onNodeWithTag("sticky-title").performClick().performTextInput("Meeting")
        ui.onNodeWithTag("sticky-text").performClick().performTextInput("Bring notes")
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.sticky_collapse)).performClick()
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.bookmarks)).performScrollTo().performClick()
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("sticky-row").fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodesWithTag("sticky-row")[0].performClick()
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("sticky-card").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(ui.runOnIdle { editor.sidebarVisible })
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.close)).performTouchInput { click() }
        assertTrue(ui.runOnIdle { !editor.sidebarVisible })
        ui.onNodeWithTag("sticky-card").fetchSemanticsNode()
    }

    private fun insertFromToolbar() {
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.insert)).performScrollTo().performClick()
        ui.onNodeWithContentDescription(ui.activity.getString(R.string.sticky_note_add)).performClick()
        ui.waitUntil(timeoutMillis = 20_000) { ui.onAllNodesWithTag("sticky-card").fetchSemanticsNodes().isNotEmpty() }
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
