package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfMarkBatchReachabilityTest {
    @Test fun marksCanBeEditedAndDeletedFromTheSelectionBar() {
        assertTrue(Reachability.mentions("CanvasMenus.kt", "host.selectedPdfMarkItem()"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "PdfMarkEditDialog(editor, item, deleting)"))
        assertTrue(Reachability.mentions("PdfMarkEditDialog.kt", "editor.changePdfMarks(item, whole"))
        assertTrue(Reachability.mentions("Editor.kt", "PdfMarkBatches.members(selected"))
        Reachability.assertAllUsed("PdfMarkBatch.kt", "newHeaderFooterAnchors")
    }

    @Test fun creationStoresTheSourceAndStyles() {
        assertTrue(Reachability.mentions("PdfPagesMarks.kt", "tagPdfMarks(items, source"))
        assertTrue(Reachability.mentions("PdfPagesStamps.kt", "source = source"))
        assertTrue(Reachability.mentions("DocumentCodec.kt", "PdfMarkCodec.encode"))
        Reachability.assertAllUsed("PdfMarkColor.kt", "PdfMarkColor")
    }
}
