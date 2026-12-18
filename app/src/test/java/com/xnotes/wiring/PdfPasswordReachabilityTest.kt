package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPasswordReachabilityTest {
    @Test fun normalOpenReachesThePasswordPromptAndAuthenticatedReader() {
        assertTrue(Reachability.mentions("OpenTabs.kt", "pane.openAsync(uri, tab.name)"))
        assertTrue(Reachability.mentions("Editor.kt", "openFrom(uri, name, askPdfPassword = true)"))
        assertTrue(Reachability.mentions("Editor.kt", "openProtectedPdf(uri, timing)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "PdfPasswordHost(pane)"))
        assertTrue(Reachability.mentions("PdfPasswordDialogs.kt", "request.submit(PdfPasswordEntry("))
    }

    @Test fun outputPasswordsHaveIndependentVisibilityControls() {
        assertTrue(Reachability.mentions("PdfPasswordDialogs.kt", "PdfOutputSecretField(\n                password,"))
        assertTrue(Reachability.mentions("PdfPasswordDialogs.kt", "PdfOutputSecretField(\n                owner,"))
        assertTrue(Reachability.mentions("PdfPasswordDialogs.kt", "PdfPasswordVisibility(show) { show = !show }"))
        assertTrue(Reachability.mentions("PdfPasswordDialogs.kt", "enabled = !request.verifying"))
        assertTrue(Reachability.mentions("PdfPasswordDialogs.kt", "if (request.verifying) Row("))
    }

    @Test fun autosaveAndPdfToolsUseTheProtectedWriter() {
        assertTrue(Reachability.mentions("Editor.kt", "withPdfSaveChoice(doc)"))
        assertTrue(Reachability.mentions("Editor.kt", "PdfPassword.protect(to, protection)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "else PdfToolsPasswordDialog("))
        assertTrue(Reachability.mentions("PdfPasswordDialogs.kt", "editor.changePdfProtection("))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.SAVE_AS -> if (editor.canUseHandwrittenTools) onSaveEditable(editor) else onSaveAs(editor)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.EXPORT -> onExport(editor)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "PdfPasswordOutputDialog(request"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "PdfPassword.protect(temp, protection)"))
        Reachability.assertAllUsed("PdfPasswordDialogs.kt", "PdfPasswordHost", "PdfPasswordOutputDialog", "PdfPasswordTool")
    }
}
