package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** A quiet icon button for the sheet's top bar, dimmed while it has nothing to do. */
@Composable
internal fun SheetIconButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (enabled) palette.text.toComposeColor() else palette.disabled.toComposeColor(), modifier = Modifier.size(20.dp))
    }
}

/**
 * The sheet's menu: rows and columns around the selected cell, the frozen header row, sorting by
 * the selected column, and the three ways out (Excel, PDF, and a PDF opened for ink and stamps).
 */
@Composable
internal fun SheetOptionsMenu(
    frozen: Boolean,
    onInsertRow: (after: Boolean) -> Unit,
    onDeleteRow: () -> Unit,
    onInsertColumn: (after: Boolean) -> Unit,
    onDeleteColumn: () -> Unit,
    onFreeze: () -> Unit,
    onFind: () -> Unit,
    onSort: (ascending: Boolean) -> Unit,
    onExportExcel: () -> Unit,
    onExportPdf: () -> Unit,
    onAnnotate: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.sheet_more)
    Box {
        SheetIconButton(XnotesIcons.more, label) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.testTag("sheet-menu")) {
            @Composable
            fun item(text: Int, tag: String, icon: ImageVector? = null, action: () -> Unit) = DropdownMenuItem(
                text = { Text(stringResource(text), fontSize = 15.sp) },
                leadingIcon = if (icon != null) ({ Icon(icon, null, modifier = Modifier.size(20.dp)) }) else null,
                onClick = { open = false; action() },
                modifier = Modifier.testTag(tag),
            )
            item(R.string.sheet_row_above, "sheet-row-above") { onInsertRow(false) }
            item(R.string.sheet_row_below, "sheet-row-below") { onInsertRow(true) }
            item(R.string.sheet_row_delete, "sheet-row-delete", XnotesIcons.trash) { onDeleteRow() }
            HorizontalDivider()
            item(R.string.sheet_column_left, "sheet-column-left") { onInsertColumn(false) }
            item(R.string.sheet_column_right, "sheet-column-right") { onInsertColumn(true) }
            item(R.string.sheet_column_delete, "sheet-column-delete", XnotesIcons.trash) { onDeleteColumn() }
            HorizontalDivider()
            item(R.string.sheet_find_title, "sheet-find", XnotesIcons.search) { onFind() }
            HorizontalDivider()
            item(if (frozen) R.string.sheet_unfreeze_row else R.string.sheet_freeze_row, "sheet-freeze") { onFreeze() }
            item(R.string.sheet_sort_ascending, "sheet-sort-ascending", XnotesIcons.sort) { onSort(true) }
            item(R.string.sheet_sort_descending, "sheet-sort-descending", XnotesIcons.sort) { onSort(false) }
            HorizontalDivider()
            item(R.string.sheet_export_excel, "sheet-export-excel", XnotesIcons.share) { onExportExcel() }
            item(R.string.sheet_export_pdf, "sheet-export-pdf", XnotesIcons.pdfFile) { onExportPdf() }
            item(R.string.sheet_annotate_pdf, "sheet-annotate-pdf", XnotesIcons.pdf) { onAnnotate() }
        }
    }
}

/** One tab for each sheet of a workbook, along the bottom; hidden when there is only one. */
@Composable
internal fun SheetTabs(names: List<String>, current: Int, onPick: (Int) -> Unit) {
    if (names.size < 2) return
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()
    Row(
        Modifier.fillMaxWidth().background(palette.surfaceHi.toComposeColor()).navigationBarsPadding()
            .horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp).testTag("sheet-tabs"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((index, name) in names.withIndex()) {
            val active = index == current
            Text(
                name,
                color = if (active) palette.onAccent.toComposeColor() else palette.text.toComposeColor(),
                fontSize = 14.sp,
                maxLines = 1,
                modifier = Modifier.clip(CircleShape)
                    .then(if (active) Modifier.background(accent) else Modifier.border(1.dp, palette.border.toComposeColor(), CircleShape))
                    .clickable(role = Role.Tab) { onPick(index) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
                    .testTag("sheet-tab-$index"),
            )
        }
    }
}
