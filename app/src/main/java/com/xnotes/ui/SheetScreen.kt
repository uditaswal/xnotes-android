package com.xnotes.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.SheetBook
import com.xnotes.platform.OfficeFiles
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A spreadsheet note, full screen: the grid, a formula bar for the selected cell, and undo/redo.
 * Edits are saved when the sheet is closed and after each change settles, so closing never loses work.
 */
@Composable
internal fun SheetScreen(editor: Editor) {
    val uri = editor.sheetOpen ?: return
    val hit = editor.sheetSearchHit?.takeIf { it.uri == uri.toString() }
    val close = { editor.sheetOpen = null; editor.sheetSearchHit = null }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        key(uri, hit) { SheetContent(uri, hit?.location?.page ?: 0, hit?.location?.cell, close) }
    }
}

@Composable
private fun SheetContent(uri: Uri, sheet: Int, cell: CellAddress?, close: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val files = remember { OfficeFiles(context) }
    val scope = rememberCoroutineScope()
    val loaded by produceState<Pair<SheetBook, Boolean>?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { files.readSheet(uri) to false }.getOrNull()
        }
    }
    val pair = loaded
    Column(Modifier.fillMaxSize().background(palette.bg.toComposeColor()).statusBarsPadding()) {
        if (pair == null) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text(stringResource(R.string.sheet_close)) }
            }
            return@Column
        }
        val session = remember(pair) { SheetSession(files, uri, pair.first, pair.second) }
        val index = sheet.coerceIn(pair.first.sheets.indices)
        var selected by remember { mutableStateOf(cell ?: CellAddress(0, 0)) }
        var camera by remember { mutableStateOf(SheetCamera()) }
        var size by remember { mutableStateOf(IntSize.Zero) }
        var fillTarget by remember { mutableStateOf<CellAddress?>(null) }
        var resizing by remember { mutableStateOf<SheetResize?>(null) }
        var draft by remember { mutableStateOf("") }
        val density = LocalDensity.current.density
        val view = remember(session.widths, camera, size, density) {
            SheetViewport(SheetColumns(session.widths[index]), camera, size, density)
        }
        val rows = view.rows
        val columns = view.visibleColumns
        val cells by produceState(emptyMap(), session.revision, rows, columns, selected) {
            value = session.display(index, rows, columns, selected)
        }
        LaunchedEffect(selected, session.revision, cells[selected]) { draft = cells[selected]?.content?.inputText().orEmpty() }
        LaunchedEffect(cell, size) { if (cell != null && size != IntSize.Zero) camera = view.jump(cell) }
        // Save shortly after edits settle.
        LaunchedEffect(session.revision) {
            kotlinx.coroutines.delay(800)
            session.save()
        }
        val closeAndSave: () -> Unit = { scope.launch { session.save(); close() } }

        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(selected.toString(), color = palette.textDim.toComposeColor(), modifier = Modifier.padding(end = 8.dp))
            Box(Modifier.weight(1f)) {
                DialogField(draft, { draft = it }, placeholder = stringResource(R.string.sheet_formula_hint),
                    onDone = { scope.launch { session.entry(index, selected, draft) } })
            }
            TextButton(onClick = { scope.launch { session.undo() } }, enabled = session.canUndo) { Text(stringResource(R.string.undo)) }
            TextButton(onClick = { scope.launch { session.redo() } }, enabled = session.canRedo) { Text(stringResource(R.string.redo)) }
            TextButton(onClick = closeAndSave) { Text(stringResource(R.string.sheet_close)) }
        }
        SheetGrid(
            view = view,
            cells = cells,
            selected = selected,
            fillTarget = fillTarget,
            resizing = resizing,
            onCamera = { camera = it },
            onSelect = { selected = it },
            onEdit = { /* the formula bar holds focus for typing */ },
            onFillPreview = { fillTarget = it },
            onFill = { target -> fillTarget = null; scope.launch { session.fill(index, selected, target) } },
            onResizePreview = { resizing = it },
            onResize = { r -> resizing = null; scope.launch { session.resize(index, r.column, r.width) } },
            modifier = Modifier.weight(1f).fillMaxWidth().onSizeChanged { size = it },
        )
    }
}
