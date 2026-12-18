package com.xnotes

import android.provider.DocumentsContract
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.model.TextItem
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.PdfOpenError
import com.xnotes.platform.PdfPriority
import com.xnotes.platform.PdfiumDocument
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.Editor
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfPasswordDeviceTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun keepsPasswordAndAnnotationsOnFirstSaveThenRemovesPassword() {
        val repository = SettingsRepository(context)
        val previous = repository.load()
        val root = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "protected-${UUID.randomUUID()}").apply { mkdir() }
        val name = "Locked agreement"
        val pdf = TestDocs.fixture("password-1234.pdf").copyTo(File(folder, "$name.pdf"))
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(root.authority), "${DocumentsContract.getTreeDocumentId(root)}/${folder.name}",
        )
        val settings = previous.copy(
            browseRoot = tree.toString(), startOnHome = true, prefs = previous.prefs.copy(openInTabs = false),
        )
        repository.save(settings)
        LiveSettings.set(settings)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use { scenario ->
                openFromLibrary(name)
                enterPassword("wrong")
                waitForText(R.string.pdf_password_incorrect)
                enterPassword("1234")
                waitForEditor()
                val original = pdf.readBytes()

                tapTool(R.string.pdf_tools_bates)
                val fields = ui.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
                fields[0].performScrollTo().performTextReplacement("LOCK")
                fields[3].performScrollTo().performTextReplacement("1-3")
                ui.onNodeWithText(label(R.string.apply)).performClick()
                waitForText(R.string.pdf_password_save_title)
                // Keep password is selected by default.
                ui.onNodeWithText(label(R.string.save)).performClick()
                ui.waitUntil(30_000) {
                    !pdf.readBytes().contentEquals(original) &&
                        PdfiumDocument.open(pdf, "1234").use {
                            it.attachmentNames(PdfPriority.INTERACTIVE).any { name -> name.endsWith(".xnote") }
                        }
                }
                PdfiumDocument.open(pdf).use { assertEquals(PdfOpenError.PASSWORD, it.error) }

                home()
                openFromLibrary(name)
                waitForText(R.string.pdf_password_open_title)
                enterPassword("1234")
                waitForEditor()
                scenario.onActivity {
                    val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
                    val editor = field.get(it) as Editor
                    assertTrue(editor.state.document.pages.first().items.filterIsInstance<TextItem>()
                        .any { item -> item.text == "LOCK000001" })
                }

                tapTool(R.string.save_as)
                waitForText(R.string.pdf_password_switch)
                ui.onNodeWithText(label(R.string.cancel)).performClick()
                tapTool(R.string.pdf_password_protect)
                ui.onNodeWithText(label(R.string.pdf_password_remove)).performClick()
                ui.onNodeWithText(label(R.string.save)).performClick()
                ui.waitUntil(30_000) {
                    PdfiumDocument.open(pdf).use { it.pageCount == 3 }
                }
                home()
                openFromLibrary(name)
                waitForEditor()
                assertFalse(ui.onAllNodesWithText(label(R.string.pdf_password_open_title)).fetchSemanticsNodes().isNotEmpty())

                // Each password in the output dialog has its own visibility control.
                tapTool(R.string.save_as)
                waitForText(R.string.pdf_password_switch)
                ui.onNodeWithText(label(R.string.pdf_password_switch)).performClick()
                ui.onNodeWithText(label(R.string.pdf_password_print)).performClick()
                waitForText(R.string.pdf_password_owner)
                val showButtons = ui.onAllNodesWithContentDescription(label(R.string.pdf_password_show))
                assertTrue(showButtons.fetchSemanticsNodes().size == 2)
                showButtons[0].performClick()
                ui.onNodeWithContentDescription(label(R.string.pdf_password_hide)).performClick()
                assertTrue(showButtons.fetchSemanticsNodes().size == 2)
                ui.onNodeWithText(label(R.string.cancel)).performClick()
            }
        } finally {
            repository.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    private fun openFromLibrary(name: String) {
        ui.waitUntil(15_000) { ui.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(name).performClick()
    }

    private fun enterPassword(password: String) {
        waitForText(R.string.pdf_password_open_title)
        ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(password)
        ui.onNodeWithContentDescription(label(R.string.pdf_password_show)).performClick()
        ui.onNodeWithContentDescription(label(R.string.pdf_password_hide)).performClick()
        ui.onNodeWithText(label(R.string.open)).performClick()
    }

    private fun tapTool(resource: Int) {
        ui.onNodeWithContentDescription(label(R.string.pdf_tools_title)).performClick()
        ui.onNodeWithText(label(resource)).performScrollTo().performClick()
    }

    private fun waitForEditor() {
        ui.waitUntil(20_000) {
            ui.onAllNodesWithContentDescription(label(R.string.pdf_tools_title)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun home() = ui.onNodeWithContentDescription(label(R.string.toolbar_home)).performClick()

    private fun waitForText(resource: Int) =
        ui.waitUntil(20_000) { ui.onAllNodesWithText(label(resource)).fetchSemanticsNodes().isNotEmpty() }

    private fun label(resource: Int) = context.getString(resource)
}
