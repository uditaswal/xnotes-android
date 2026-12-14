package com.xnotes.ui

import androidx.compose.runtime.Composable

@Composable
internal fun PdfToolsPasswordDialog(editor: Editor, onDismiss: () -> Unit) =
    PdfPasswordTool(editor, onDismiss)
