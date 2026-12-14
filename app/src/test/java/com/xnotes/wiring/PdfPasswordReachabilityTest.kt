package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPasswordReachabilityTest {
    @Test fun normalOpenReachesThePasswordPromptAndAuthenticatedReader() {
        assertTrue(Reachability.mentions("OpenTabs.kt", "pane.openAsync(uri, tab.name)"))
        assertTrue(Reachability.mentions("Editor.kt", "openFrom(uri, name, askPdfPassword = true)"))
        assertTrue(Reachability.mentions("Editor.kt", "openProtectedPdf(uri, timing)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "PdfPasswordHost(pane)"))
        assertTrue(Reachability.mentions("PdfPasswordDialogs.kt", "request.answer.complete(PdfPasswordEntry("))
    }

    @Test fun autosaveAndPdfToolsUseTheProtectedWriter() {
        assertTrue(Reachability.mentions("Editor.kt", "withPdfSaveChoice(doc)"))
        assertTrue(Reachability.mentions("Editor.kt", "PdfPassword.protect(to, protection)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.PASSWORD -> PdfToolsPasswordDialog("))
        assertTrue(Reachability.mentions("PdfPasswordDialogs.kt", "editor.changePdfProtection("))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.SAVE_AS -> onSaveAs(editor)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.EXPORT -> onExport(editor)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "PdfPasswordOutputDialog(request"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "PdfPassword.protect(temp, protection)"))
        Reachability.assertAllUsed("PdfPasswordDialogs.kt", "PdfPasswordHost", "PdfPasswordOutputDialog", "PdfPasswordTool")
    }
}
