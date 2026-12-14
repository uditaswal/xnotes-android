package com.xnotes

import android.os.SystemClock
import android.provider.DocumentsContract
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.canvas.CanvasView
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import java.io.File
import java.util.UUID
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T22 on the device: tapping the chevron beside the first heading folds everything up to the next
 * heading of its level, so the note gets shorter, and tapping it again opens it to its old height.
 */
@RunWith(AndroidJUnit4::class)
class FoldDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun tappingTheChevronBesideAHeadingHidesItsBodyAndShrinksTheNote() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "fold-${UUID.randomUUID()}").apply { mkdir() }
        TestDocs.fixture("fold-note.md").copyTo(File(folder, "fold-note.md"))
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use { scenario ->
                compose.waitUntil(10_000) { compose.onAllNodesWithText("fold-note").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("fold-note").performClick()
                var canvas: CanvasView? = null
                compose.waitUntil(10_000) {
                    scenario.onActivity { canvas = findCanvas(it.window.decorView)?.takeIf { v -> v.state?.didInitialFit == true } }
                    canvas != null
                }
                val view = requireNotNull(canvas)
                fun height(): Double {
                    var h = 0.0
                    scenario.onActivity { h = requireNotNull(view.state).typedNoteHeight }
                    return h
                }
                compose.waitUntil(15_000) { height() > 1.0 }
                val open = height()

                tapChevron(scenario, view)
                compose.waitUntil(10_000) { height() < open - 1.0 }
                val folded = height()
                assertTrue("folding should shrink the note: $open then $folded", folded < open)

                tapChevron(scenario, view)
                compose.waitUntil(10_000) { height() > folded + 1.0 }
            }
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    /** The chevron stands in the left gutter beside the first line, which is near the top of the note. */
    private fun tapChevron(scenario: ActivityScenario<EditorActivity>, canvas: CanvasView) {
        val at = IntArray(2)
        scenario.onActivity {
            val density = canvas.resources.displayMetrics.density
            canvas.getLocationOnScreen(at)
            at[0] += (12 * density).toInt()
            at[1] += (56 * density).toInt()
        }
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at[0].toFloat(), at[1].toFloat(), 0)
            try { InstrumentationRegistry.getInstrumentation().sendPointerSync(event) } finally { event.recycle() }
        }
    }

    private fun findCanvas(view: View): CanvasView? {
        if (!view.isShown) return null
        if (view is CanvasView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findCanvas(view.getChildAt(i))?.let { return it }
        return null
    }
}
