package com.xnotes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.pdf.AnnotationSummary
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** The side panel's Annotations tab row that opens [AnnotationSummaryDialog]; shown for PDFs only. */
@Composable
internal fun AnnotationSummaryButton(editor: Editor) {
    if (!editor.hasPdf || editor.readOnly) return
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().testTag("annotation-summary-button")
            .clickable(role = Role.Button) { open = true }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(XnotesIcons.contents, null, Modifier.size(18.dp), tint = palette.accent.toComposeColor())
        Text(stringResource(R.string.annotation_summary_button), color = palette.accent.toComposeColor(), fontSize = 13.sp)
    }
    if (open) AnnotationSummaryDialog(editor) { open = false }
}

/** Asks how to sort the summary and whether to leave out all but highlights, then writes it. */
@Composable
internal fun AnnotationSummaryDialog(editor: Editor, onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    var group by remember { mutableStateOf(AnnotationSummary.Group.PAGE) }
    var highlightsOnly by remember { mutableStateOf(false) }
    SheetDialog(
        title = stringResource(R.string.annotation_summary_title),
        text = stringResource(R.string.annotation_summary_hint),
        onDismiss = onDismiss,
        foot = {
            ConfirmButtons(stringResource(R.string.annotation_summary_action), onDismiss) {
                editor.summariseAnnotations(AnnotationSummary.Options(group, highlightsOnly))
                onDismiss()
            }
        },
    ) {
        PdfPagesChoice(stringResource(R.string.annotation_summary_by_page), group == AnnotationSummary.Group.PAGE) {
            group = AnnotationSummary.Group.PAGE
        }
        PdfPagesChoice(stringResource(R.string.annotation_summary_by_colour), group == AnnotationSummary.Group.COLOUR) {
            group = AnnotationSummary.Group.COLOUR
        }
        Row(
            Modifier.fillMaxWidth()
                .toggleable(highlightsOnly, role = Role.Checkbox) { highlightsOnly = it }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = highlightsOnly, onCheckedChange = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.annotation_summary_highlights_only), color = palette.text.toComposeColor())
        }
    }
}
