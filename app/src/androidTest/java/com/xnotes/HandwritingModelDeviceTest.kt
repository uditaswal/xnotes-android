package com.xnotes

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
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
class HandwritingModelDeviceTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun preferencesExposeHandwritingOnlyInTheNetworkEnabledBuild() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = SettingsRepository(context)
        val previous = repo.load()
        val testSettings = previous.copy(
            startOnHome = true,
            browseRoot = AppStorageDocumentsProvider.treeUri(context).toString(),
        )
        repo.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use {
                val preferences = context.getString(R.string.preferences)
                if (ui.onAllNodesWithContentDescription(preferences).fetchSemanticsNodes().isEmpty()) {
                    ui.onNodeWithContentDescription(context.getString(R.string.show_sidebar)).performClick()
                }
                ui.onNodeWithContentDescription(preferences).performClick()
                ui.onNodeWithTag("pref-category-pen").performScrollTo().performClick()

                val title = ui.onNodeWithText(context.getString(R.string.hw_model_title))
                val hasNetwork = context.packageManager.checkPermission(
                    Manifest.permission.INTERNET, context.packageName,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasNetwork) title.performScrollTo().assertIsDisplayed() else title.assertDoesNotExist()
            }
        } finally {
            repo.save(previous)
            LiveSettings.set(previous)
        }
    }
}
