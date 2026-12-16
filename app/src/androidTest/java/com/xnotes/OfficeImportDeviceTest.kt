package com.xnotes

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.ImportFileQueue
import java.io.File
import java.util.UUID
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T12: Word and Excel files are imported from Home's queue (the path "Open with" uses; the system
 * picker is outside the app), opened as a typed note and as a spreadsheet, and the Word note is
 * annotated as a PDF that takes a signature.
 */
@RunWith(AndroidJUnit4::class)
class OfficeImportDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun label(resource: Int) = context.getString(resource)

    private fun inFolder(body: (ActivityScenario<EditorActivity>, File) -> Unit) {
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "office-${UUID.randomUUID()}").apply { mkdir() }
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use { body(it, folder) }
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    private fun offer(scenario: ActivityScenario<EditorActivity>, fixture: String) {
        val file = TestDocs.fixture(fixture)
        scenario.onActivity { ImportFileQueue.offer(Uri.fromFile(file)) }
    }

    private fun waitForTag(tag: String, timeout: Long = 30_000) =
        compose.waitUntil(timeout) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    @Test fun importedWorkbookOpensAsASheetWhoseFormulaBarShowsTheRawFormula() {
        inFolder { scenario, folder ->
            offer(scenario, "sample.xlsx")
            waitForTag("sheet-screen")
            // The first cell is selected: the bar holds its raw content.
            compose.waitUntil(10_000) { compose.onAllNodes(hasSetTextAction() and hasText("6")).fetchSemanticsNodes().isNotEmpty() }

            // Tap C1: column letters are 54dp of gutter and 32dp of header away, and default columns are 112dp wide.
            val density = context.resources.displayMetrics.density
            compose.onNode(hasContentDescription("Cell A1", substring = true)).performTouchInput {
                click(Offset((54f + 112f * 2 + 56f) * density, (32f + 17f) * density))
            }
            compose.waitUntil(10_000) { compose.onAllNodes(hasSetTextAction() and hasText("=A1*B1+1")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("sheet-cell-name").assertTextContains("C1")

            // Freeze the first row from the menu and close: the file keeps it.
            compose.onNodeWithContentDescription(label(R.string.sheet_more)).performClick()
            compose.onNodeWithTag("sheet-freeze").performClick()
            compose.onNodeWithText(label(R.string.sheet_close)).performClick()
            compose.waitUntil(10_000) { File(folder, "sample.xsheet").exists() }
            compose.waitUntil(10_000) { File(folder, "sample.xsheet").readText().contains("\"frozen\":1") }
        }
    }

    @Test fun backKeepsTheUnsubmittedFormulaBarEdit() {
        inFolder { scenario, folder ->
            offer(scenario, "sample.xlsx")
            val first = hasSetTextAction() and hasText("6")
            compose.waitUntil(30_000) { compose.onAllNodes(first).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(first).performTextReplacement("pending edit")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            androidx.test.espresso.Espresso.pressBack()
            compose.waitUntil(15_000) {
                compose.onAllNodesWithTag("sheet-screen").fetchSemanticsNodes().isEmpty() &&
                    File(folder, "sample.xsheet").readText().contains("pending edit")
            }
        }
    }

    @Test fun sheetMenuInsertsARowAndExportsExcelAndPdfEntries() {
        inFolder { scenario, folder ->
            offer(scenario, "sample.xlsx")
            waitForTag("sheet-screen")
            compose.onNodeWithContentDescription(label(R.string.sheet_more)).performClick()
            for (tag in listOf("sheet-row-above", "sheet-column-delete", "sheet-sort-ascending", "sheet-export-excel", "sheet-export-pdf", "sheet-annotate-pdf")) {
                compose.onNodeWithTag(tag).assertExists()
            }
            compose.onNodeWithTag("sheet-row-above").performClick()
            compose.onNodeWithText(label(R.string.sheet_close)).performClick()
            compose.waitUntil(10_000) {
                // The number 6 moved from A1 to A2 and the formula followed its own row.
                File(folder, "sample.xsheet").takeIf { it.exists() }?.readText()?.let { it.contains("\"A2\"") && it.contains("A2*B2+1") } == true
            }
        }
    }

    @Test fun sheetFindCommitsDraftAndReplacesWithUndoAndRedo() {
        inFolder { scenario, folder ->
            offer(scenario, "sample.xlsx")
            val first = hasSetTextAction() and hasText("6")
            compose.waitUntil(30_000) { compose.onAllNodes(first).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(first).performTextReplacement("alpha alpha")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            compose.onNodeWithContentDescription(label(R.string.sheet_more)).performClick()
            compose.onNodeWithTag("sheet-find").performScrollTo().performClick()
            waitForTag("sheet-find-query")
            compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("sheet-find-query")), useUnmergedTree = true)
                .performTextReplacement("alpha")
            compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("sheet-find-replacement")), useUnmergedTree = true)
                .performTextReplacement("beta")
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasText("2 matches", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(label(R.string.sheet_find_next)).performClick()
            compose.onNodeWithText(label(R.string.sheet_find_previous)).performClick()
            compose.onNodeWithText(label(R.string.sheet_find_all)).performClick()
            waitForTag("sheet-find-summary")
            compose.waitUntil(15_000) {
                compose.onAllNodes(hasText(label(R.string.close)) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(label(R.string.close)).performClick()
            compose.onNodeWithContentDescription(label(R.string.sheet_undo)).performClick()
            compose.waitUntil(15_000) {
                compose.onAllNodes(hasContentDescription(label(R.string.sheet_redo)) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription(label(R.string.sheet_redo)).performClick()
            compose.onNodeWithText(label(R.string.sheet_close)).performClick()
            compose.waitUntil(15_000) {
                File(folder, "sample.xsheet").takeIf { it.exists() }?.readText()?.contains("beta beta") == true
            }
        }
    }

    @Test fun importedWordFileIsATypedNoteAnnotatedAsPdfAndTakesASignature() {
        inFolder { scenario, folder ->
            offer(scenario, "sample.docx")
            waitForTag("imported-banner")
            compose.onNodeWithText(label(R.string.imported_from_word)).assertExists()
            val note = File(folder, "sample.md")
            assertTrue(note.exists())
            val text = note.readText()
            assertTrue(text, text.contains("# Engagement letter"))
            assertTrue(text, text.contains("| Item | Fee |"))
            assertTrue(text, text.contains("imported-from: word"))
            for (tag in listOf("imported-export-word", "imported-export-pdf", "imported-annotate-pdf")) {
                compose.onNodeWithTag(tag).assertExists()
            }

            compose.onNodeWithTag("imported-annotate-pdf").performClick()
            compose.waitUntil(60_000) {
                compose.onAllNodesWithContentDescription(label(R.string.pdf_tools_title)).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(File(folder, "sample.pdf").exists())

            // Every PDF tool applies to the rendered Word file: open the signature library.
            compose.onNodeWithContentDescription(label(R.string.pdf_tools_title)).performClick()
            compose.onNodeWithTag("pdf-tools-tiles").assertExists()
            compose.onNodeWithText(label(R.string.pdf_tools_signature)).performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText(label(R.string.pdf_signature_library)).fetchSemanticsNodes().isNotEmpty() }
        }
    }
}
