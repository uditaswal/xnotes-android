package com.xnotes

import android.net.Uri
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xnotes.ui.Editor
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoteReplaceDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun replaceAllFromTypedNoteSearchAndUndoTogether() {
        val fixture = TestDocs.fixture("find-replace.md")
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        val activity = ui.activity
        ui.waitUntil(15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also {
                activity.lifecycleScope.launch { it.openAsync(Uri.fromFile(fixture).toString(), fixture.name) }
            }
        }
        val find = activity.getString(R.string.find_in_note)
        ui.waitUntil(10_000) { ui.runOnIdle { editor.openIsMarkdown } }
        ui.onNodeWithContentDescription(find).performClick()
        ui.onNodeWithTag("find-query").performTextReplacement("cafe")
        ui.onNodeWithContentDescription(activity.getString(R.string.find_replace_show)).performClick()
        ui.onNode(hasAnyAncestor(hasTestTag("replace-with")) and hasSetTextAction()).performTextReplacement("tea")
        ui.waitUntil(10_000) { ui.runOnIdle { editor.searchResults?.count == 2 } }
        ui.onNodeWithText(activity.getString(R.string.find_replace_all)).performClick()
        val expected = activity.getString(R.string.find_replace_result, 2, 0)
        ui.waitUntil(10_000) { ui.onAllNodesWithText(expected).fetchSemanticsNodes().isNotEmpty() }
        ui.runOnIdle {
            assertEquals("tea with milk. Another tea.", editor.state.document.flow.plainText().trim())
            editor.undo()
            assertEquals("Café with milk. Another café.", editor.state.document.flow.plainText().trim())
        }
    }
}
