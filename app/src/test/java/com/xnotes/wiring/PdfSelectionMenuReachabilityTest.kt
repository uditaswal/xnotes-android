package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSelectionMenuReachabilityTest {
    @Test fun arrowUsesTheExistingPdfTextSelectionPath() {
        assertTrue(Reachability.mentions("InteractionController.kt", "FreePointer.isTextSelection(tool, effectiveTool)"))
        assertTrue(Reachability.mentions("InteractionController.kt", "pdfText?.longPress(textPage,"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "PdfSelectionMenu(editor)"))
    }
}
