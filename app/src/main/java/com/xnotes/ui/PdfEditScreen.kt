package com.xnotes.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.core.model.Document
import com.xnotes.core.pdf.PdfPageGeometry
import com.xnotes.platform.PdfBlock
import com.xnotes.platform.PdfKit
import com.xnotes.platform.PdfKitException
import com.xnotes.platform.PdfKitLimits
import com.xnotes.platform.PdfOcr
import com.xnotes.platform.PdfPageOps
import com.xnotes.platform.PdfSource
import com.xnotes.platform.PdfTextStyle
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Edits one page of the open PDF note in the PDF itself: tap a paragraph to rewrite it in its own
 * font, or mark areas to redact for good. The Rust engine ([PdfKit]) holds the edits until Done
 * writes them over the note's PDF, so Cancel leaves the note as it was.
 */
@Composable
internal fun PdfEditScreen(editor: Editor) {
    val target = editor.pdfEditPage?.let { editor.pdfEditTarget(it) } ?: return
    val document = editor.state.document
    val model = remember(document, target, editor.pdfEditStartsInRedact) {
        PdfEditModel(document, target.first, target.second).apply { redactMode = editor.pdfEditStartsInRedact }
    }
    val close = { editor.pdfEditPage = null }
    Dialog(
        onDismissRequest = { if (!model.busy) close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        PdfEditContent(editor, model, close)
    }
}

/** A page being edited: the engine session, what it shows, and what is selected or marked. */
private class PdfEditModel(val document: Document, val file: File, val pdfPage: Int) {
    var kit: PdfKit? = null
    var openedRevision: PdfFileStamp? = null
    var blocks by mutableStateOf<List<PdfBlock>>(emptyList())
    var preview by mutableStateOf<Bitmap?>(null)
    var geometry: PdfPageGeometry? = null

    /** The page's size in points as displayed. */
    var pageW by mutableStateOf(1f)
    var pageH by mutableStateOf(1f)

    var busy by mutableStateOf(true)
    var edits by mutableIntStateOf(0)
    var message by mutableStateOf<String?>(null)
    var redactMode by mutableStateOf(false)
    var selected by mutableStateOf<Int?>(null)

    /** Areas marked for redaction, `[x0, y0, x1, y1]` in PDF user space. */
    val marks = mutableStateListOf<DoubleArray>()

    /** The areas each engine edit redacted, empty for a text or font edit, in order: undo takes the last off. */
    val redacted = ArrayList<List<DoubleArray>>()

    /** A font added for this page, drawn into the next rewrite. */
    var fontResource by mutableStateOf<String?>(null)

    /** Reads the paragraphs and draws the page as the engine now has it. Off the main thread. */
    fun refresh(cache: File) {
        val kit = kit ?: return
        blocks = kit.blocks(pdfPage)
        val staged = File.createTempFile("pdfedit", ".pdf", cache)
        try {
            staged.writeBytes(kit.save())
            val source = PdfSource.open(staged)
            try {
                val (w, h) = source.pageSizePoints(pdfPage) ?: return
                val px = (RENDER_WIDTH_PX / w).coerceAtMost(4f)
                val surface = source.renderPage(pdfPage, (w * px).toInt(), (h * px).toInt()) ?: return
                geometry = source.pageGeometry(pdfPage)
                pageW = w
                pageH = h
                preview = surface.bitmap
            } finally {
                source.close()
            }
        } finally {
            staged.delete()
        }
    }

    /** A point in view pixels, where the page is drawn [scale] pixels per point. */
    fun toView(x: Double, y: Double, scale: Float): Offset? =
        geometry?.toDisplay(x, y)?.let { Offset((it.x * scale).toFloat(), (it.y * scale).toFloat()) }

    /** A rectangle of PDF user space, in view pixels. */
    fun rectToView(r: DoubleArray, scale: Float): Rect? {
        val a = toView(r[0], r[1], scale) ?: return null
        val b = toView(r[2], r[3], scale) ?: return null
        return Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    }

    /** A rectangle of view pixels as `[x0, y0, x1, y1]` of PDF user space. */
    fun rectToUser(r: Rect, scale: Float): DoubleArray? {
        val g = geometry ?: return null
        val a = g.toUser((r.left / scale).toDouble(), (r.top / scale).toDouble())
        val b = g.toUser((r.right / scale).toDouble(), (r.bottom / scale).toDouble())
        return doubleArrayOf(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    }

    companion object {
        const val RENDER_WIDTH_PX = 1600f
    }
}

@Composable
private fun PdfEditContent(editor: Editor, model: PdfEditModel, close: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val file = model.file
    val pdfPage = model.pdfPage
    var confirmRedact by remember(model) { mutableStateOf(false) }

    /** Runs work off the main thread, and shows its failure instead of closing the editor. */
    suspend fun runEdit(work: suspend () -> Unit) {
        try {
            withContext(Dispatchers.IO) { work() }
        } catch (e: PdfKitException) {
            model.message = e.message
        } catch (e: IOException) {
            model.message = context.getString(R.string.pdf_edit_save_failed)
        } catch (e: OutOfMemoryError) {
            model.message = context.getString(R.string.pdf_edit_failed, "Out of memory")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // A reply in an unexpected shape, or a font the picker could not read, is shown, never a crash.
            model.message = context.getString(R.string.pdf_edit_failed, e.message ?: e.javaClass.simpleName)
        } finally {
            model.busy = false
        }
    }

    fun launchEdit(work: suspend () -> Unit) {
        if (model.busy) return
        model.busy = true
        scope.launch { runEdit(work) }
    }

    LaunchedEffect(model) {
        try {
            runEdit {
                val revision = PdfFileStamp.of(file)
                model.kit = PdfKit.open(PdfKitLimits.read(file, context))
                if (PdfFileStamp.of(file) != revision) {
                    throw PdfKitException(context.getString(R.string.pdf_edit_changed))
                }
                model.openedRevision = revision
                model.refresh(context.cacheDir)
            }
            awaitCancellation()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { model.kit?.close() }
        }
    }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        launchEdit {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@launchEdit
            model.fontResource = model.kit?.addFont(pdfPage, bytes) ?: return@launchEdit
            model.edits++
            model.redacted.add(emptyList())
            model.message = context.getString(R.string.pdf_edit_font_added, uri.lastPathSegment.orEmpty().substringAfterLast('/'))
        }
    }

    Column(
        Modifier.fillMaxSize().background(palette.panel.toComposeColor()),
    ) {
        TopRow(model, palette, close, onDone = {
            val kit = model.kit
            val revision = model.openedRevision
            if (model.edits == 0 || kit == null || revision == null) return@TopRow close()
            val keys = redactedPageKeys(model.document, pdfPage)
            launchEdit {
                val bytes = kit.save()
                currentCoroutineContext().ensureActive()
                if (PdfFileStamp.of(file) != revision) {
                    throw PdfKitException(context.getString(R.string.pdf_edit_changed))
                }
                if (kit.needsFullSave()) {
                    // The marks, comments and boxes over the redacted areas go with the text, and so
                    // do the words OCR read from the file before.
                    val areas = editor.redactedDisplayAreas(keys, model.redacted.flatten())
                    val oldKey = runCatching { PdfPageOps.contentHash(file) }.getOrNull()
                    val redacted = File.createTempFile("redacted-", ".pdf", file.parentFile)
                    var adopted = false
                    try {
                        redacted.writeBytes(bytes)
                        withContext(Dispatchers.Main) {
                            val doc = model.document
                            if (editor.state.document !== doc || doc.pdfFile != file || PdfFileStamp.of(file) != revision) {
                                throw PdfKitException(context.getString(R.string.pdf_edit_changed))
                            }
                            editor.scrubRedacted(doc, areas)
                            adopted = editor.adoptRedactedPdf(doc, file, revision, redacted)
                            if (!adopted) throw PdfKitException(context.getString(R.string.pdf_edit_changed))
                            close()
                        }
                    } finally {
                        if (!adopted) redacted.delete()
                    }
                    oldKey?.let { runCatching { PdfOcr(context.applicationContext).forget(it) } }
                    return@launchEdit
                }
                // A text edit is one undo step, kept as copies of the PDF before and after it.
                val step = synchronized(PdfFileWrites.lock) {
                    if (editor.state.document.pdfFile != file || PdfFileStamp.of(file) != revision) {
                        throw PdfKitException(context.getString(R.string.pdf_edit_changed))
                    }
                    val made = PdfFileWrites.rewriteStep(editor, file, bytes) { f, op -> PdfFileWrites.step(editor, f, {}, op) }
                    if (!PdfFileWrites.replace(file, bytes)) throw IOException("PDF replacement failed")
                    made
                }
                withContext(Dispatchers.Main) {
                    if (editor.state.document.pdfFile == file) {
                        editor.history.push(step)
                        editor.pdfReplaced()
                    }
                    close()
                }
            }
        }, onUndo = {
            launchEdit {
                if (model.kit?.undo() == true) {
                    model.edits--
                    if (model.redacted.isNotEmpty()) model.redacted.removeAt(model.redacted.size - 1)
                    model.fontResource = null
                    model.refresh(context.cacheDir)
                    model.message = null
                }
            }
        })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            PageView(model)
            if (model.busy) {
                Text(
                    stringResource(R.string.pdf_edit_loading),
                    color = palette.textDim.toComposeColor(),
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
        model.message?.let {
            Text(it, color = palette.textDim.toComposeColor(), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        if (model.redactMode) {
            RedactPanel(model, palette, onApply = { confirmRedact = true })
        } else {
            TextPanel(model, palette, onApply = { index, text, style ->
                launchEdit {
                    val kit = model.kit ?: return@launchEdit
                    val substituted = kit.edit(pdfPage, index, text, style)
                    model.edits++
                    model.redacted.add(emptyList())
                    model.message = substituted?.let { context.getString(R.string.pdf_edit_substituted, it) }
                    model.refresh(context.cacheDir)
                }
            }, onAddFont = { fontPicker.launch(arrayOf("*/*")) })
        }
    }

    if (confirmRedact) {
        SheetDialog(
            title = stringResource(R.string.pdf_edit_redact_confirm_title),
            text = stringResource(R.string.pdf_edit_redact_confirm_text),
            onDismiss = { confirmRedact = false },
            foot = {
                ConfirmButtons(stringResource(R.string.pdf_edit_redact_confirm), { confirmRedact = false }, kind = ButtonKind.DESTROY) {
                    confirmRedact = false
                    val marks = model.marks.toList()
                    launchEdit {
                        val kit = model.kit ?: return@launchEdit
                        val report = kit.redact(pdfPage, marks)
                        model.marks.clear()
                        model.edits++
                        model.redacted.add(marks)
                        model.message = context.getString(R.string.pdf_edit_redacted, report.glyphs, report.images, report.paths)
                        model.refresh(context.cacheDir)
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopRow(model: PdfEditModel, palette: com.xnotes.ui.theme.Palette, onCancel: () -> Unit, onDone: () -> Unit, onUndo: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(
            stringResource(R.string.pdf_edit_title),
            color = palette.text.toComposeColor(),
            fontSize = 16.sp,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            textAlign = TextAlign.Center,
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Chip(stringResource(R.string.cancel), false, palette, enabled = !model.busy) { onCancel() }
            Chip(stringResource(R.string.pdf_edit_text_mode), !model.redactMode, palette, enabled = !model.busy) { model.redactMode = false }
            Chip(stringResource(R.string.pdf_edit_redact_mode), model.redactMode, palette, enabled = !model.busy) { model.redactMode = true }
            Chip(stringResource(R.string.pdf_edit_undo), false, palette, enabled = !model.busy && model.edits > 0) { onUndo() }
            Chip(stringResource(R.string.pdf_edit_done), true, palette, enabled = !model.busy) { onDone() }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, palette: com.xnotes.ui.theme.Palette, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        text,
        color = if (selected) palette.text.toComposeColor() else palette.textDim.toComposeColor(),
        fontSize = 14.sp,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) palette.accent.toComposeColor().copy(alpha = 0.25f) else palette.surface.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** The page drawn to fit, with its paragraphs outlined and, in redact mode, the marked areas. */
@Composable
private fun PageView(model: PdfEditModel) {
    val bitmap = model.preview ?: return
    val palette = LocalPalette.current
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val scale = minOf(maxW / model.pageW, maxH / model.pageH)
        val width = model.pageW * scale
        val height = model.pageH * scale
        val widthDp = with(density) { width.toDp() }
        val heightDp = with(density) { height.toDp() }
        var drag by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
        val accent = palette.accent.toComposeColor()
        Box(Modifier.size(widthDp, heightDp)) {
            Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(model.busy, model.blocks, scale) {
                        if (!model.busy) detectTapGestures { at ->
                            model.selected = model.blocks.firstOrNull { b ->
                                model.rectToView(b.rect, scale)?.contains(at) == true
                            }?.index
                        }
                    }
                    .pointerInput(model.busy, model.redactMode, scale) {
                        if (!model.busy && model.redactMode) {
                            detectDragGestures(
                                onDragStart = { drag = it to it },
                                onDrag = { change, _ -> drag = drag?.let { it.first to change.position } },
                                onDragEnd = {
                                    drag?.let { (a, b) ->
                                        val r = Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
                                        if (r.width > 6f && r.height > 6f) model.rectToUser(r, scale)?.let { model.marks.add(it) }
                                    }
                                    drag = null
                                },
                                onDragCancel = { drag = null },
                            )
                        }
                    },
            ) {
                for (b in model.blocks) {
                    val on = b.index == model.selected
                    if (!model.redactMode || on) {
                        val r = model.rectToView(b.rect, scale) ?: continue
                        drawRect(
                            if (on) accent else accent.copy(alpha = 0.35f),
                            topLeft = r.topLeft, size = r.size,
                            style = Stroke(width = if (on) 3f else 1.5f),
                        )
                    }
                }
                for (m in model.marks) {
                    val r = model.rectToView(m, scale) ?: continue
                    drawRect(Color.Black.copy(alpha = 0.55f), topLeft = r.topLeft, size = r.size)
                    drawRect(Color.Red, topLeft = r.topLeft, size = r.size, style = Stroke(width = 2f))
                }
                drag?.let { (a, b) ->
                    drawRect(
                        Color.Red.copy(alpha = 0.3f),
                        topLeft = Offset(minOf(a.x, b.x), minOf(a.y, b.y)),
                        size = Size(kotlin.math.abs(a.x - b.x), kotlin.math.abs(a.y - b.y)),
                    )
                }
            }
        }
    }
}

/** The panel for the selected paragraph: its text, size and weight, and Add font. */
@Composable
private fun TextPanel(
    model: PdfEditModel,
    palette: com.xnotes.ui.theme.Palette,
    onApply: (Int, String, PdfTextStyle) -> Unit,
    onAddFont: () -> Unit,
) {
    val block = model.blocks.firstOrNull { it.index == model.selected }
    if (block == null) {
        Text(
            stringResource(R.string.pdf_edit_tap_hint),
            color = palette.textDim.toComposeColor(),
            modifier = Modifier.padding(16.dp),
        )
        return
    }
    // A fresh draft for each paragraph picked.
    var draft by remember(block.index, block.text) { mutableStateOf(block.text) }
    var size by remember(block.index) { mutableStateOf(block.size) }
    var bold by remember(block.index) { mutableStateOf(block.bold) }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DialogField(draft, { draft = it }, label = stringResource(R.string.pdf_edit_text_label), lines = 4)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.pdf_edit_size), color = palette.textDim.toComposeColor())
            Chip("−", false, palette) { size = (size - 1).coerceAtLeast(4.0) }
            Text("%.0f".format(size), color = palette.text.toComposeColor())
            Chip("+", false, palette) { size += 1 }
            Chip(stringResource(R.string.pdf_edit_bold), bold, palette) { bold = !bold }
            Chip(stringResource(R.string.pdf_edit_add_font), model.fontResource != null, palette, enabled = !model.busy) { onAddFont() }
            Box(Modifier.weight(1f))
            Chip(stringResource(R.string.pdf_edit_apply), true, palette, enabled = !model.busy) {
                val style = PdfTextStyle(
                    size = size.takeIf { it != block.size },
                    bold = bold.takeIf { it != block.bold },
                    font = model.fontResource,
                )
                onApply(block.index, draft, style)
            }
        }
    }
}

/** The redact panel: mark the selected paragraph, mark every paragraph containing some text, apply, or clear. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RedactPanel(model: PdfEditModel, palette: com.xnotes.ui.theme.Palette, onApply: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.pdf_edit_redact_hint), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
        DialogField(query, { query = it }, label = stringResource(R.string.pdf_edit_find_label))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(stringResource(R.string.pdf_edit_mark_matches), false, palette, enabled = !model.busy && query.isNotBlank()) {
                val hits = model.blocks.filter { it.text.contains(query, ignoreCase = true) }
                hits.forEach { model.marks.add(inflated(it.rect)) }
                model.message = if (hits.isEmpty()) null else context.getString(R.string.pdf_edit_find_marked, hits.size)
            }
            Chip(stringResource(R.string.pdf_edit_mark_paragraph), false, palette, enabled = !model.busy && model.selected != null) {
                model.blocks.firstOrNull { it.index == model.selected }?.let { model.marks.add(inflated(it.rect)) }
            }
            Chip(stringResource(R.string.pdf_edit_clear_marks), false, palette, enabled = !model.busy && model.marks.isNotEmpty()) { model.marks.clear() }
            if (model.marks.isNotEmpty()) {
                Chip(stringResource(R.string.pdf_edit_apply_redactions, model.marks.size), true, palette, enabled = !model.busy) { onApply() }
            }
        }
    }
}

/** A paragraph's box grown a little, so no edge of a letter is left outside the mark. */
private fun inflated(r: DoubleArray): DoubleArray = doubleArrayOf(r[0] - 2, r[1] - 2, r[2] + 2, r[3] + 2)
