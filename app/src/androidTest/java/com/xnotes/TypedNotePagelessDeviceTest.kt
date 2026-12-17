package com.xnotes

import android.provider.DocumentsContract
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.canvas.CanvasView
import com.xnotes.core.md.MarkdownLinks
import com.xnotes.core.text.ListKind
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T8: a typed note is one endless page that scrolls to its end, and the format bar reaches the flow. */
@RunWith(AndroidJUnit4::class)
class TypedNotePagelessDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun twoHundredLinesStayOnOnePageAndScrollToTheEnd() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "pageless-${UUID.randomUUID()}").apply { mkdir() }
        val name = "Pageless fixture"
        File(folder, "$name.md").writeText("")
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use { scenario ->
                compose.waitUntil(10_000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(name).performClick()
                compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("typed-note")).fetchSemanticsNodes().isNotEmpty() }
                val canvas = waitForCanvas(scenario)
                val panel = context.getString(R.string.side_panel)
                compose.onNodeWithContentDescription(panel).performClick()
                compose.onNodeWithContentDescription(context.getString(R.string.contents)).assertExists()
                compose.onNodeWithContentDescription(context.getString(R.string.comments_title)).performClick()
                compose.onNodeWithContentDescription(context.getString(R.string.tasks_title)).assertExists()
                compose.onNodeWithContentDescription(panel).performClick()

                tapBody(scenario, canvas)
                compose.waitUntil(5_000) {
                    var active = false
                    scenario.onActivity { active = canvas.onCheckIsTextEditor() }
                    active
                }
                scenario.onActivity {
                    val text = (1..200).joinToString("\n") { "Line $it of the endless note" }
                    assertTrue(requireNotNull(canvas.onCreateInputConnection(EditorInfo())).commitText(text, 1))
                }
                compose.waitUntil(10_000) {
                    var typed = false
                    scenario.onActivity { typed = requireNotNull(canvas.state).document.flow.plainText().contains("Line 200 of") }
                    typed
                }
                scenario.onActivity {
                    val state = requireNotNull(canvas.state)
                    // No page boundary: one page rect, and the content is taller than the screen.
                    assertEquals(1, state.document.pages.size)
                    assertEquals(1, state.pageRects.size)
                    assertTrue(state.contentH * state.zoom > state.viewportH)
                    state.scrollY = Double.MAX_VALUE / 4
                    state.clampScroll()
                    assertTrue(state.visibleContentRect().bottom >= state.contentH - 1.0)
                    assertTrue(state.scrollY > 0.0)
                }
            }
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    @Test fun formatBarChecklistButtonTurnsTheCaretLineIntoATask() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "pageless-${UUID.randomUUID()}").apply { mkdir() }
        val name = "Checklist fixture"
        File(folder, "$name.md").writeText("")
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use { scenario ->
                compose.waitUntil(10_000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(name).performClick()
                val canvas = waitForCanvas(scenario)
                tapBody(scenario, canvas)
                compose.waitUntil(5_000) {
                    var active = false
                    scenario.onActivity { active = canvas.onCheckIsTextEditor() }
                    active
                }
                scenario.onActivity {
                    assertTrue(requireNotNull(canvas.onCreateInputConnection(EditorInfo())).commitText("Buy milk", 1))
                }
                val checklist = hasContentDescription(context.getString(R.string.checkbox_item))
                compose.waitUntil(10_000) { compose.onAllNodes(checklist).fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(checklist).assertIsDisplayed()
                compose.onNode(checklist).performClick()
                compose.waitUntil(5_000) {
                    var task = false
                    scenario.onActivity {
                        task = requireNotNull(canvas.state).document.flow.paragraphs.any { it.list == ListKind.CHECK }
                    }
                    task
                }
            }
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    @Test fun moreEditingToolsCanUnderlineAWikiLinkWithoutAddingAPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "underline-${UUID.randomUUID()}").apply { mkdir() }
        val name = "Underline fixture"
        val note = File(folder, "$name.md").apply { writeText("[[Destination|Underlined]] words\n") }
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use { scenario ->
                compose.waitUntil(10_000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(name).performClick()
                val canvas = waitForCanvas(scenario)
                tapBody(scenario, canvas)
                compose.waitUntil(5_000) {
                    var active = false
                    scenario.onActivity { active = canvas.onCheckIsTextEditor() }
                    active
                }
                scenario.onActivity {
                    val input = requireNotNull(canvas.onCreateInputConnection(EditorInfo()))
                    assertTrue(input.setSelection(0, "Underlined".length))
                }
                compose.onNodeWithContentDescription(context.getString(R.string.typed_edit_more)).performClick()
                compose.onNodeWithText(context.getString(R.string.underline)).performClick()
                scenario.onActivity {
                    val doc = requireNotNull(canvas.state).document
                    assertEquals(1, doc.pages.size)
                    assertTrue(doc.flow.paragraphs.any { p ->
                        p.runs.any {
                            it.text == "Underlined" && it.style.underline &&
                                MarkdownLinks.wikiSource(it.style.link) == "Destination|Underlined"
                        }
                    })
                }
                compose.waitUntil(15_000) {
                    note.readText().contains("<u>[[Destination|Underlined]]</u> words")
                }
            }
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    /** A finger tap near the top of the body, where the first line of an empty note sits. */
    private fun tapBody(scenario: ActivityScenario<EditorActivity>, canvas: CanvasView) {
        val at = IntArray(2)
        scenario.onActivity {
            canvas.getLocationOnScreen(at)
            at[0] += canvas.width / 2
            at[1] += (48 * canvas.resources.displayMetrics.density).toInt()
        }
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at[0].toFloat(), at[1].toFloat(), 0)
            try { InstrumentationRegistry.getInstrumentation().sendPointerSync(event) } finally { event.recycle() }
        }
    }

    private fun waitForCanvas(scenario: ActivityScenario<EditorActivity>): CanvasView {
        var canvas: CanvasView? = null
        compose.waitUntil(10_000) {
            scenario.onActivity { canvas = findCanvas(it.window.decorView)?.takeIf { view -> view.state?.didInitialFit == true } }
            canvas != null
        }
        return requireNotNull(canvas)
    }

    private fun findCanvas(view: View): CanvasView? {
        if (!view.isShown) return null
        if (view is CanvasView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findCanvas(view.getChildAt(i))?.let { return it }
        }
        return null
    }
}
