package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSelectionColumnsReachabilityTest {
    @Test fun selectionAndMarkupUseTheColumnAwareSpans() {
        assertTrue(Reachability.mentions("TextSelection.kt", "PdfSelectionColumns.parts("))
        assertTrue(Reachability.mentions("TextSelection.kt", "partsOn(page, text).flatMap"))
        assertTrue(Reachability.mentions("Markups.kt", "sel.quads(page, text)"))
        assertTrue(Reachability.mentions("PdfTextController.kt", "sel.quads(page, text)"))
        assertTrue(Reachability.mentions("Editor.kt", "sel.text {"))
    }
}
