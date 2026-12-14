package com.xnotes

import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.canvas.CanvasView
import com.xnotes.core.text.FlowLayout
import com.xnotes.core.text.FlowPos
import com.xnotes.platform.AndroidTextMeasurer
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.flowBox
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibrarySearchDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun typingOnPageTwoCanBeFoundAndReopenedFromHome() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "search-${UUID.randomUUID()}").apply { mkdir() }
        val name = "Typed search fixture"
        val note = File(folder, "$name.md")
        TestDocs.fixture("search-typed.md").copyTo(note)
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

                // Set up the edit on page two, then use the same touch and IME path as handwriting-free typing.
                val canvas = waitForCanvas(scenario)
                val tap = IntArray(2)
                scenario.onActivity {
                    val state = requireNotNull(canvas.state)
                    val document = state.document
                    state.goToPage(1)
                    val frame = FlowLayout(AndroidTextMeasurer()).layout(
                        document.flow, document.pages.map { it.flowBox(document) }, document.dpi,
                    )
                    val paragraph = document.flow.paragraphs.indexOfLast { it.plainText().contains("Type here") }
                    val (page, caret) = requireNotNull(frame.caretRect(FlowPos(paragraph, document.flow.paragraphs[paragraph].plainText().length)))
                    assertEquals(1, page)
                    val point = state.contentToViewport(state.fromPageSpace(page, caret.center))
                    canvas.getLocationOnScreen(tap)
                    tap[0] += point.x.toInt()
                    tap[1] += point.y.toInt()
                }
                val down = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, tap[0].toFloat(), tap[1].toFloat(), 0)
                    try { instrumentation.sendPointerSync(event) } finally { event.recycle() }
                }
                compose.waitUntil(5_000) {
                    var active = false
                    scenario.onActivity { active = canvas.onCheckIsTextEditor() }
                    active
                }
                scenario.onActivity {
                    assertTrue(requireNotNull(canvas.onCreateInputConnection(EditorInfo())).commitText(" udit Café", 1))
                    it.onBackPressedDispatcher.onBackPressed() // End text entry and flush the typing burst.
                    assertTrue(requireNotNull(canvas.state).document.flow.plainText().contains("udit"))
                    // Leave a different page in the view history so opening alone cannot pass the test.
                    requireNotNull(canvas.state).goToPage(0)
                }
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                compose.waitUntil(10_000) { note.readText().contains("udit") }

                val field = compose.onNode(
                    hasSetTextAction() and hasAnyAncestor(hasTestTag("library-search-field")),
                    useUnmergedTree = true,
                )
                field.performClick()
                val result = hasAnyAncestor(hasTestTag("library-search-results")) and hasText(name)
                field.performTextInput("CAFE")
                compose.waitUntil(10_000) { compose.onAllNodes(result).fetchSemanticsNodes().isNotEmpty() }
                field.performTextReplacement("udit")
                val markedMatch = SemanticsMatcher("snippet highlights udit") { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text ->
                        text.spanStyles.any { text.text.substring(it.start, it.end).equals("udit", ignoreCase = true) }
                    }
                }
                val excerpt = hasAnyAncestor(hasTestTag("library-search-results")) and markedMatch
                compose.waitUntil(10_000) { compose.onAllNodes(excerpt, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(context.getString(R.string.note_search_page, 2)).assertIsDisplayed()
                compose.onNode(result).performClick()

                val reopened = waitForCanvas(scenario)
                compose.waitUntil(10_000) {
                    var atHit = false
                    scenario.onActivity {
                        val state = reopened.state
                        atHit = state != null && state.currentPageIndex() == 1 &&
                            state.document.flow.paragraphs.any { it.plainText().contains("udit") } &&
                            state.document.path?.let { DocumentsContract.getDocumentId(Uri.parse(it)).endsWith("/$name.md") } == true
                    }
                    atHit
                }
            }
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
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
