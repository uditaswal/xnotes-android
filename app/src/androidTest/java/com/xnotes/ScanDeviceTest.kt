package com.xnotes

import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.scan.ScanDraft
import com.xnotes.core.scan.ScanPaper
import com.xnotes.core.scan.ScanQuality
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.ScanCapture
import com.xnotes.platform.ScanCaptureImage
import com.xnotes.platform.ScanCapturePdf
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T16: a gallery photo of a page is found, straightened and written as a one-page PDF; and Home,
 * New, Scan document opens the scanner. The system camera and picker are outside the app, so the
 * photo goes in as the picker would hand it over (a content address) rather than through them.
 */
@RunWith(AndroidJUnit4::class)
class ScanDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun label(resource: Int) = context.getString(resource)

    @Test fun aGalleryPhotoBecomesAOnePagePdf() {
        val photo = TestDocs.fixture("scan-photo.png")
        val capture = ScanCapture(context)
        val working = assertNotNull_(capture.adopt(Uri.fromFile(photo)))

        val preview = ScanCaptureImage.load(working, 1200)!!
        val corners = ScanCaptureImage.detect(preview)
        // The sheet in the fixture has its top-left corner near (110, 60) of 640 by 480.
        assertEquals(110.0 / 640, corners.topLeft.x, 0.03)
        assertEquals(60.0 / 480, corners.topLeft.y, 0.03)
        assertEquals(560.0 / 640, corners.bottomRight.x, 0.03)
        assertEquals(400.0 / 480, corners.bottomRight.y, 0.03)

        val draft = ScanDraft().add(working.path, corners)
        val pdf = File(context.cacheDir, "scan-test-${UUID.randomUUID()}.pdf")
        try {
            assertEquals(1, ScanCapturePdf.build(draft, ScanPaper.A4, ScanQuality.SMALL, pdf))
            assertTrue("a small scan stays small: ${pdf.length()}", pdf.length() in 1..400_000)
            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    assertEquals(1, renderer.pageCount)
                    renderer.openPage(0).use { page ->
                        // A wide sheet is set sideways on A4.
                        assertEquals(842, page.width)
                        assertEquals(595, page.height)
                    }
                }
            }
        } finally {
            pdf.delete()
            capture.clear()
        }
    }

    @Test fun homeNewMenuOpensTheScanner() {
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "scan-${UUID.randomUUID()}").apply { mkdir() }
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use {
                compose.waitUntil(30_000) {
                    compose.onAllNodesWithContentDescription(label(R.string.create_new)).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onAllNodesWithContentDescription(label(R.string.create_new)).onFirst().performClick()
                compose.onNodeWithText(label(R.string.scan_menu)).performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("scan-screen").fetchSemanticsNodes().isNotEmpty() }
                // Empty, the scanner offers the camera and the gallery, and Save is not yet possible.
                compose.onNodeWithTag("scan-take").assertExists()
                compose.onNodeWithTag("scan-gallery").assertExists()
                compose.onNodeWithTag("scan-close").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("scan-screen").fetchSemanticsNodes().isEmpty() }
            }
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    private fun assertNotNull_(file: File?): File {
        assertNotNull("the photo could not be adopted", file)
        return file!!
    }
}
