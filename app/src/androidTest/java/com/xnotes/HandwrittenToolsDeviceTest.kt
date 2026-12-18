package com.xnotes

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.xnotes.core.model.TextItem
import com.xnotes.ui.Editor
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class HandwrittenToolsDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun stampIsEditableAndExportsWithoutReplacingTheNote() {
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        val editor = ui.runOnIdle { field.get(ui.activity) as Editor }
        ui.runOnIdle { editor.newNote() }
        val title = ui.activity.getString(R.string.handwritten_tools_title)
        ui.waitUntil(20_000) { ui.onAllNodesWithContentDescription(title).fetchSemanticsNodes().isNotEmpty() }
        val original = ui.runOnIdle { editor.state.document }
        ui.onNodeWithContentDescription(title).performClick()
        ui.onNodeWithTag("pdf-tools-tiles").assertExists()
        ui.onNodeWithText(ui.activity.getString(R.string.pdf_tools_stamp)).performScrollTo().performClick()
        ui.onAllNodes(hasSetTextAction())[0].performTextReplacement("REVIEW")
        ui.onNodeWithText(ui.activity.getString(R.string.apply)).performClick()
        ui.waitUntil(20_000) {
            ui.runOnIdle { original.pages.any { page -> page.items.filterIsInstance<TextItem>().any { it.text == "REVIEW" } } }
        }
        ui.runOnIdle { editor.undo() }
        ui.waitUntil(20_000) {
            ui.runOnIdle { original.pages.none { page -> page.items.filterIsInstance<TextItem>().any { it.text == "REVIEW" } } }
        }
        ui.runOnIdle { editor.redo() }
        ui.waitUntil(20_000) {
            ui.runOnIdle { original.pages.any { page -> page.items.filterIsInstance<TextItem>().any { it.text == "REVIEW" } } }
        }
        val bytes = ByteArrayOutputStream()
        editor.exportPdf(bytes)
        assertTrue(bytes.size() > 0)
        ui.runOnIdle { assertSame(original, editor.state.document) }
    }
}
