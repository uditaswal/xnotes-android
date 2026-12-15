package com.xnotes

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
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
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.platform.PdfPriority
import com.xnotes.platform.PdfiumDocument
import com.xnotes.ui.Editor
import com.xnotes.ui.smallerPdfForShare
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * PDF tools ▸ Compress on a 300 ppi scan: the Email preset, Save copy, then the copy opened. Its
 * page count and its text layer match the original's, and it is at least 40 % smaller.
 */
@RunWith(AndroidJUnit4::class)
class PdfCompressDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<EditorActivity>()

    @Test fun compressesAScanSavesTheCopyAndTheCopyReadsTheSame() {
        val original = TestDocs.fixture("scan-300.pdf")
        val copy = File(ui.activity.cacheDir, "compress-test/scan copy.pdf").apply { parentFile?.mkdirs(); delete(); createNewFile() }
        val (pages, text) = read(original)
        val editor = open(original)

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = Instrumentation.ActivityMonitor(
            IntentFilter(Intent.ACTION_CREATE_DOCUMENT),
            Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(copy))),
            true,
        )
        instrumentation.addMonitor(monitor)
        try {
            ui.onNodeWithContentDescription(label(R.string.pdf_tools_title)).performClick()
            ui.onNodeWithTag("pdf-tools-tiles").assertExists()
            ui.onNodeWithText(label(R.string.pdf_compress_tile)).performScrollTo().performClick()
            ui.onNodeWithTag("pdf-compress-presets").assertExists()
            ui.onNodeWithText(label(R.string.pdf_compress_email)).performClick()
            // The estimate comes in before the copy is made.
            ui.waitUntil(20_000) {
                ui.onAllNodesWithText(label(R.string.pdf_compress_size_measuring)).fetchSemanticsNodes().isEmpty()
            }
            ui.onNodeWithText(label(R.string.pdf_compress_go)).performClick()
            ui.waitUntil(60_000) {
                ui.onAllNodesWithText(label(R.string.pdf_compress_save_copy)).fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText(label(R.string.pdf_compress_save_copy)).performClick()
            ui.waitUntil(20_000) { copy.length() > 0 && monitor.hits == 1 }
        } finally {
            instrumentation.removeMonitor(monitor)
        }

        assertTrue("${copy.length()} vs ${original.length()}", copy.length() * 10 <= original.length() * 6)
        val (copyPages, copyText) = read(copy)
        assertEquals(pages, copyPages)
        assertEquals(text, copyText)
        assertTrue(copyText.joinToString(" "), copyText.joinToString(" ").contains("Scanned agreement"))
        // The open PDF is only read.
        ui.runOnIdle { assertEquals(pages, editor.pageCount) }

        // And the copy opens in xnotes.
        val reopened = open(copy)
        ui.runOnIdle { assertEquals(pages, reopened.pageCount) }
        copy.parentFile?.deleteRecursively()
    }

    @Test fun repeatingShareSmallerKeepsTheFirstCopyReadable() = runBlocking {
        val original = TestDocs.fixture("scan-300.pdf")
        val snapshot = read(original)
        suspend fun makeCopy() = checkNotNull(
            smallerPdfForShare(ui.activity, "scan", { out -> original.inputStream().use { it.copyTo(out) } }, {}, { false }).file
        )
        val first = makeCopy()
        try {
            val second = makeCopy()
            try {
                assertEquals(first.name, second.name)
                assertTrue(first.path != second.path)
                assertEquals(snapshot, read(first))
                assertEquals(snapshot, read(second))
            } finally {
                second.parentFile?.deleteRecursively()
            }
        } finally {
            first.parentFile?.deleteRecursively()
        }
    }

    private fun read(file: File): Pair<Int, List<String>> = PdfiumDocument.open(file).use { pdf ->
        val count = pdf.pageCount
        count to (0 until count).map { pdf.searchText(it, PdfPriority.INTERACTIVE)?.text.orEmpty().trim() }
    }

    private fun open(file: File): Editor {
        val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
        val activity = ui.activity
        ui.waitUntil(timeoutMillis = 15_000) { ui.runOnIdle { field.get(activity) != null } }
        val editor = ui.runOnIdle {
            (field.get(activity) as Editor).also { editor ->
                activity.lifecycleScope.launch { editor.openAsync(Uri.fromFile(file).toString(), file.name) }
            }
        }
        ui.waitUntil(timeoutMillis = 20_000) {
            ui.runOnIdle { editor.state.document.displayName == file.name } &&
                ui.onAllNodesWithContentDescription(label(R.string.pdf_tools_title)).fetchSemanticsNodes().isNotEmpty()
        }
        return editor
    }

    private fun label(resource: Int): String = ui.activity.getString(resource)
}
