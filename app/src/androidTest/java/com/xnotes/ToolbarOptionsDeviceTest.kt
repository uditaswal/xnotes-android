package com.xnotes

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolbarOptionsDeviceTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun preferencesShowAndHideToolsAndOpenTheSwatchPicker() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = SettingsRepository(context)
        val previous = repo.load()
        val settings = previous.copy(
            startOnHome = true,
            browseRoot = AppStorageDocumentsProvider.treeUri(context).toString(),
        )
        repo.save(settings)
        LiveSettings.set(settings)
        fun label(id: Int) = context.getString(id)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use {
                val preferences = label(R.string.preferences)
                if (ui.onAllNodesWithContentDescription(preferences).fetchSemanticsNodes().isEmpty()) {
                    ui.onNodeWithContentDescription(label(R.string.show_sidebar)).performClick()
                }
                ui.onNodeWithContentDescription(preferences).performClick()
                ui.onNodeWithTag("pref-category-toolbar").performScrollTo().performClick()
                ui.onNodeWithText(label(R.string.toolbar_edit_colours)).performScrollTo().assertIsDisplayed()
                ui.onNodeWithTag("toolbar-swatch-0").performScrollTo().performClick()
                androidx.test.espresso.Espresso.pressBack()
                ui.onNodeWithText(label(R.string.pref_note_toolbar)).performClick()
                ui.onNodeWithTag("toolbar-tool-pen").performScrollTo().performClick()
                ui.onNodeWithContentDescription(context.getString(R.string.toolbar_show_item, label(R.string.tool_pen))).assertExists()
                ui.onNodeWithTag("toolbar-tool-pen").performClick()
            }
        } finally {
            repo.save(previous)
            LiveSettings.set(previous)
        }
    }
}
