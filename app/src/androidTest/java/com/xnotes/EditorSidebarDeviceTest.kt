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
import com.xnotes.settings.EditorSidebarTabs
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorSidebarDeviceTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun preferencesCanHideAnEditorSidebarTab() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = SettingsRepository(context)
        val previous = repo.load()
        val settings = previous.copy(
            startOnHome = true,
            browseRoot = AppStorageDocumentsProvider.treeUri(context).toString(),
            prefs = previous.prefs.copy(editorSidebarTabs = EditorSidebarTabs.DEFAULT),
        )
        repo.save(settings)
        LiveSettings.set(settings)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use {
                val preferences = context.getString(R.string.preferences)
                if (ui.onAllNodesWithContentDescription(preferences).fetchSemanticsNodes().isEmpty()) {
                    ui.onNodeWithContentDescription(context.getString(R.string.show_sidebar)).performClick()
                }
                ui.onNodeWithContentDescription(preferences).performClick()
                ui.onNodeWithTag("pref-category-toolbar").performScrollTo().performClick()
                ui.onNodeWithText(context.getString(R.string.editor_sidebar_tabs)).performScrollTo().assertIsDisplayed()
                ui.onNodeWithTag("editor-sidebar-comments").performScrollTo().performClick()
                ui.waitForIdle()
                assertFalse("comments" in repo.load().prefs.editorSidebarTabs)
                ui.onNodeWithText(context.getString(R.string.pref_reset_page)).performScrollTo().performClick()
                ui.waitUntil(10_000) { "comments" in repo.load().prefs.editorSidebarTabs }
                assertTrue("comments" in repo.load().prefs.editorSidebarTabs)
            }
        } finally {
            repo.save(previous)
            LiveSettings.set(previous)
        }
    }
}
