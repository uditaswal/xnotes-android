package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** Note beside and Quote to note are only done when a tap from an open PDF reaches them. */
class SourceSplitReachabilityTest {
    @Test fun thePdfToolsSheetOffersNoteBeside() {
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.NOTE_BESIDE -> SourceSplitDialog(editor, dismiss)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.SUMMARY, PdfTool.NOTE_BESIDE"))
        assertTrue(Reachability.mentions("SourceSplitDialog.kt", "editor.openNoteBeside(chosen)"))
    }

    @Test fun theSelectionBarOffersQuoteToNote() {
        assertTrue(Reachability.mentions("CanvasMenus.kt", "editor.quoteSelectionToNote()"))
        Reachability.assertAllUsed("SourceSplit.kt", "quoteSelectionToNote", "openNoteBeside", "notesBesidePdf", "citationStyle")
        Reachability.assertAllUsed("Citation.kt", "Citation")
    }

    @Test fun theQuoteLinkOpensThePdfThroughTheSharedPageLinkPath() {
        assertTrue(Reachability.mentions("Citation.kt", "PageLink.link("))
        assertTrue(Reachability.mentions("MarkdownNoteEditor.kt", "openPdfPageLink(origin, it)"))
    }

    @Test fun typedNotesAreNotKeptOutOfTheSplit() {
        // Each pane of a split with a typed note keeps its own bar; only the shared one is skipped.
        assertTrue(Reachability.mentions("EditorActivity.kt", "!editor.openIsMarkdown && second?.openIsMarkdown != true"))
    }
}
