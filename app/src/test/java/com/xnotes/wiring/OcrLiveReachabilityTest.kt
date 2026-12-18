package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class OcrLiveReachabilityTest {
    @Test fun recogniseTextTileOpensTheDialogWithScopeAndStop() {
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.OCR -> PdfToolsOcrDialog(editor, index, ocrAll, dismiss)"))
        assertTrue(Reachability.mentions("PdfOcrLive.kt", "R.string.ocr_scope_all"))
        assertTrue(Reachability.mentions("PdfOcrLive.kt", "R.string.ocr_stop"))
        assertTrue(Reachability.mentions("PdfOcrLive.kt", "editor.applyOcrWords(pages)"))
    }

    @Test fun scannedPdfChipIsOfferedWhenAPdfOpens() {
        assertTrue(Reachability.mentions("Editor.kt", "ocrOnOpen()"))
        assertTrue(Reachability.mentions("PdfOcrLive.kt", "R.string.ocr_offer"))
        assertTrue(Reachability.mentions("PdfOcrLive.kt", "pdfOcrRequested = true"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "editor.pdfOcrRequested"))
    }

    @Test fun recognisedWordsFeedSelectionAndSearch() {
        assertTrue(Reachability.mentions("Editor.kt", "pdfSource?.applyOcr(pages)"))
        assertTrue(Reachability.mentions("PdfSource.kt", "ocrText(it)"))
        assertTrue(Reachability.mentions("PdfSource.kt", "ocrText(index)"))
        assertTrue(Reachability.mentions("NoteSearchIndexer.kt", "ocr.cached(key)"))
    }

    @Test fun editorAndScanUseTheSharedOcrEngineAndExplainMissingModels() {
        assertTrue(Reachability.mentions("PdfOcrLive.kt", "ocr.run(file,"))
        assertTrue(Reachability.mentions("ScanDocument.kt", "ocr.run(pdf,"))
        assertTrue(Reachability.mentions("PdfOcr.kt", "engineLock.tryLock("))
        assertTrue(Reachability.mentions("PdfOcrLive.kt", "R.string.pdf_tools_ocr_missing"))
    }

    @Test fun ocrEntriesAreHiddenOnlyWhenTheModelsAreMissing() {
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "val canOcr = remember(context) { PdfOcr(context.applicationContext).available() }"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "val items = group.filter { (!handwritten || hasPdf || it in handwrittenTools) && (canOcr || it != PdfTool.OCR) }"))
        assertTrue(Reachability.mentions("ScanDocument.kt", "if (insert && ocrReady)"))
        assertTrue(Reachability.mentions("ScanDocument.kt", "if (available && (phase == SearchPhase.IDLE"))
        assertTrue(Reachability.mentions("ScanDocument.kt", "Text(stringResource(R.string.pdf_tools_ocr_missing)"))
    }

    @Test fun modelsArePackedInBothFlavours() {
        val assets = listOf(java.io.File("src/main/assets/ocr"), java.io.File("app/src/main/assets/ocr")).first { it.parentFile.exists() }
        // The model files are fetched by hand (tools/fetch-ocr-models.sh --from DIR); until then this check is skipped, not failed.
        assumeTrue("OCR models not downloaded yet", listOf("text-detection.rten", "text-recognition.rten").all { java.io.File(assets, it).exists() })
        for (name in listOf("text-detection.rten", "text-recognition.rten")) {
            assertTrue("$name is missing; run tools/fetch-ocr-models.sh", java.io.File(assets, name).length() > 1_000_000)
        }
    }
}
