package com.xnotes.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.Page
import com.xnotes.core.scan.ScanLayout
import com.xnotes.core.scan.ScanPaper
import com.xnotes.core.scan.ScanQuality
import com.xnotes.platform.PdfOcr
import com.xnotes.platform.PdfPageOps
import com.xnotes.platform.ScanCapturePdf
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.io.File
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a finished scan goes: a new PDF in the folder on screen, or new pages in the open PDF. */
internal sealed interface ScanTarget {
    /** Home, New, Scan document: a PDF note under [parent] of [tree]; [onSaved] refreshes the folder, [onOpen] opens the note. */
    class Folder(val tree: String, val parent: String, val onSaved: () -> Unit, val onOpen: (String) -> Unit) : ScanTarget

    /** Open PDF, Insert, Scan pages: the pages go in right after [page]. */
    class IntoPdf(val page: Page) : ScanTarget
}

/**
 * Home, New, Scan document. Nothing is drawn unless [scanning]; Home keeps this composed so the
 * menu item only has to set a flag, as it does for the import picker.
 */
@Composable
internal fun ScanDocumentHost(
    editor: Editor,
    tree: String,
    parent: String,
    scanning: Boolean,
    onClosed: () -> Unit,
    onSaved: () -> Unit,
    onOpen: (String) -> Unit,
) {
    if (scanning) ScanFlow(editor, ScanTarget.Folder(tree, parent, onSaved, onOpen), onClosed)
}

/** Open PDF, Insert, Scan pages (and PDF tools, Scan pages): the scan joins the open PDF after [page]. */
@Composable
internal fun ScanPagesDialog(editor: Editor, page: Page, onDismiss: () -> Unit) {
    ScanFlow(editor, ScanTarget.IntoPdf(page), onDismiss)
}

private enum class ScanPhase { SCANNING, OPTIONS, BUILDING, INSERTING, SAVED, FAILED }

/**
 * The whole scan: the camera or gallery, the page editor, the save options, the PDF being made and,
 * for a new file, the offer to make it searchable. The camera is the system's own through a
 * FileProvider address, so the app asks for no camera permission.
 */
@Composable
private fun ScanFlow(editor: Editor, target: ScanTarget, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val work = remember { ScanWorkspace(context) }
    DisposableEffect(work) { onDispose { work.release() } }

    var phase by remember { mutableStateOf(ScanPhase.SCANNING) }
    var confirmDiscard by remember { mutableStateOf(false) }

    // The shot's file survives the camera app taking over the screen.
    var shotPath by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val path = shotPath
        shotPath = null
        if (path != null) scope.launch { work.addShot(File(path), taken) }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICKS)) { uris ->
        if (uris.isNotEmpty()) scope.launch { work.addUris(uris) }
    }
    val take: () -> Unit = {
        val (file, uri) = work.capture.newShot()
        shotPath = file.path
        try {
            camera.launch(uri)
        } catch (_: ActivityNotFoundException) {
            shotPath = null
            file.delete()
            editor.message = context.getString(R.string.err_no_camera)
        }
    }
    val pick: () -> Unit = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    // What the options sheet sets.
    var name by remember { mutableStateOf(TextFieldValue(ScanLayout.title(System.currentTimeMillis(), ZoneId.systemDefault()))) }
    var paper by remember { mutableStateOf(ScanPaper.A4) }
    var quality by remember { mutableStateOf(ScanQuality.BALANCED) }
    var searchable by remember { mutableStateOf(false) }

    // The PDF being made, and what came of it.
    var progress by remember { mutableStateOf(0 to 0) }
    var pdf by remember { mutableStateOf<File?>(null) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var savedName by remember { mutableStateOf("") }
    var pageCount by remember { mutableStateOf(0) }

    fun leave() {
        pdf?.delete()
        onClose()
    }

    fun make() {
        val draft = work.draft
        if (draft.size == 0) return
        phase = if (target is ScanTarget.Folder) ScanPhase.BUILDING else ScanPhase.INSERTING
        progress = 0 to draft.size
        scope.launch {
            val built = withContext(Dispatchers.IO) {
                runCatching {
                    val file = ScanCapturePdf.scratch(context)
                    val count = ScanCapturePdf.build(draft, paper, quality, file) { done, total -> progress = done to total }
                    file to count
                }.getOrNull()
            }
            if (built == null) {
                phase = ScanPhase.FAILED
                return@launch
            }
            val (file, count) = built
            pageCount = count
            when (target) {
                is ScanTarget.Folder -> {
                    val title = name.text.trim().ifBlank { ScanLayout.title(System.currentTimeMillis(), ZoneId.systemDefault()) }
                    val uri = withContext(Dispatchers.IO) {
                        runCatching { ScanCapturePdf.save(context, target.tree, target.parent, title, file) }.getOrNull()
                    }
                    if (uri == null) {
                        file.delete()
                        phase = ScanPhase.FAILED
                    } else {
                        pdf = file
                        savedUri = uri
                        savedName = title
                        target.onSaved()
                        phase = ScanPhase.SAVED
                    }
                }
                is ScanTarget.IntoPdf -> {
                    val after = editor.pageIndexOf(target.page)
                    val before = editor.pageCount
                    if (after >= 0 && !editor.readOnly) editor.insertPdfAfter(after, Uri.fromFile(file).toString())
                    file.delete()
                    val added = editor.pageCount - before
                    if (added > 0) {
                        editor.message = context.resources.getQuantityString(R.plurals.scan_inserted, added, added)
                        if (searchable) editor.pdfOcrRequested = true
                    }
                    onClose()
                }
            }
        }
    }

    val requestClose = { if (work.draft.size > 0) confirmDiscard = true else leave() }

    if (phase == ScanPhase.SCANNING || phase == ScanPhase.OPTIONS) {
        ScanScreen(
            work,
            title = stringResource(if (target is ScanTarget.Folder) R.string.scan_title else R.string.scan_title_insert),
            actionLabel = stringResource(if (target is ScanTarget.Folder) R.string.scan_save_action else R.string.scan_insert_action),
            onAction = { phase = ScanPhase.OPTIONS },
            onClose = requestClose,
            onTake = take,
            onPick = pick,
        )
    }
    if (phase == ScanPhase.OPTIONS) {
        ScanOptionsDialog(
            insert = target is ScanTarget.IntoPdf,
            name = name, onName = { name = it },
            paper = paper, onPaper = { paper = it },
            quality = quality, onQuality = { quality = it },
            searchable = searchable, onSearchable = { searchable = it },
            onCancel = { phase = ScanPhase.SCANNING },
            onConfirm = ::make,
        )
    }
    if (phase == ScanPhase.BUILDING || phase == ScanPhase.INSERTING) {
        ProgressDialog(
            title = stringResource(R.string.scan_working),
            detail = stringResource(R.string.scan_working_detail, minOf(progress.first + 1, progress.second.coerceAtLeast(1)), progress.second.coerceAtLeast(1)),
            fraction = if (progress.second > 0) progress.first.toFloat() / progress.second else null,
            keepScreenOn = true,
            onCancel = null,
        )
    }
    if (phase == ScanPhase.FAILED) {
        SheetDialog(
            title = stringResource(R.string.scan_failed),
            onDismiss = { phase = ScanPhase.SCANNING },
            foot = { SheetButton(stringResource(R.string.done), Modifier.fillMaxWidth()) { phase = ScanPhase.SCANNING } },
        )
    }
    if (phase == ScanPhase.SAVED) {
        val file = pdf
        val uri = savedUri
        if (file != null && uri != null) {
            ScanSavedDialog(
                name = savedName, pages = pageCount, pdf = file,
                onDone = ::leave,
                onOpen = { target.let { if (it is ScanTarget.Folder) it.onOpen(uri.toString()) }; leave() },
            )
        }
    }
    if (confirmDiscard) {
        SheetDialog(
            title = stringResource(R.string.scan_discard_title),
            text = stringResource(R.string.scan_discard_text),
            onDismiss = { confirmDiscard = false },
            foot = {
                DialogButtons {
                    DialogButton(stringResource(R.string.scan_keep_editing)) { confirmDiscard = false }
                    DialogButton(stringResource(R.string.discard), ButtonKind.DESTROY) { confirmDiscard = false; leave() }
                }
            },
        )
    }
}

/** The save sheet: name (for a new file), paper, and how small the file should be. */
@Composable
private fun ScanOptionsDialog(
    insert: Boolean,
    name: TextFieldValue, onName: (TextFieldValue) -> Unit,
    paper: ScanPaper, onPaper: (ScanPaper) -> Unit,
    quality: ScanQuality, onQuality: (ScanQuality) -> Unit,
    searchable: Boolean, onSearchable: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    SheetDialog(
        title = stringResource(if (insert) R.string.scan_insert_title else R.string.scan_save_title),
        onDismiss = onCancel,
        foot = {
            ConfirmButtons(
                stringResource(if (insert) R.string.scan_insert_action else R.string.scan_save_action),
                onCancel,
                onConfirm = onConfirm,
            )
        },
    ) {
        if (!insert) DialogField(name, onName, label = stringResource(R.string.scan_name), autoFocus = false)
        ScanOptionLabel(stringResource(R.string.scan_paper))
        PdfPagesChoice(stringResource(R.string.scan_paper_a4), paper == ScanPaper.A4) { onPaper(ScanPaper.A4) }
        PdfPagesChoice(stringResource(R.string.scan_paper_letter), paper == ScanPaper.LETTER) { onPaper(ScanPaper.LETTER) }
        ScanOptionLabel(stringResource(R.string.scan_quality))
        PdfPagesChoice(stringResource(R.string.scan_quality_small), quality == ScanQuality.SMALL) { onQuality(ScanQuality.SMALL) }
        PdfPagesChoice(stringResource(R.string.scan_quality_balanced), quality == ScanQuality.BALANCED) { onQuality(ScanQuality.BALANCED) }
        PdfPagesChoice(stringResource(R.string.scan_quality_high), quality == ScanQuality.HIGH) { onQuality(ScanQuality.HIGH) }
        val context = LocalContext.current
        val ocrReady = remember(context) { PdfOcr(context.applicationContext).available() }
        // Without the recognition models the switch could only fail, so it is not offered.
        if (insert && ocrReady) {
            ScanOptionLabel("")
            PdfPagesChoice(stringResource(R.string.scan_insert_searchable), searchable) { onSearchable(!searchable) }
        }
    }
}

@Composable
private fun ScanOptionLabel(text: String) {
    if (text.isEmpty()) return
    Text(
        text,
        Modifier.padding(start = 12.dp, top = 4.dp),
        color = LocalPalette.current.textDim.toComposeColor(),
        fontSize = 12.sp,
    )
}

private enum class SearchPhase { IDLE, BUSY, DONE, FAILED }

/**
 * A scan that is saved: Open it, or first Make searchable, which reads the words with the OCR
 * engine and keeps them beside the app's files keyed by the PDF's content, so they are found when
 * the note is opened and by search. The engine is optional.
 */
@Composable
private fun ScanSavedDialog(name: String, pages: Int, pdf: File, onDone: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ocr = remember(context) { PdfOcr(context.applicationContext) }
    val available = remember(ocr) { ocr.available() }
    var phase by remember { mutableStateOf(SearchPhase.IDLE) }
    var progress by remember { mutableStateOf(0 to 0) }
    var words by remember { mutableStateOf(0) }
    val stop = remember { AtomicBoolean(false) }
    var stopping by remember { mutableStateOf(false) }

    if (phase == SearchPhase.BUSY) {
        ProgressDialog(
            title = stringResource(R.string.scan_make_searchable),
            detail = if (stopping) stringResource(R.string.ocr_stopping)
            else stringResource(R.string.ocr_progress, minOf(progress.first + 1, progress.second.coerceAtLeast(1)), progress.second.coerceAtLeast(1)),
            fraction = if (progress.second > 0) progress.first.toFloat() / progress.second else null,
            keepScreenOn = true,
            dismissOnClickOutside = false,
            onCancel = { stopping = true; stop.set(true) },
        )
        return
    }
    val text = when (phase) {
        SearchPhase.DONE -> if (words == 0) stringResource(R.string.ocr_nothing) else stringResource(R.string.ocr_done, words)
        SearchPhase.FAILED -> stringResource(R.string.ocr_failed)
        else -> pluralStringResource(R.plurals.scan_saved_detail, pages, name, pages)
    }
    SheetDialog(
        title = stringResource(R.string.scan_saved_title),
        text = text,
        onDismiss = onDone,
        foot = {
            if (available && (phase == SearchPhase.IDLE || phase == SearchPhase.FAILED)) {
                SheetButton(stringResource(R.string.scan_make_searchable), Modifier.testTag("scan-searchable")) {
                    stop.set(false)
                    stopping = false
                    progress = 0 to pages
                    phase = SearchPhase.BUSY
                    scope.launch {
                        val read = withContext(Dispatchers.IO) {
                            val job = currentCoroutineContext()
                            runCatching {
                                ocr.run(pdf, PdfPageOps.contentHash(pdf), isCancelled = { stop.get() || !job.isActive }) { done, count ->
                                    progress = done to count
                                }
                            }.getOrNull()
                        }
                        if (read == null) {
                            phase = SearchPhase.FAILED
                        } else {
                            words = read.sumOf { it.size }
                            phase = SearchPhase.DONE
                        }
                    }
                }
            }
            DialogButtons {
                DialogButton(stringResource(R.string.done), onClick = onDone)
                DialogButton(stringResource(R.string.scan_open), ButtonKind.CONFIRM, onClick = onOpen)
            }
        },
    ) {
        if (!available) {
            Text(stringResource(R.string.pdf_tools_ocr_missing), color = LocalPalette.current.textDim.toComposeColor())
        }
    }
}

private const val MAX_PICKS = 20
