package com.xnotes

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.CellValue
import com.xnotes.core.sheet.SheetBook
import com.xnotes.core.sheet.SheetJson
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.ui.Editor
import java.io.File
import java.util.UUID
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SheetReplaceDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun replaceAllAcrossSheetsPreservesFormulasAndUndoesAsOneEdit() {
        val activity = ui.activity
        val tree = AppStorageDocumentsProvider.treeUri(activity)
        val directory = File(AppStorageDocumentsProvider.rootDir(activity), "sheet-find-${UUID.randomUUID()}")
        check(directory.mkdir())
        val fixture = TestDocs.fixture("find-replace.xsheet")
        val saved = fixture.copyTo(File(directory, fixture.name))
        val id = "${DocumentsContract.getTreeDocumentId(tree)}/${directory.name}/${saved.name}"
        val uri: Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val a1 = CellAddress(0, 0)
        val b1 = CellAddress(0, 1)
        fun read(): SheetBook = SheetJson.read(saved.readText())
        fun hasText(sheet: Int, value: String): Boolean =
            runCatching { read().sheets[sheet][a1]?.value == CellValue.Text(value) }.getOrDefault(false)

        try {
            val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
            ui.waitUntil(15_000) { ui.runOnIdle { field.get(activity) != null } }
            ui.runOnIdle {
                val editor = field.get(activity) as Editor
                activity.lifecycleScope.launch { editor.openAsync(uri.toString(), saved.name) }
            }
            val menu = activity.getString(R.string.sheet_more)
            ui.waitUntil(15_000) { ui.onAllNodes(hasTestTag("sheet-formula-bar")).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithContentDescription(menu).performClick()
            ui.onNodeWithTag("sheet-find").performScrollTo().performClick()
            ui.onNode(hasAnyAncestor(hasTestTag("sheet-find-query")) and hasSetTextAction()).performTextReplacement("cafe")
            ui.onNode(hasAnyAncestor(hasTestTag("sheet-find-replacement")) and hasSetTextAction()).performTextReplacement("tea")

            fun waitForPosition(count: Int) {
                val position = activity.getString(R.string.sheet_find_position, 1, count, "First!A1")
                ui.waitUntil(10_000) { ui.onAllNodesWithText(position).fetchSemanticsNodes().isNotEmpty() }
            }
            waitForPosition(3)
            ui.onNodeWithText(activity.getString(R.string.sheet_find_workbook)).performScrollTo().performClick()
            waitForPosition(4)
            ui.onNodeWithText(activity.getString(R.string.sheet_find_all)).performClick()
            val summary = activity.getString(R.string.sheet_find_summary, 3, 1)
            ui.waitUntil(15_000) { ui.onAllNodesWithText(summary).fetchSemanticsNodes().isNotEmpty() }
            ui.waitUntil(15_000) { hasText(0, "tea and tea") && hasText(1, "Another tea") }
            val updated = read()
            assertEquals(CellValue.Formula("A1&\" cafe\""), updated.sheets[0][b1]?.value)
            assertTrue(updated.sheets[0][a1]?.format?.bold == true)

            ui.onNodeWithText(activity.getString(R.string.close)).performClick()
            ui.onNodeWithContentDescription(activity.getString(R.string.sheet_undo)).performClick()
            ui.waitUntil(15_000) { hasText(0, "Café and cafe") && hasText(1, "Another café") }
            ui.onNodeWithText(activity.getString(R.string.sheet_close)).performClick()
        } finally {
            directory.deleteRecursively()
        }
    }
}
