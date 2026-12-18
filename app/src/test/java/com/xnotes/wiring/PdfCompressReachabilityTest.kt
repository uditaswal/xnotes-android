package com.xnotes.wiring

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfCompressReachabilityTest {
    @Test fun pdfToolsOffersCompress() {
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "COMPRESS(R.string.pdf_compress_tile"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.PASSWORD, PdfTool.COMPRESS"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.COMPRESS -> if (editor.canUseHandwrittenTools) {\n            HandwrittenCompressDialog(dismiss)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "} else PdfCompressDialog(editor, dismiss)"))
        assertTrue(Reachability.mentions("PdfCompressDialog.kt", "PdfCompress.compress(source, output, password, chosen, control)"))
        Reachability.assertAllUsed("PdfCompressDialog.kt", "PdfCompressDialog", "smallerPdfForShare")
    }

    @Test fun shareOffersASmallerCopyOfAPdf() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "R.string.pdf_compress_share_smaller"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "shareUri?.let { shareSmallerPdf(it) }"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.smallerPdfForShare("))
        // A PDF goes straight out only when the engine is missing; otherwise it gets the chooser.
        assertTrue(Reachability.mentions("EditorActivity.kt", "DocumentKind.PDF && !com.xnotes.platform.PdfCompress.available"))
    }

    @Test fun compressionAndShareCheckTheSavedRevisionBeforeHandoff() {
        assertTrue(Reachability.mentions("PdfCompressDialog.kt", "editor.preparePdfHandoff(uri, document)"))
        assertTrue(Reachability.mentions("PdfCompressDialog.kt", "editor.freshenPdf(uri)"))
        assertTrue(Reachability.mentions("PdfCompressDialog.kt", "if (checkCopyReady()) saver.launch(now.file.name)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "pane.preparePdfHandoff(uri, doc)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "freshenThen(listOf(uriStr)) { canShare ->"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "if (!canShare())"))
    }

    @Test fun theNativeCallsMatchTheRustExports() {
        val rust = Reachability.root().resolve("../../../../rust/xnotes-pdfkit/src/optimize.rs").canonicalFile
        val source = rust.readText()
        assertTrue(source.contains("Java_com_xnotes_platform_PdfCompressNative_nativeEstimate"))
        assertTrue(source.contains("Java_com_xnotes_platform_PdfCompressNative_nativeCompress"))
        assertTrue(rust.resolveSibling("lib.rs").readText().contains("mod optimize;"))
        assertTrue(Reachability.mentions("PdfCompress.kt", "external fun nativeEstimate"))
        assertTrue(Reachability.mentions("PdfCompress.kt", "external fun nativeCompress"))
        // Not hidden behind a flag.
        assertFalse(Reachability.mentions("PdfToolsHub.kt", "PdfTool.COMPRESS -> if (false)"))
    }
}
