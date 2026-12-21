package com.xnotes.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.SheetAxis
import com.xnotes.core.sheet.SheetBook
import com.xnotes.core.sheet.SheetMatch
import com.xnotes.platform.OfficeFiles
import com.xnotes.platform.OfficeFormat
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A spreadsheet note, full screen: the grid, a formula bar for the selected cell, undo/redo, a
 * menu of row, column, sort and export commands, and a tab for each sheet of a workbook.
 * Edits are saved when the sheet is closed and after each change settles, so closing never loses work.
 * [onOpenFile] opens another file (the PDF made by Annotate as PDF) the way the explorer does.
 */
@Composable
internal fun SheetScreen(editor: Editor, onOpenFile: (String) -> Unit = {}) {
    val uri = editor.sheetOpen ?: return
    val hit = editor.sheetSearchHit?.takeIf { it.uri == uri.toString() }
    val close = { editor.sheetOpen = null; editor.sheetSearchHit = null }
    val dismiss = remember(uri, hit) { mutableStateOf(close) }
    Dialog(
        onDismissRequest = { dismiss.value() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        key(uri, hit) { SheetContent(editor, uri, hit?.location?.page ?: 0, hit?.location?.cell, close, onOpenFile) { dismiss.value = it } }
    }
}

private class LoadedSheet(val book: SheetBook, val sealed: Boolean, val title: String)

private data class SheetFindJump(val match: SheetMatch, val step: Int)

@Composable
private fun SheetContent(editor: Editor, uri: Uri, sheet: Int, cell: CellAddress?, close: () -> Unit, onOpenFile: (String) -> Unit, onDismiss: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val files = remember { OfficeFiles(context) }
    val untitled = stringResource(R.string.ux_sheet_untitled)
    val scope = rememberCoroutineScope()
    val heldSession = remember(uri) { mutableStateOf<SheetSession?>(null) }
    val discarded = remember(uri) { mutableStateOf(false) }
    // Sheets are outside OpenTabs. Keep sync away until the last pending draft is saved.
    DisposableEffect(uri) {
        com.xnotes.platform.sync.SavingFiles.begin(uri.toString())
        onDispose {
            val session = heldSession.value
            if (session == null || discarded.value) {
                com.xnotes.platform.sync.SavingFiles.end(uri.toString())
            } else {
                editor.autosaveScope.launch(NonCancellable) {
                    try {
                        runCatching { session.commitDraft(); session.save() }
                    } finally {
                        com.xnotes.platform.sync.SavingFiles.end(uri.toString())
                    }
                }
            }
        }
    }
    val loaded by produceState<Result<LoadedSheet>?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val (book, sealed) = files.readSheet(uri)
                LoadedSheet(book, sealed, files.name(uri)?.substringBeforeLast('.').orEmpty().ifBlank { untitled })
            }
        }
    }
    val pair = loaded?.getOrNull()
    Column(Modifier.fillMaxSize().background(palette.bg.toComposeColor()).statusBarsPadding().testTag("sheet-screen")) {
        if (pair == null) {
            Text(stringResource(if (loaded == null) R.string.loading else R.string.sheet_open_failed),
                color = palette.text.toComposeColor(), modifier = Modifier.padding(16.dp))
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
                SheetButton(stringResource(R.string.sheet_close), onClick = close)
            }
            return@Column
        }
        val session = remember(pair) { SheetSession(files, uri, pair.book, pair.sealed) }
        SideEffect { heldSession.value = session }
        var tab by remember { mutableIntStateOf(sheet.coerceIn(pair.book.sheets.indices)) }
        var busy by remember { mutableStateOf(false) }
        var finding by remember { mutableStateOf(false) }
        var jump by remember { mutableStateOf<SheetFindJump?>(null) }
        var saveFailed by remember { mutableStateOf(false) }
        suspend fun save(): Boolean = try {
            session.save()
            saveFailed = false
            true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            saveFailed = true
            false
        }
        // Save shortly after edits settle.
        LaunchedEffect(session.revision) {
            kotlinx.coroutines.delay(800)
            save()
        }
        // Edits not yet saved, a cell still being typed included, survive the sheet being closed from
        // outside (a search hit opening another sheet, the vault locking) and the app leaving the screen.
        // The editor's scope outlives this screen; only Discard lets them go.
        val keep: () -> Unit = {
            if (!discarded.value) editor.autosaveScope.launch(NonCancellable) {
                runCatching { session.commitDraft(); session.save() }
            }
        }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { keep() }
        val closeAndSave: () -> Unit = {
            if (!busy) {
                busy = true
                scope.launch {
                    try {
                        session.commitDraft()
                        if (save()) close()
                    } finally {
                        busy = false
                    }
                }
            }
        }
        SideEffect { onDismiss(closeAndSave) }
        if (saveFailed) SheetDialog(
            title = stringResource(R.string.sheet_save_failed),
            text = stringResource(R.string.sheet_keep_open),
            onDismiss = { saveFailed = false },
            foot = {
                DialogButtons {
                    DialogButton(stringResource(R.string.discard), onClick = { discarded.value = true; close() })
                    DialogButton(stringResource(R.string.sheet_keep_editing), ButtonKind.CONFIRM) { saveFailed = false }
                }
            },
        )
        key(tab) {
            SheetSurface(
                session = session,
                index = tab,
                initial = cell.takeIf { tab == sheet && jump == null },
                jump = jump?.takeIf { it.match.sheet == tab },
                onFind = { scope.launch { session.commitDraft(); finding = true } },
                title = pair.title,
                commands = SheetCommands(
                    close = closeAndSave,
                    run = { work -> scope.launch {
                        busy = true
                        try { session.commitDraft(); work() } finally { busy = false }
                    } },
                    exportExcel = { dest -> session.export(dest, tab, OfficeFormat.XLSX) },
                    exportPdf = { dest -> session.exportPdf(dest) },
                    annotate = {
                        session.save()
                        val tree = checkNotNull(editor.browseRoot)
                        val parent = checkNotNull(editor.markdownNotes.parentId(uri.toString(), Uri.parse(tree)))
                        val made = session.createPdf(tree, parent, pair.title)
                        onOpenFile(made.toString())
                        close()
                    },
                    say = { editor.message = it },
                ),
                tabs = { SheetTabs(session.names, tab) { next -> scope.launch { session.commitDraft(); jump = null; tab = next } } },
            )
        }
        if (finding) SheetFindDialog(
            session = session,
            index = tab,
            onJump = { match ->
                jump = SheetFindJump(match, (jump?.step ?: 0) + 1)
                tab = match.sheet
            },
            onClose = { finding = false },
            onSave = { save() },
        )
        if (busy) ProgressDialog(
            title = stringResource(R.string.sheet_working),
            detail = pair.title,
            onCancel = null,
        )
    }
}

/** What the sheet's menu can ask of its screen: leaving, and the exports that need a file or the explorer. */
private class SheetCommands(
    val close: () -> Unit,
    val run: (suspend () -> Unit) -> Unit,
    val exportExcel: suspend (Uri) -> Unit,
    val exportPdf: suspend (Uri) -> Unit,
    val annotate: suspend () -> Unit,
    val say: (String) -> Unit,
)

@Composable
private fun ColumnScope.SheetSurface(
    session: SheetSession,
    index: Int,
    initial: CellAddress?,
    jump: SheetFindJump?,
    onFind: () -> Unit,
    title: String,
    commands: SheetCommands,
    tabs: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(initial ?: CellAddress(0, 0)) }
    var camera by remember { mutableStateOf(SheetCamera()) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var fillTarget by remember { mutableStateOf<CellAddress?>(null) }
    var resizing by remember { mutableStateOf<SheetResize?>(null) }
    var draft by remember { mutableStateOf("") }
    val formulaFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current.density
    val frozen = session.frozen.getOrElse(index) { 0 }
    val view = remember(session.widths, camera, size, density, frozen) {
        SheetViewport(SheetColumns(session.widths[index]), camera, size, density, frozen)
    }
    val rows = view.rows
    val pinned = view.frozenRows
    val columns = view.visibleColumns
    val cells by produceState<Map<CellAddress, SheetDisplayCell>>(emptyMap(), session.revision, rows, pinned, columns, selected) {
        value = session.display(index, rows, columns, selected) + session.display(index, pinned, columns, selected)
    }
    // The bar always shows what the selected cell holds, read from the sheet rather than from what happens to be drawn.
    LaunchedEffect(selected, session.revision) {
        val address = selected
        val value = session.input(index, address)
        if (address == selected && !session.editing(index, address)) draft = value
    }
    LaunchedEffect(initial, size) { if (initial != null && size != IntSize.Zero) camera = view.jump(initial) }
    var lastJump by remember { mutableStateOf<SheetFindJump?>(null) }
    LaunchedEffect(jump, size) {
        if (jump != null && size != IntSize.Zero && lastJump != jump) {
            selected = jump.match.address
            camera = view.jump(jump.match.address)
            lastJump = jump
        }
    }
    val exportExcel = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(OfficeFormat.XLSX.mime)) { dest ->
        if (dest != null) commands.run {
            val ok = runCatching { commands.exportExcel(dest) }.isSuccess
            commands.say(context.getString(if (ok) R.string.sheet_exported_excel else R.string.sheet_export_failed))
        }
    }
    val exportPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { dest ->
        if (dest != null) commands.run {
            val ok = runCatching { commands.exportPdf(dest) }.isSuccess
            commands.say(context.getString(if (ok) R.string.sheet_exported_pdf else R.string.sheet_export_failed))
        }
    }

    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(selected.toString(), color = palette.textDim.toComposeColor(), modifier = Modifier.padding(end = 8.dp).testTag("sheet-cell-name"))
        Box(Modifier.weight(1f).focusRequester(formulaFocus).testTag("sheet-formula-bar")) {
            key(selected, session.revision) {
                DialogField(draft, { draft = it; session.draft(index, selected, it) }, placeholder = stringResource(R.string.sheet_formula_hint),
                    onDone = { scope.launch { session.commitDraft() } })
            }
        }
        SheetIconButton(XnotesIcons.undo, stringResource(R.string.sheet_undo), session.canUndo) { scope.launch { session.commitDraft(); session.undo() } }
        SheetIconButton(XnotesIcons.redo, stringResource(R.string.sheet_redo), session.canRedo) { scope.launch { session.commitDraft(); session.redo() } }
        SheetOptionsMenu(
            frozen = frozen > 0,
            onFind = onFind,
            onInsertRow = { after -> scope.launch { session.commitDraft(); session.insertLine(index, SheetAxis.ROW, selected.row, after) } },
            onDeleteRow = { scope.launch { session.commitDraft(); session.deleteLine(index, SheetAxis.ROW, selected.row) } },
            onInsertColumn = { after -> scope.launch { session.commitDraft(); session.insertLine(index, SheetAxis.COLUMN, selected.column, after) } },
            onDeleteColumn = { scope.launch { session.commitDraft(); session.deleteLine(index, SheetAxis.COLUMN, selected.column) } },
            onFreeze = { scope.launch { session.commitDraft(); session.freeze(index, if (frozen > 0) 0 else 1) } },
            onSort = { ascending -> scope.launch { session.commitDraft(); session.sortColumn(index, selected.column, ascending) } },
            onExportExcel = { exportExcel.launch("$title.xlsx") },
            onExportPdf = { exportPdf.launch("$title.pdf") },
            onAnnotate = {
                commands.run {
                    runCatching { commands.annotate() }.onFailure { commands.say(context.getString(R.string.sheet_annotate_failed)) }
                }
            },
        )
        SheetButton(stringResource(R.string.sheet_close), onClick = commands.close)
    }
    SheetGrid(
        view = view,
        cells = cells,
        selected = selected,
        fillTarget = fillTarget,
        resizing = resizing,
        onCamera = { camera = it },
        onSelect = { next -> scope.launch { session.commitDraft(); selected = next } },
        onEdit = { formulaFocus.requestFocus(); keyboard?.show() },
        onFillPreview = { fillTarget = it },
        onFill = { target -> fillTarget = null; scope.launch {
            session.commitDraft()
            try { session.fill(index, selected, target) } catch (_: IllegalArgumentException) {
                commands.say(context.getString(R.string.sheet_fill_too_large))
            }
        } },
        onResizePreview = { resizing = it },
        onResize = { r -> resizing = null; scope.launch { session.commitDraft(); session.resize(index, r.column, r.width) } },
        modifier = Modifier.weight(1f).fillMaxWidth().onSizeChanged { size = it },
    )
    tabs()
}
