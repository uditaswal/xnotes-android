package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfMarksReachabilityTest {
    @Test fun threeTilesAreInTheMarkGroupAndOpenTheDialog() {
        val hub = "PdfToolsHub.kt"
        assertTrue(Reachability.mentions(hub, "PdfTool.WATERMARK, PdfTool.HEADER_FOOTER, PdfTool.PAGE_NUMBERS"))
        assertTrue(Reachability.mentions(hub, "PdfTool.WATERMARK -> PdfPagesMarksDialog(editor, page, PdfMarkKind.WATERMARK"))
        assertTrue(Reachability.mentions(hub, "PdfTool.HEADER_FOOTER -> PdfPagesMarksDialog(editor, page, PdfMarkKind.HEADER_FOOTER"))
        assertTrue(Reachability.mentions(hub, "PdfTool.PAGE_NUMBERS -> PdfPagesMarksDialog(editor, page, PdfMarkKind.PAGE_NUMBERS"))
    }

    @Test fun theDialogWritesThroughTheEditorAndItsEntryPointsAreUsed() {
        assertTrue(Reachability.mentions("PdfPagesMarks.kt", "editor.placePdfMarkItems"))
        assertTrue(Reachability.mentions("Editor.kt", "internal fun placePdfMarkItems("))
        Reachability.assertAllUsed("PdfPagesMarks.kt", "PdfPagesMarksDialog")
        Reachability.assertAllUsed("PdfPagesMarksRender.kt", "buildWatermarkItems", "buildTextMarkItems", "PdfMarksPreview")
        Reachability.assertAllUsed(
            "PageMarks.kt", "planHeaderFooter", "planPageNumbers", "watermarkAngle", "watermarkScale",
        )
    }
}
