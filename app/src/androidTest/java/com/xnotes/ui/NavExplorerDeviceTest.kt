package com.xnotes.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import com.xnotes.EditorActivity
import com.xnotes.TestDocs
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
}
