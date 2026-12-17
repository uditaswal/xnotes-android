package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSelectionMenuReachabilityTest {
    @Test fun narrowBarKeepsDisplacedMarksInTheSharedMenu() {
        assertTrue(Reachability.mentions("CanvasMenus.kt", "PdfSelectionBarLayout.fit("))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "marks.drop(layout.inlineMarks)"))
    }

    @Test fun arrowUsesTheExistingPdfTextSelectionPath() {
        assertTrue(Reachability.mentions("InteractionController.kt", "FreePointer.isTextSelection(tool, effectiveTool)"))
        assertTrue(Reachability.mentions("InteractionController.kt", "pdfText?.longPress(textPage,"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "PdfSelectionMenu(editor, onInsertImageAt"))
    }
    @Test fun selectionAndStickyActionsReachTheirEditors() {
        assertTrue(Reachability.mentions("CanvasMenus.kt", "editor.markPdfSelection(type, markColor)"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "for (row in quickRows)"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "PdfSelectionQuickAction.COMMENT ->"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "PdfSelectionQuickAction.PASTE ->"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "PdfSelectionQuickAction.INSERT_IMAGE ->"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "PdfSelectionQuickAction.STICKY ->"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "insertAtSelection(editor::pasteItemsAt)"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "insertAtSelection(editor::addStickyNoteAt)"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "insertAtSelection(onInsertImageAt)"))
        assertTrue(Reachability.mentions("StickyCard.kt", "stringResource(R.string.copy), onCopy"))
        assertTrue(Reachability.mentions("StickyFlags.kt", "ItemClipboard.copySticky("))
    }
}
