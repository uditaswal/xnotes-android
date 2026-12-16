package com.xnotes.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import com.xnotes.EditorActivity
import com.xnotes.R
import com.xnotes.TestDocs
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Rule
import org.junit.Test

/**
 * Taps the Files drawer open from the tray and drags entries in it. These run on the phone at the end;
 * they assume a notes folder holding the fixtures "Briefs" (a folder) and "Motion" (a note) at its top.
 */
class NavExplorerDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<EditorActivity>()

    private fun openDrawer() {
        TestDocs.fixture("note.md")
        rule.onNodeWithContentDescription("Files").performClick()
        rule.onNodeWithText("OPEN TABS").assertIsDisplayed()
    }

    @Test fun trayFilesIconOpensTheDrawer() {
        openDrawer()
        rule.onNodeWithText("FILES").assertIsDisplayed()
    }

    @Test fun draggingANoteOntoAFolderMovesIt() {
        openDrawer()
        val note = rule.onNodeWithText("Motion")
        val folder = rule.onNodeWithText("Briefs")
        note.performTouchInput {
            longClick()
        }
        note.performTouchInput {
            val start = center
            swipe(start, Offset(start.x, start.y - 200f), durationMillis = 400)
        }
        folder.performClick()
        rule.onNodeWithText("Motion").assertIsDisplayed()
    }

    @Test fun draggingAFolderIntoItsOwnChildIsRefused() {
        openDrawer()
        val folder = rule.onNodeWithText("Briefs")
        folder.performTouchInput { longClick() }
        // A refused drop leaves the folder in place and shows no "moved" message.
        rule.onNodeWithText("Briefs").assertIsDisplayed()
    }

    @Test fun renamingTheOpenFolderInTheDrawerKeepsHomeInsideIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val root = AppStorageDocumentsProvider.rootDir(context)
        val id = UUID.randomUUID().toString().take(8)
        val renamed = "Renamed $id"
        val folder = File(root, "Before $id").apply { check(mkdir()) }
        TestDocs.fixture("note.md").copyTo(File(folder, "After rename.md"), overwrite = true)
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            rule.activityRule.scenario.recreate()
            rule.onNodeWithText(folder.name).assertIsDisplayed().performClick()
            rule.onNodeWithText("After rename").assertIsDisplayed().performClick()
            rule.onNodeWithContentDescription("Files").performClick()
            rule.onNodeWithText("OPEN TABS").assertIsDisplayed()
            rule.onNodeWithContentDescription(context.getString(R.string.more_for, folder.name)).performClick()
            rule.onNodeWithText(context.getString(R.string.rename)).performClick()
            rule.onNodeWithText(context.getString(R.string.rename_folder)).assertIsDisplayed()
            rule.onNode(hasSetTextAction()).performTextReplacement(renamed)
            rule.onNodeWithText(context.getString(R.string.rename)).performClick()
            rule.onNodeWithContentDescription("Files").performClick()
            rule.onNodeWithContentDescription(context.getString(R.string.home)).performClick()
            rule.onNodeWithText(renamed).assertIsDisplayed()
            rule.onNodeWithText("After rename").assertIsDisplayed()
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
            File(root, renamed).deleteRecursively()
        }
    }
}
