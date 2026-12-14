package com.xnotes

import android.provider.DocumentsContract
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T21 on the device: a note whose only body is `![[embed-source#Plan]]` grows to hold that section,
 * and after the source is edited a fresh open shows the new, longer text. The embed is drawn on the
 * canvas, so its presence is read from the height the note takes.
 */
@RunWith(AndroidJUnit4::class)
class EmbedDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun openHeight(host: String): Double {
        var height = 0.0
        ActivityScenario.launch(EditorActivity::class.java).use { scenario ->
            compose.waitUntil(10_000) { compose.onAllNodesWithText(host).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(host).performClick()
            var canvas: CanvasView? = null
            compose.waitUntil(10_000) {
                scenario.onActivity { canvas = findCanvas(it.window.decorView)?.takeIf { v -> v.state?.didInitialFit == true } }
                canvas != null
            }
            compose.waitUntil(15_000) {
                scenario.onActivity { height = requireNotNull(canvas?.state).typedNoteHeight }
                height > 1.0
            }
            Thread.sleep(2_000) // the target is read off the main thread, then the note is laid out again
            scenario.onActivity { height = requireNotNull(canvas?.state).typedNoteHeight }
        }
        return height
    }

    @Test fun editingTheSourceChangesWhatTheEmbedShowsOnTheNextOpen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "embed-${UUID.randomUUID()}").apply { mkdir() }
        val source = File(folder, "embed-source.md")
        TestDocs.fixture("embed-source.md").copyTo(source)
        TestDocs.fixture("embed-host.md").copyTo(File(folder, "embed-host.md"))
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            val before = openHeight("embed-host")
            source.writeText(source.readText().replace("First step of the plan.", (1..8).joinToString("\n\n") { "Step $it of the new plan." }))
            val after = openHeight("embed-host")
            assertTrue("the embed should make the note taller than its two text lines", before > 0.0)
            assertTrue("the edited source should lengthen the embed: $before then $after", after > before)
            assertEquals(false, after.isNaN())
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    private fun findCanvas(view: View): CanvasView? {
        if (!view.isShown) return null
        if (view is CanvasView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findCanvas(view.getChildAt(i))?.let { return it }
        return null
    }
}
