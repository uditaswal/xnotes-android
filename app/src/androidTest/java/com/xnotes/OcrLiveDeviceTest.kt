package com.xnotes

import android.net.Uri
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xnotes.platform.PdfOcr
import com.xnotes.ui.Editor
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The tap path Open scanned PDF, PDF tools, Recognise text, Recognise, then a search that finds a
 * word only the scan holds. Needs the two OCR models packed in assets/ocr.
 */
@RunWith(AndroidJUnit4::class)
class OcrLiveDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun recognisedWordsAreFoundBySearch() {
        assumeTrue(PdfOcr(ui.activity).available())
        val editor = openScanned()
        tapRecogniseText()
        ui.onNodeWithText(label(R.string.ocr_run)).performClick()
        ui.waitUntil(timeoutMillis = 180_000) {
            ui.onAllNodesWithText(label(R.string.ocr_nothing)).fetchSemanticsNodes().isNotEmpty() ||
                ui.onAllNodesWithText(ui.activity.getString(R.string.ocr_done, 0).substringBefore('0'), substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        ui.runOnIdle {
            editor.openSearchSession()
            editor.searchFor("hello")
        }
        ui.waitUntil(timeoutMillis = 30_000) { ui.runOnIdle { editor.searchResults?.done == true } }
        ui.runOnIdle { assertTrue("no hit for the recognised word", (editor.searchResults?.count ?: 0) > 0) }
    }

    /** Without the models the tile would only say no, so PDF tools leaves it out. */
    @Test fun missingModelsHideRecogniseText() {
        assumeFalse(PdfOcr(ui.activity).available())
        openScanned()
        ui.onNodeWithContentDescription(label(R.string.pdf_tools_title)).performClick()
        ui.onNodeWithTag("pdf-tools-tiles").assertExists()
        ui.onNodeWithText(label(R.string.pdf_tools_ocr)).assertDoesNotExist()
    }

    private fun tapRecogniseText() {
        ui.onNodeWithContentDescription(label(R.string.pdf_tools_title)).performClick()
        ui.onNodeWithTag("pdf-tools-tiles").assertExists()
        ui.onNodeWithText(label(R.string.pdf_tools_ocr)).performScrollTo().performClick()
    }

    private fun openScanned(): Editor {
        val fixture = TestDocs.fixture("scanned.pdf")
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        val activity = ui.activity
        ui.waitUntil(timeoutMillis = 15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also { e ->
                activity.lifecycleScope.launch { e.openAsync(Uri.fromFile(fixture).toString(), fixture.name) }
            }
        }
        ui.waitUntil(timeoutMillis = 20_000) {
            ui.onAllNodesWithContentDescription(label(R.string.pdf_tools_title)).fetchSemanticsNodes().isNotEmpty()
        }
        return editor
    }

    private fun label(resource: Int): String = ui.activity.getString(resource)
}
