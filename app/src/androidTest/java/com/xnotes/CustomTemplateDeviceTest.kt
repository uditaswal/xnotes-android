package com.xnotes

import android.provider.DocumentsContract
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.assertExists
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.TemplateLibrary
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import java.io.File
import java.util.UUID
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CustomTemplateDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun createAndEditACustomPageTemplate() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "template-edit-${UUID.randomUUID()}").apply { mkdir() }
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        val name = "Grid ${UUID.randomUUID()}"
        fun label(id: Int) = context.getString(id)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use {
                compose.waitUntil(10_000) { compose.onAllNodesWithText(label(R.string.new_note_menu)).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(label(R.string.new_note_menu)).performClick()
                compose.onNodeWithContentDescription(label(R.string.add_template)).performClick()
                compose.onNodeWithText(label(R.string.template_create_custom)).performClick()
                compose.onNodeWithText(label(R.string.template_pattern_grid)).performScrollTo().performClick()
                compose.onNode(hasSetTextAction()).performTextReplacement(name)
                compose.onNodeWithText(label(R.string.template_visual_cream)).performScrollTo().performClick()
                compose.onNodeWithText(label(R.string.save)).performScrollTo().performClick()
                compose.waitUntil(15_000) { TemplateLibrary.all().any { it.template.name == name } }
                compose.waitUntil(10_000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(name).performTouchInput { longClick() }
                compose.onNodeWithText(label(R.string.template_edit_copy)).performClick()
                compose.onNodeWithText(label(R.string.template_show_source)).performScrollTo().performClick()
                compose.onNodeWithTag("custom-template-source").assertExists()
                compose.onNodeWithText(label(R.string.cancel)).performScrollTo().performClick()
            }
        } finally {
            TemplateLibrary.all().filter { it.template.name == name }.forEach { TemplateLibrary.remove(it.key) }
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }
}
