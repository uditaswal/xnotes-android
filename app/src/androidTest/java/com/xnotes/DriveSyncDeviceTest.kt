package com.xnotes

import android.Manifest
import android.content.pm.PackageManager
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
class DriveSyncDeviceTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun preferencesReachSyncWithoutStartingSignIn() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = SettingsRepository(context)
        val previous = repo.load()
        val settings = previous.copy(startOnHome = true, browseRoot = AppStorageDocumentsProvider.treeUri(context).toString())
        repo.save(settings)
        LiveSettings.set(settings)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use {
                val preferences = context.getString(R.string.preferences)
                if (ui.onAllNodesWithContentDescription(preferences).fetchSemanticsNodes().isEmpty()) {
                    ui.onNodeWithContentDescription(context.getString(R.string.show_sidebar)).performClick()
                }
                ui.onNodeWithContentDescription(preferences).performClick()
                ui.onNodeWithTag("pref-category-sync").performScrollTo().performClick()
                ui.onNodeWithText(context.getString(R.string.sync_drive)).assertIsDisplayed()
                if (context.packageManager.checkPermission(Manifest.permission.INTERNET, context.packageName) != PackageManager.PERMISSION_GRANTED) {
                    ui.onNodeWithText(context.getString(R.string.sync_no_client)).assertIsDisplayed()
                }
                ui.onNodeWithText(context.getString(R.string.pref_sync_page)).performScrollTo().performClick()
                ui.onNodeWithTag("sync-page").assertIsDisplayed()
            }
        } finally {
            repo.save(previous)
            LiveSettings.set(previous)
        }
    }
}
