package com.xnotes

import android.provider.DocumentsContract
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.canvas.CanvasView
import com.xnotes.core.template.TemplateCatalog
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.TemplateLibrary
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.MarkdownNoteTemplate
import com.xnotes.ui.TemplateThumbs
import java.io.File
import java.util.UUID
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T9: every template of the gallery makes a note, typed or handwritten, and each one is photographed. */
@RunWith(AndroidJUnit4::class)
class TemplatesDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    /** Home, open an empty typed note, "Start from a template", pick each card, check the note and screenshot it. */
    @Test fun everyTypedTemplateMakesANoteFromAnEmptyOne() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "templates-${UUID.randomUUID()}").apply { mkdir() }
        val shots = File(context.getExternalFilesDir(null), "template-shots").apply { mkdirs() }
        val picks = MarkdownNoteTemplate.entries.filter { it.asset != null }
        for (t in picks) File(folder, "Make ${t.name}.md").writeText("")
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            for (t in picks) {
                val note = "Make ${t.name}"
                ActivityScenario.launch(EditorActivity::class.java).use { scenario ->
                    compose.waitUntil(10_000) { compose.onAllNodesWithText(note).fetchSemanticsNodes().isNotEmpty() }
                    compose.onNodeWithText(note).performClick()
                    compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("typed-note")).fetchSemanticsNodes().isNotEmpty() }
                    val start = context.getString(R.string.typed_note_start_template)
                    compose.waitUntil(10_000) { compose.onAllNodesWithText(start).fetchSemanticsNodes().isNotEmpty() }
                    compose.onNodeWithText(start).performClick()
                    val card = compose.onNodeWithTag("template-card-${t.name.lowercase()}")
                    card.performScrollTo()
                    card.performClick()
                    val canvas = waitForCanvas(scenario)
                    val title = context.getString(t.label)
                    compose.waitUntil(10_000) {
                        var text = ""
                        scenario.onActivity { text = requireNotNull(canvas.state).document.flow.plainText() }
                        text.contains(title)
                    }
                    scenario.onActivity {
                        val text = requireNotNull(canvas.state).document.flow.plainText()
                        assertFalse("${t.name} keeps a field", text.contains("{{"))
                        assertTrue("${t.name} has a body", text.length > 60)
                    }
                    shoot(File(shots, "typed-${t.name.lowercase()}.png"))
                }
            }
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    /** The handwritten side: all fifteen page templates are in the library and draw a thumbnail. */
    @Test fun everyHandwrittenTemplateIsInTheLibraryAndDraws() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        TemplateLibrary.init(context)
        val byId = TemplateLibrary.all().associateBy { it.template.id }
        val shots = File(context.getExternalFilesDir(null), "template-shots").apply { mkdirs() }
        for (item in TemplateCatalog.items) {
            val e = byId[item.pageId]
            assertNotNull("${item.id} missing from the library", e)
            assertTrue(item.category.id in e!!.template.tags)
            val spec = TemplateThumbs.Spec(e.key, 210.0 to 297.0, com.xnotes.core.model.Rgba(120, 120, 120, 200), com.xnotes.core.model.Rgba(214, 72, 72, 200), com.xnotes.core.model.Rgba(255, 255, 255, 255), emptyMap(), emptyMap(), 420)
            val bmp = TemplateThumbs.render(e.template, spec, keep = false)
            assertNotNull("${item.id} did not draw", bmp)
            File(shots, "page-${item.id}.png").outputStream().use {
                bmp!!.asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        assertEquals(TemplateCatalog.items.size, byId.keys.count { it?.startsWith("xnotes.pro.") == true })
    }

    private fun shoot(file: File) {
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        file.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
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
