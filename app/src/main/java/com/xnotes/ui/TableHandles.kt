package com.xnotes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatAlignLeft
import androidx.compose.material.icons.filled.FormatAlignRight
import androidx.compose.material.icons.filled.FormatAlignJustify
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.text.FlowTable
import com.xnotes.core.text.ParaAlign
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import androidx.compose.ui.Modifier

/** Append controls for the table under the caret. The structure editor has the full set of grips. */
@Composable
internal fun TableAppendHandles(editor: Editor, table: FlowTable) {
    val frags = editor.tableFrags(table)
    val density = LocalDensity.current
    val gap = with(density) { 16.dp.toPx() }
    val viewport = editor.viewportSize()
    for ((index, frag) in frags) {
        val rect = editor.pageRectToViewport(index, frag.rect) ?: continue
        if (rect.bottom < 0 || rect.top > viewport.y || rect.right < 0 || rect.left > viewport.x) continue
        PlusButton(rect.right.toFloat() + gap, rect.center.y.toFloat(), R.string.md_add_column) {
            editor.tableInsertCol(table, frag.colXs.lastIndex)
        }
        if (frag === frags.last().second) {
            PlusButton(rect.center.x.toFloat(), rect.bottom.toFloat() + gap, R.string.md_add_row) {
                editor.tableInsertRow(table, frag.rows.last().row + 1)
            }
        }
    }
}

/** Cycle the whole column through the text bar's alignments. */
@Composable
internal fun ColumnAlignment(
    editor: Editor, table: FlowTable, col: Int, x: Float, y: Float,
) {
    val align = editor.tableColumnAlignment(table, col)
    val glyph = when (align) {
        ParaAlign.LEFT -> Icons.Filled.FormatAlignLeft
        ParaAlign.CENTER -> Icons.Filled.FormatAlignCenter
        ParaAlign.RIGHT -> Icons.Filled.FormatAlignRight
        ParaAlign.JUSTIFY -> Icons.Filled.FormatAlignJustify
    }
    val label = stringResource(R.string.md_column_alignment)
    Centered(x, y, 28.dp, 28.dp, Modifier.clickable {
        val choices = ParaAlign.entries
        editor.tableAlignColumn(table, col, choices[(align.ordinal + 1) % choices.size])
    }, tip = label) {
        Icon(glyph, label, tint = LocalPalette.current.accent.toComposeColor(), modifier = Modifier.size(16.dp))
    }
}
