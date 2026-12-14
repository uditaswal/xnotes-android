package com.xnotes.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.md.Citation
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Asks which note goes beside the open PDF and how its quotes are cited, then opens the split. */
@Composable
internal fun SourceSplitDialog(editor: Editor, onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    val pdfUri = editor.currentUri
    var notes by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    // Null is the note kept for this PDF, made on first use.
    var chosen by remember { mutableStateOf<String?>(null) }
    var style by remember { mutableStateOf(editor.citationStyle) }
    LaunchedEffect(pdfUri) {
        if (pdfUri != null) {
            notes = withContext(Dispatchers.IO) { runCatching { editor.notesBesidePdf(pdfUri) }.getOrDefault(emptyList()) }
        }
    }
    SheetDialog(
        title = stringResource(R.string.source_split_title),
        text = stringResource(R.string.source_split_hint),
        onDismiss = onDismiss,
        foot = {
            ConfirmButtons(stringResource(R.string.source_split_open), onDismiss) {
                editor.citationStyle = style
                editor.openNoteBeside(chosen)
                onDismiss()
            }
        },
    ) {
        PdfPagesChoice(stringResource(R.string.source_split_new), chosen == null) { chosen = null }
        if (notes.isNotEmpty()) {
            Text(
                stringResource(R.string.source_split_notes),
                Modifier.padding(start = 12.dp, top = 4.dp),
                color = palette.textDim.toComposeColor(),
                fontSize = 13.sp,
            )
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()).testTag("source-split-notes"),
            ) {
                for ((name, uri) in notes) PdfPagesChoice(name, chosen == uri) { chosen = uri }
            }
        }
        Text(
            stringResource(R.string.source_split_citation),
            Modifier.padding(start = 12.dp, top = 4.dp),
            color = palette.textDim.toComposeColor(),
            fontSize = 13.sp,
        )
        PdfPagesChoice(stringResource(R.string.source_split_cite_para), style == Citation.Pinpoint.PAGE_PARA) { style = Citation.Pinpoint.PAGE_PARA }
        PdfPagesChoice(stringResource(R.string.source_split_cite_page), style == Citation.Pinpoint.PAGE) { style = Citation.Pinpoint.PAGE }
        PdfPagesChoice(stringResource(R.string.source_split_cite_none), style == Citation.Pinpoint.NONE) { style = Citation.Pinpoint.NONE }
    }
}
