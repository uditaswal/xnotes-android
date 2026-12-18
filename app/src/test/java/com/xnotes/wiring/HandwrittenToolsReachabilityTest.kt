package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class HandwrittenToolsReachabilityTest {
    @Test fun handwrittenNotesReachTheSharedToolsAndEditableMarks() {
        assertTrue(Reachability.mentions("Toolbar.kt", "if (editor.hasPdf || editor.canUseHandwrittenTools) PdfToolsButton(editor)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.SIGNATURE, PdfTool.STAMP, PdfTool.WATERMARK, PdfTool.PAGE_NUMBERS"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.PASSWORD, PdfTool.COMPRESS, PdfTool.SAVE_AS, PdfTool.EXPORT"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "HandwrittenProtectDialog(dismiss)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "HandwrittenCompressDialog(dismiss)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "onSaveEditable(editor)"))
        assertTrue(Reachability.mentions("Editor.kt", "if (!canUsePageMarks || readOnly || labels.isEmpty())"))
        assertTrue(Reachability.mentions("Editor.kt", "if (!canUsePageMarks || readOnly) return false"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "launchSaveAs(pane, asPdf = false)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "if (uri == null || savePane.state.document !== doc)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "saveAsDocument = target.state.document"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "exportCompressedHandwrittenPdf(context, from, preset, out, progress, cancelled)"))
    }
}
