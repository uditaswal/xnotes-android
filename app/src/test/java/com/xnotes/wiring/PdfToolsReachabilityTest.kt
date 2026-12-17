package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfToolsReachabilityTest {
    @Test fun pdfToolsIsPinnedToTheProductionToolbar() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "Toolbar("))
        assertTrue(Reachability.mentions("Toolbar.kt", "if (editor.hasPdf || editor.canUseHandwrittenTools) PdfToolsButton(editor)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "if (editor.hasPdf || editor.canUseHandwrittenTools) com.xnotes.ui.PdfToolsOverlay("))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "editor.pdfToolsDocument = editor.state.document"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "if (hub)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfToolsSheet("))
    }

    @Test fun allTilesRouteToTheirProductionEntryPoints() {
        val groups = listOf(
            "PdfTool.EDIT, PdfTool.REDACT, PdfTool.OCR",
            "PdfTool.BLANK, PdfTool.TEMPLATE, PdfTool.IMPORT, PdfTool.SCAN, PdfTool.SPLIT",
            "PdfTool.ROTATE, PdfTool.REORDER, PdfTool.DELETE",
            "PdfTool.SIGNATURE, PdfTool.IMAGE, PdfTool.STAMP, PdfTool.BATES, PdfTool.EXHIBIT",
            "R.string.pdf_tools_protect_group to listOf(PdfTool.PASSWORD, PdfTool.COMPRESS, PdfTool.SAVE_AS, PdfTool.EXPORT)",
        )
        for (group in groups) assertTrue(group, Reachability.mentions("PdfToolsHub.kt", group))

        val routes = listOf(
            "PdfTool.EDIT, PdfTool.REDACT -> PdfToolsEditEntry(",
            "PdfTool.OCR -> PdfToolsOcrDialog(",
            "PdfTool.BLANK -> PdfPagesInsertDialog(editor, page, before = false, kind = PdfInsertKind.BLANK",
            "PdfTool.TEMPLATE -> PdfPagesInsertDialog(editor, page, before = false, kind = PdfInsertKind.TEMPLATE",
            "PdfTool.IMPORT -> onInsertPdf(index)",
            "PdfTool.SPLIT -> PdfPagesSplitDialog(",
            "PdfTool.ROTATE -> PdfToolsRotateDialog(",
            "PdfTool.REORDER -> {",
            "editor.sidePanelTab = SidePanelTab.PAGES",
            "editor.sidebarVisible = true",
            "PdfTool.DELETE -> PdfToolsDeleteDialog(",
            "PdfTool.SIGNATURE -> SignatureLibraryDialog(",
            "PdfTool.IMAGE -> {",
            "picker.launch(PickVisualMediaRequest(",
            "editor.placePdfImage(page, bytes)",
            "PdfTool.STAMP -> PdfPagesStampDialog(",
            "PdfTool.BATES -> PdfPagesStampDialog(editor, page, startInBates = true",
            "PdfTool.EXHIBIT -> PdfPagesExhibitDialog(",
            "else PdfToolsPasswordDialog(",
        )
        for (route in routes) assertTrue(route, Reachability.mentions("PdfToolsHub.kt", route))

        Reachability.assertAllUsed("PdfToolsPages.kt", "PdfToolsEditEntry", "PdfToolsRotateDialog", "PdfToolsDeleteDialog")
        Reachability.assertAllUsed("PdfToolsDocument.kt", "PdfToolsPasswordDialog")
        Reachability.assertAllUsed("PdfOcrLive.kt", "PdfToolsOcrDialog")
        assertTrue(Reachability.mentions("PdfToolsPages.kt", "editor.openPdfToolsEditor(index, redact)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.PdfEditScreen(editor)"))
        assertTrue(Reachability.mentions("PdfOcrLive.kt", "ocr.run(file, PdfPageOps.contentHash(file)"))
        assertTrue(Reachability.mentions("PdfToolsDocument.kt", "PdfPasswordTool("))
    }

    @Test fun confirmingRedactionRunsOneEngineEditBeforeSavingTheCapturedFile() {
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "pdfEditStartsInRedact = redact"))
        assertTrue(Reachability.mentions("PdfEditScreen.kt", "kit.redact(pdfPage, marks)"))
        assertTrue(Reachability.mentions("PdfEditScreen.kt", "editor.adoptRedactedPdf(doc, file, revision, redacted)"))
        assertTrue(Reachability.mentions("Editor.kt", "verifyContents = redaction != null"))
        assertTrue(Reachability.mentions("PdfExports.kt", "verifyContents && !matchesProvider(uri, staged)"))
    }

    @Test fun pageThumbnailMenusStillUseTheSharedDialogs() {
        for (dialog in listOf("PdfPagesInsertDialog", "PdfPagesStampDialog", "PdfPagesSplitDialog", "PdfPagesExhibitDialog")) {
            assertTrue(dialog, Reachability.mentions("SidePanel.kt", "$dialog("))
            assertTrue(dialog, Reachability.mentions("PdfToolsHub.kt", "$dialog("))
        }
    }
}
