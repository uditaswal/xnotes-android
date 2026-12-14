package com.xnotes.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xnotes.EditorActivity
import com.xnotes.TestDocs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tags, by their tap path: Files drawer, Tags section, a tag, the notes that carry it. Runs on the phone at the
 * end and assumes a notes folder holding the fixtures "Tags A" and "Tags B", which both use #client-a.
 */
@RunWith(AndroidJUnit4::class)
class TagsDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<EditorActivity>()

    @Test fun aTagUsedInTwoNotesCountsTwoAndListsBoth() {
        TestDocs.fixture("tags-a.md")
        TestDocs.fixture("tags-b.md")
        rule.onNodeWithContentDescription("Files").performClick()
        rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("nav-tag-client-a")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("nav-tag-client-a").assertIsDisplayed()
        // The row shows the count after the name.
        rule.onNodeWithTag("nav-tag-client-a").assert(hasText("2", substring = true))
        rule.onNodeWithTag("nav-tag-client-a").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("tag-notes")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("tag-notes").assertIsDisplayed()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Tags A").fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Tags B").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aNestedTagIsUnderItsParent() {
        TestDocs.fixture("tags-b.md")
        rule.onNodeWithContentDescription("Files").performClick()
        rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("nav-tag-court")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Show nested tags").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("nav-tag-court/high")).fetchSemanticsNodes().isNotEmpty() }
    }
}
