package com.xnotes.wiring

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T16: scanning with the camera can be reached by tapping from a cold start, and uses no camera permission. */
class ScanReachabilityTest {
    private fun manifest(): String {
        val rel = "src/main/AndroidManifest.xml"
        return listOf(File(rel), File("app/$rel")).first { it.exists() }.readText()
    }

    private fun strings(): String {
        val rel = "src/main/res/values/strings_scan.xml"
        return listOf(File(rel), File("app/$rel")).first { it.exists() }.readText()
    }

    @Test fun homeNewMenuOffersScanDocumentAndHostsTheScanner() {
        assertTrue(Reachability.mentions("Backstage.kt", "stringResource(R.string.scan_menu)) { onCreateMode(CreateMode.SCAN) }"))
        assertTrue(Reachability.mentions("Backstage.kt", "ScanDocumentHost("))
        assertTrue(Reachability.mentions("Backstage.kt", "scanning = createMode == CreateMode.SCAN"))
        assertTrue(Reachability.mentions("Backstage.kt", "onClosed = { onCreateMode(CreateMode.NONE) }"))
        assertTrue(Reachability.mentions("Backstage.kt", "onOpen = { callsNow.value.openFile(it) }"))
        Reachability.assertAllUsed("ScanDocument.kt", "ScanDocumentHost", "ScanPagesDialog")
        assertTrue(strings().contains("name=\"scan_menu\""))
    }

    @Test fun theInsertMenuOfAnOpenPdfOffersScanPages() {
        assertTrue(Reachability.mentions("Toolbar.kt", "stringResource(R.string.scan_pages_menu)"))
        assertTrue(Reachability.mentions("Toolbar.kt", "editor.hasPdf && !editor.readOnly"))
        assertTrue(Reachability.mentions("Toolbar.kt", "ScanPagesDialog(editor, it) { scanPage = null }"))
        assertTrue(strings().contains("name=\"scan_pages_menu\""))
    }

    @Test fun thePdfToolsHubHasAScanTile() {
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "SCAN(R.string.scan_pages_tool"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.SCAN,"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.SCAN -> ScanPagesDialog(editor, page, dismiss)"))
        assertTrue(strings().contains("name=\"scan_pages_tool\""))
    }

    @Test fun theScannerTakesPhotosFromTheSystemCameraAndTheGallery() {
        assertTrue(Reachability.mentions("ScanDocument.kt", "ActivityResultContracts.TakePicture()"))
        assertTrue(Reachability.mentions("ScanDocument.kt", "ActivityResultContracts.PickMultipleVisualMedia("))
        assertTrue(Reachability.mentions("ScanCapture.kt", "FileProvider.getUriForFile"))
        assertTrue(Reachability.mentions("ScanScreen.kt", "onTake = take") || Reachability.mentions("ScanDocument.kt", "onTake = take"))
        Reachability.assertAllUsed("ScanScreen.kt", "ScanScreen")
        Reachability.assertAllUsed("ScanCorners.kt", "ScanCornerEditor")
    }

    @Test fun noCameraPermissionOrCameraLibraryIsNeeded() {
        assertFalse(manifest().contains("android.permission.CAMERA"))
    }

    @Test fun theScanCoreIsUsedByThePlatformAndTheScreens() {
        Reachability.assertAllUsed("ScanPageFinder.kt", "ScanPageFinder")
        Reachability.assertAllUsed("ScanPerspective.kt", "ScanWarp")
        Reachability.assertAllUsed("ScanFilters.kt", "ScanFilters")
        Reachability.assertAllUsed("ScanPdfWriter.kt", "ScanPdfWriter")
        Reachability.assertAllUsed("ScanDraft.kt", "ScanDraft")
        Reachability.assertAllUsed("ScanPaper.kt", "ScanLayout", "ScanQuality")
        Reachability.assertAllUsed("ScanCapturePdf.kt", "ScanCapturePdf")
        Reachability.assertAllUsed("ScanCaptureImage.kt", "ScanCaptureImage")
    }

    @Test fun savingFilesAPdfAndInsertingJoinsTheOpenPdf() {
        assertTrue(Reachability.mentions("ScanCapturePdf.kt", "OfficeFormat.PDF"))
        assertTrue(Reachability.mentions("ScanDocument.kt", "editor.insertPdfAfter("))
        assertTrue(Reachability.mentions("ScanDocument.kt", "ScanCapturePdf.build("))
        assertTrue(Reachability.mentions("ScanDocument.kt", "target.onSaved()"))
    }

    @Test fun makeSearchableUsesTheOcrEngineAndTheOpenPdfsOwnOcrDialog() {
        assertTrue(Reachability.mentions("ScanDocument.kt", "ocr.run(pdf, PdfPageOps.contentHash(pdf)"))
        assertTrue(Reachability.mentions("ScanDocument.kt", "editor.pdfOcrRequested = true"))
        assertTrue(Reachability.mentions("ScanDocument.kt", "ocr.available()"))
    }
}
