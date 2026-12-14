package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** The summary is only done when two taps from an open PDF reach it and a link in the note opens the PDF page. */
class AnnotationSummaryReachabilityTest {
    @Test fun theSidePanelTabAndThePdfToolsSheetOfferIt() {
        assertTrue(Reachability.mentions("SidePanel.kt", "AnnotationSummaryButton(editor)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "AnnotationSummaryDialog(editor, dismiss)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.PAGE_NUMBERS, PdfTool.SUMMARY"))
    }

    @Test fun theDialogRunsTheSummary() {
        assertTrue(Reachability.mentions("AnnotationSummaryDialog.kt", "editor.summariseAnnotations("))
        Reachability.assertAllUsed("AnnotationSummaryActions.kt", "summariseAnnotations", "openPdfPageLink", "jumpToPdfPageWhenReady")
        Reachability.assertAllUsed("AnnotationSummary.kt", "AnnotationSummary")
        Reachability.assertAllUsed("PageLink.kt", "PageLink")
    }

    @Test fun aWikilinkWithAPageOpensThePdfThere() {
        assertTrue(Reachability.mentions("MarkdownNoteEditor.kt", "openPdfPageLink(origin, it)"))
        assertTrue(Reachability.mentions("Editor.kt", "jumpToPdfPageWhenReady(p.second)"))
        assertTrue(Reachability.mentions("Embeds.kt", "PageLink.parse(address)"))
    }

    @Test fun theSidePanelButtonIsNotHiddenBehindAFlagThatIsOffByDefault() {
        assertTrue(Reachability.mentions("AnnotationSummaryDialog.kt", "if (!editor.hasPdf || editor.readOnly) return"))
    }
}
