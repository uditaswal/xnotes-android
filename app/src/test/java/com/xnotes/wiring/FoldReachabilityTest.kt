package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** Folding is only done when the layout skips folded paragraphs, a tap on the chevron folds, and the format bar offers the toggle. */
class FoldReachabilityTest {
    @Test fun theLayoutSkipsFoldedParagraphsAndPlacesChevrons() {
        assertTrue(Reachability.mentions("FlowLayout.kt", "Folding.hidden("))
        assertTrue(Reachability.mentions("FlowLayout.kt", "FoldChevron("))
        assertTrue(Reachability.mentions("FlowPainter.kt", "paintFold("))
    }

    @Test fun aTapOnAChevronReachesTheEditor() {
        assertTrue(Reachability.mentions("FlowTextController.kt", "foldAt("))
        assertTrue(Reachability.mentions("Editor.kt", "ctrl.onFold = { foldTapped(it) }"))
        Reachability.assertAllUsed("TypedNoteFold.kt", "foldTapped", "unfoldForHit", "newToggleQuote")
    }

    @Test fun theFormatBarOffersTheToggleBlockAndSearchUnfolds() {
        assertTrue(Reachability.mentions("TypedNoteFormatBar.kt", "flowStartQuote(null, toggle = true)"))
        assertTrue(Reachability.mentions("Editor.kt", "unfoldForHit("))
    }

    @Test fun theFileKeepsObsidiansSyntax() {
        assertTrue(Reachability.mentions("MarkdownParser.kt", "CALLOUT_HEAD"))
        assertTrue(Reachability.mentions("MarkdownWriter.kt", "toggle.startsFolded"))
    }
}
