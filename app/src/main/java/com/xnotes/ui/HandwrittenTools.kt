package com.xnotes.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.pdf.PdfCompressPreset
import com.xnotes.platform.PdfCompress
import com.xnotes.platform.PdfPassword
import com.xnotes.platform.PdfProtection
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Page marks can also be placed on editable handwritten notes. */
internal val Editor.canUseHandwrittenTools: Boolean
    get() = noteOpen && !canvasOpen && sheetOpen == null && !openIsMarkdown && !openIsPdf

internal val Editor.canUsePageMarks: Boolean
    get() = hasPdf || canUseHandwrittenTools

/** Protection applies to the exported PDF copy. The handwritten note stays open. */
@Composable
internal fun HandwrittenProtectDialog(onDismiss: () -> Unit, export: (PdfProtection) -> Unit) {
    if (!PdfPassword.available) {
        SheetDialog(
            title = stringResource(R.string.pdf_password_protect),
            text = stringResource(R.string.pdf_password_unavailable),
            onDismiss = onDismiss,
            foot = { DialogButtons { DialogButton(stringResource(R.string.cancel), onClick = onDismiss) } },
        )
        return
    }
    val request = PdfPasswordOutputRequest(R.string.pdf_password_protect, null, cancel = onDismiss) { protection ->
        onDismiss()
        if (protection != null) export(protection)
    }
    PdfPasswordOutputDialog(request, onDismiss = {}, forceProtection = true)
}

/** Choose the quality of a compressed PDF copy before rendering it. */
@Composable
internal fun HandwrittenCompressDialog(onDismiss: () -> Unit, export: (PdfCompressPreset) -> Unit) {
    var preset by remember { mutableStateOf(PdfCompressPreset.DEFAULT) }
    if (!PdfCompress.available) {
        SheetDialog(
            title = stringResource(R.string.pdf_compress_tile),
            text = stringResource(R.string.pdf_compress_unavailable),
            onDismiss = onDismiss,
            foot = { DialogButtons { DialogButton(stringResource(R.string.cancel), onClick = onDismiss) } },
        )
        return
    }
    SheetDialog(
        title = stringResource(R.string.handwritten_compress_copy),
        text = stringResource(R.string.handwritten_copy_help),
        onDismiss = onDismiss,
        foot = {
            ConfirmButtons(stringResource(R.string.export_pdf), onDismiss) {
                onDismiss()
                export(preset)
            }
        },
    ) {
        Column {
            for (choice in PdfCompressPreset.entries) {
                val label = stringResource(when (choice) {
                    PdfCompressPreset.EMAIL -> R.string.pdf_compress_email
                    PdfCompressPreset.PRINT -> R.string.pdf_compress_print
                    PdfCompressPreset.SMALLEST -> R.string.pdf_compress_smallest
                })
                SheetButton(label, Modifier.fillMaxWidth(), if (choice == preset) ButtonKind.CHOICE else ButtonKind.PLAIN) {
                    preset = choice
                }
            }
        }
    }
}
