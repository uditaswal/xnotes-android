package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** PDF replacements reach the native editor and the shared PDF history path. */
class PdfSearchReplaceReachabilityTest {
    @Test fun theEditorUsesTheNativeBatchAndReturnsARevision() {
        assertTrue(Reachability.mentions("PdfSearchReplace.kt", "kit.searchReplace(edits)"))
        assertTrue(Reachability.mentions("PdfKit.kt", "PdfKitNative.nativeSearchReplace(it, json)"))
        assertTrue(Reachability.mentions("PdfSearchReplace.kt", "PdfInlineEditCommand("))
        assertTrue(Reachability.mentions("PdfSearchReplace.kt", "PdfSearchApplied(report, written.command)"))
        assertTrue(Reachability.mentions("PdfSearchReplace.kt", "handOffPdfSearchWrite("))
        assertTrue(Reachability.mentions("PdfSearchReplace.kt", "planPdfSearch(query, replacement, text"))
    }
}
