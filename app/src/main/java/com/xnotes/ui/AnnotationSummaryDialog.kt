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

/** Chooses the marks and text to include, and how to group them. */
@Composable
internal fun AnnotationSummaryDialog(editor: Editor, onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    var group by remember { mutableStateOf(AnnotationSummary.Group.PAGE) }
    var kinds by remember { mutableStateOf(AnnotationSummary.Kind.entries.toSet()) }
    var includeMarkedText by remember { mutableStateOf(true) }
    SheetDialog(
        title = stringResource(R.string.annotation_summary_title),
        text = stringResource(R.string.annotation_summary_hint),
        onDismiss = onDismiss,
        foot = {
            ConfirmButtons(stringResource(R.string.annotation_summary_action), onDismiss) {
                editor.summariseAnnotations(AnnotationSummary.Options(group, kinds, includeMarkedText))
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
        Text(stringResource(R.string.annotation_summary_types), color = palette.textDim.toComposeColor())
        for (kind in AnnotationSummary.Kind.entries) {
            val label = when (kind) {
                AnnotationSummary.Kind.HIGHLIGHT -> R.string.annotation_summary_highlights
                AnnotationSummary.Kind.UNDERLINE -> R.string.annotation_summary_underlines
                AnnotationSummary.Kind.STRIKEOUT -> R.string.annotation_summary_strikeouts
                AnnotationSummary.Kind.SQUIGGLY -> R.string.annotation_summary_squigglies
                AnnotationSummary.Kind.STICKY -> R.string.annotation_summary_stickies
                AnnotationSummary.Kind.COMMENT -> R.string.annotation_summary_comments
                AnnotationSummary.Kind.INK -> R.string.annotation_summary_drawings
            }
            SummaryCheck(stringResource(label), kind in kinds, "summary-kind-${kind.name}") { checked ->
                kinds = if (checked) kinds + kind else kinds - kind
            }
        }
        SummaryCheck(stringResource(R.string.annotation_summary_marked_text), includeMarkedText, "summary-marked-text") {
            includeMarkedText = it
        }
    }
}

@Composable
private fun SummaryCheck(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().testTag(tag).toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text(label, color = palette.text.toComposeColor())
    }
}
