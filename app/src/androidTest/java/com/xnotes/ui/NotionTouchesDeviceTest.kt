package com.xnotes.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.xnotes.EditorActivity
import com.xnotes.TestDocs
import org.junit.Rule
import org.junit.Test

/**
 * The quick switcher and favourites, by their tap paths. They run on the phone at the end and assume a
 * notes folder whose top holds the fixture note "Motion".
 */
class NotionTouchesDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<EditorActivity>()

    @Test fun theDrawerButtonOpensTheSwitcherAndTypingFindsANoteByName() {
        TestDocs.fixture("note.md")
        rule.onNodeWithContentDescription("Files").performClick()
        rule.onNodeWithTag("nav-quick-switcher").performClick()
        rule.onNodeWithTag("quick-switcher-field").assertIsDisplayed()
        rule.onNodeWithTag("quick-switcher-field").performTextInput("mot")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Motion").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("quick-switcher-results").assertIsDisplayed()
    }

    @Test fun theNewTypedNoteActionOpensAnEmptyTypedNote() {
        TestDocs.fixture("note.md")
        rule.onNodeWithContentDescription("Files").performClick()
        rule.onNodeWithTag("nav-quick-switcher").performClick()
        rule.onNodeWithText("New typed note").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("typed-note")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aNotePinnedFromItsRowMenuShowsUnderFavourites() {
        TestDocs.fixture("note.md")
        rule.onNodeWithContentDescription("Files").performClick()
        rule.onNodeWithContentDescription("More for Motion.md").performClick()
        rule.onNodeWithText("Add to favourites").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("nav-favourites")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("FAVOURITES").assertIsDisplayed()
    }
}
