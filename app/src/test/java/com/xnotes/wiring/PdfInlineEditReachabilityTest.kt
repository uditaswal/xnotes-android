package com.xnotes.wiring

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The in-place PDF text editor is reached from the Text tool on a PDF page, with no flag in the way. */
class PdfInlineEditReachabilityTest {
    @Test fun theOverlayIsInTheEditorPane() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.PdfInlineEditOverlay(editor)"))
        Reachability.assertAllUsed("PdfInlineEditOverlay.kt", "PdfInlineEditOverlay")
        Reachability.assertAllUsed("PdfInlineEdit.kt", "PdfInlineEditSession", "startPdfInlineEditing")
    }

    @Test fun theTextToolsTapOnAPdfPageReachesTheEditor() {
        assertTrue(Reachability.mentions("PdfInlineEditOverlay.kt", "editor.controller.onPdfTextTap = { pageIndex, local -> session.tap(pageIndex, local) }"))
        assertTrue(Reachability.mentions("InteractionController.kt", "var onPdfTextTap: ((Int, Pt) -> Boolean)? = null"))
        assertTrue(Reachability.mentions("InteractionController.kt", "return beginTextBoxGesture(content, editOnTap = true)"))
        assertTrue(Reachability.mentions("InteractionController.kt", "textTapEdits = editOnTap"))
        assertTrue(Reachability.mentions("InteractionController.kt", "onPdfTextTap?.invoke(pi, startLocal) == true"))
        // The Text tool is on the bar as it ships.
        assertTrue(Reachability.mentions("ToolbarLayout.kt", "ToolbarItem.RULER, ToolbarItem.TEXT,"))
    }

    @Test fun theArmedConditionIsTheTextToolOnAWritablePdf() {
        assertTrue(Reachability.mentions("PdfInlineEditOverlay.kt", "val armed = (editor.tool == Tool.TEXT || editor.tool == Tool.TEXT_BOX) && editor.hasPdf && !editor.readOnly"))
        assertFalse(Reachability.mentions("PdfInlineEditOverlay.kt", "if (false"))
    }

    @Test fun oneTextButtonOnAPdf() {
        assertTrue(Reachability.mentions("Toolbar.kt", "!(tool == Tool.TEXT_BOX && editor.hasPdf)"))
    }

    @Test fun pdfToolsEditTextOpensInPlaceEditingAndTheFullScreenEditorIsForRedaction() {
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "if (!redact) return startPdfInlineEditing()"))
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "selectTool(Tool.TEXT)"))
    }

    @Test fun clearingTheFieldStillReachesTheCommit() {
        assertTrue(Reachability.mentions("PdfInlineEditOverlay.kt", "onValueChange = { session.value = it }"))
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "val text = value.text"))
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "val substituted = kit.inlineCommit(text)"))
    }

    @Test fun theEngineCallsAreUsed() {
        Reachability.assertAllUsed("PdfKit.kt", "inlineBlocks", "inlineOpen", "inlineLayout", "inlineCommit", "inlineClose", "saveRebased")
        Reachability.assertAllUsed("PdfInlineEditGeometry.kt", "PdfInlineEditGeometry", "PdfInlineEditLayout")
        Reachability.assertAllUsed("PdfInlineEditCommand.kt", "PdfInlineEditCommand", "PdfRevisionFile")
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "handOffPdfWrite("))
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "editor.history.push(written.step)"))
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "abandon = { written -> restore(o.pdfFile, written) }"))
    }
    @Test fun keyboardSelectionAndCutReachTheTextModel() {
        assertTrue(Reachability.mentions("FlowInput.kt", "android.R.id.selectAll -> session.selectAll()"))
        assertTrue(Reachability.mentions("FlowInput.kt", "android.R.id.cut -> onCut()"))
        assertTrue(Reachability.mentions("Editor.kt", "it.onCut = { flowCopySelection(cut = true) }"))
    }

    @Test fun failedSaveCanReopenTheParagraphBeforeRetrying() {
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "reopenForWrite(o)"))
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "if (PdfFileStamp.of(file) != o.stamp) throw"))
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "o.block.index, o.block.grouped, preview, font"))
    }

    @Test fun unsupportedFontDeletionIsReachable() {
        assertTrue(Reachability.mentions("PdfInlineEditOverlay.kt", "session.deleteParagraph()"))
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "fun deleteParagraph()"))
        assertTrue(Reachability.mentions("PdfInlineEdit.kt", "        commit()"))
    }
}
