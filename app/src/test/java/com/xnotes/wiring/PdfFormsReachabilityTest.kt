package com.xnotes.wiring

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Filling PDF forms is reached two ways, with no flag in the way: a tap on a field of an open PDF,
 * and PDF tools ▸ Forms (Fill form, Make fillable, Flatten, Clear form, Your details).
 */
class PdfFormsReachabilityTest {
    @Test fun theOverlayIsInTheEditorPane() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.PdfFormOverlay(editor)"))
        Reachability.assertAllUsed("PdfFormOverlay.kt", "PdfFormOverlay", "pdfForms")
        Reachability.assertAllUsed("PdfFormSession.kt", "PdfFormSession")
    }

    @Test fun aTapOnAFieldReachesTheFormEditor() {
        assertTrue(Reachability.mentions("PdfFormOverlay.kt", "editor.controller.onPdfFormTap = { pageIndex, local -> session.tap(pageIndex, local) }"))
        assertTrue(Reachability.mentions("InteractionController.kt", "var onPdfFormTap: ((Int, Pt) -> Boolean)? = null"))
        // A finger tap that pans (the Hand tool, or any tool while the finger does not draw).
        assertTrue(Reachability.mentions("InteractionController.kt", "if (onPdfFormTap?.invoke(i, state.toPageSpace(i, content)) == true) return true"))
        // A tap with the Text tool on a PDF page.
        assertTrue(Reachability.mentions("InteractionController.kt", "onPdfFormTap?.invoke(pi, startLocal) == true || onPdfTextTap?.invoke(pi, startLocal) == true"))
    }

    @Test fun theOverlayIsActiveOnAnyWritablePdf() {
        assertTrue(Reachability.mentions("PdfFormOverlay.kt", "val active = editor.hasPdf && !editor.readOnly"))
        assertFalse(Reachability.mentions("PdfFormOverlay.kt", "if (false"))
    }

    @Test fun pdfToolsHasAFormsTile() {
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "FORMS(R.string.pdf_forms_tile, XnotesIcons.checkboxItem)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.EDIT, PdfTool.REDACT, PdfTool.OCR, PdfTool.FORMS"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.FORMS -> PdfFormsToolsDialog(editor, page, dismiss)"))
        Reachability.assertAllUsed("PdfFormTools.kt", "PdfFormsToolsDialog")
    }

    @Test fun theFormsSheetOffersEveryAction() {
        for (tag in listOf("pdf-forms-fill", "pdf-forms-make-fillable", "pdf-forms-flatten", "pdf-forms-clear", "pdf-forms-profile")) {
            assertTrue(tag, Reachability.mentions("PdfFormTools.kt", "\"$tag\""))
        }
        assertTrue(Reachability.mentions("PdfFormTools.kt", "session.wholeForm({ it.flatten() })"))
        assertTrue(Reachability.mentions("PdfFormTools.kt", "session.wholeForm({ it.reset() })"))
        assertTrue(Reachability.mentions("PdfFormTools.kt", "session.wholeForm({ it.addFields(pdfPage, blanks) })"))
    }

    @Test fun theEngineCallsAreUsed() {
        Reachability.assertAllUsed("PdfForms.kt", "PdfForms", "PdfFormValue", "PdfFormBlank")
        Reachability.assertAllUsed("PdfFormsProfile.kt", "PdfFormsProfile")
        Reachability.assertAllUsed("FormFields.kt", "FormNavigation", "FormFieldInfo")
        Reachability.assertAllUsed("FormProfile.kt", "FormSuggestions", "FormProfile")
        for (call in listOf("forms.setValue(", "saveRebased()", ".detect(pdfPage)", "fields()")) {
            assertTrue(call, Reachability.mentions("PdfFormSession.kt", call))
        }
        assertTrue(Reachability.mentions("PdfFormSession.kt", "editor.history.push(step)"))
        // Every native the Kotlin side declares has its Rust export.
        val rust = java.io.File(Reachability.root(), "../../../../rust/xnotes-pdfkit/src/forms.rs").readText()
        for (native in listOf("Open", "Close", "Fields", "SetValue", "Reset", "Flatten", "Detect", "AddFields", "SaveRebased")) {
            assertTrue(native, rust.contains("Java_com_xnotes_platform_PdfFormsNative_native$native("))
        }
    }

    @Test fun theRustModuleIsBuilt() {
        val crate = java.io.File(Reachability.root(), "../../../../rust/xnotes-pdfkit")
        assertTrue(java.io.File(crate, "src/lib.rs").readText().contains("mod forms;"))
        assertTrue(java.io.File(crate, "Cargo.toml").readText().contains("pdfcraft-forms"))
    }

    @Test fun formInputsAreLockedAndMaskedWhileSaving() {
        assertTrue(Reachability.mentions("PdfFormOverlay.kt", "enabled = !session.busy,\n            textStyle = style"))
        assertTrue(Reachability.mentions("PdfFormOverlay.kt", "field.password && (!showPassword || session.busy)"))
        assertTrue(Reachability.mentions("PdfFormOverlay.kt", "if (session.busy) Row("))
    }
}
