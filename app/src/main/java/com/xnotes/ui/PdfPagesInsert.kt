package com.xnotes.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.model.Page
import com.xnotes.core.model.PageTemplates
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

@Composable
internal fun PdfPagesInsertRows(isCover: Boolean, onChoose: (Boolean) -> Unit) {
    if (!isCover) {
        MenuItem(stringResource(R.string.pdf_pages_insert_before), XnotesIcons.plus) { onChoose(true) }
    }
    MenuItem(stringResource(R.string.pdf_pages_insert_after), XnotesIcons.plus) { onChoose(false) }
}

internal enum class PdfInsertKind { ANY, BLANK, TEMPLATE }

@Composable
internal fun PdfPagesInsertDialog(
    editor: Editor,
    page: Page,
    before: Boolean,
    kind: PdfInsertKind = PdfInsertKind.ANY,
    onDismiss: () -> Unit,
) {
    var template by remember { mutableStateOf(if (kind == PdfInsertKind.TEMPLATE) null else PageTemplates.NONE) }
    val title = if (before) R.string.pdf_pages_insert_before else R.string.pdf_pages_insert_after
    SheetDialog(
        title = stringResource(title),
        onDismiss = onDismiss,
        foot = {
            ConfirmButtons(stringResource(R.string.add_page), onDismiss, enabled = template != null) {
                editor.insertPdfSheet(page, before, checkNotNull(template))
                onDismiss()
            }
        },
    ) {
        if (kind != PdfInsertKind.TEMPLATE) {
            PdfPagesChoice(stringResource(R.string.pdf_pages_blank), template == PageTemplates.NONE) {
                template = PageTemplates.NONE
            }
        }
        if (kind != PdfInsertKind.BLANK) {
            for (entry in editor.templateChoices()) {
                PdfPagesChoice(entry.template.name, template == entry.key) { template = entry.key }
            }
        }
    }
}

@Composable
internal fun PdfPagesChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Text(
        label,
        modifier = Modifier.fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        color = (if (selected) palette.accent else palette.text).toComposeColor(),
    )
}
