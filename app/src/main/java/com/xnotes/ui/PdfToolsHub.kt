package com.xnotes.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.Page
import com.xnotes.core.pdf.PdfCompressPreset
import com.xnotes.platform.PdfProtection
import com.xnotes.platform.PdfKit
import com.xnotes.platform.PdfOcr
import com.xnotes.ui.glass.glassHere
import com.xnotes.ui.glass.glass
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class PdfTool(@StringRes val label: Int, val icon: ImageVector) {
    EDIT(R.string.pdf_tools_edit_text, XnotesIcons.text),
    REDACT(R.string.pdf_tools_redact, XnotesIcons.eraser),
    OCR(R.string.pdf_tools_ocr, XnotesIcons.textSelect),
    FORMS(R.string.pdf_forms_tile, XnotesIcons.checkboxItem),
    READ(R.string.read_aloud, XnotesIcons.speaker),
    BLANK(R.string.pdf_tools_blank, XnotesIcons.page),
    TEMPLATE(R.string.pdf_tools_template, XnotesIcons.pages),
    IMPORT(R.string.pdf_tools_import, XnotesIcons.importDoc),
    SCAN(R.string.scan_pages_tool, XnotesIcons.camera),
    SPLIT(R.string.pdf_pages_split, XnotesIcons.split),
    ROTATE(R.string.pdf_tools_rotate, XnotesIcons.rotateRight),
    REORDER(R.string.pdf_tools_reorder, XnotesIcons.grip),
    DELETE(R.string.pdf_tools_delete, XnotesIcons.trash),
    SIGNATURE(R.string.pdf_tools_signature, XnotesIcons.edit),
    IMAGE(R.string.pdf_tools_image, XnotesIcons.image),
    STAMP(R.string.pdf_tools_stamp, XnotesIcons.textBox),
    BATES(R.string.pdf_tools_bates, XnotesIcons.listOrdered),
    EXHIBIT(R.string.pdf_pages_exhibit, XnotesIcons.sticker),
    WATERMARK(R.string.pdf_tools_watermark, XnotesIcons.layers),
    HEADER_FOOTER(R.string.pdf_tools_header_footer, XnotesIcons.margins),
    PAGE_NUMBERS(R.string.pdf_tools_page_numbers, XnotesIcons.contents),
    PASSWORD(R.string.pdf_password_protect, XnotesIcons.lock),
    COMPRESS(R.string.pdf_compress_tile, XnotesIcons.zoomOut),
    SAVE_AS(R.string.save_as, XnotesIcons.download),
    EXPORT(R.string.export_pdf, XnotesIcons.pdfFile),
    SUMMARY(R.string.annotation_summary_tile, XnotesIcons.list),
    NOTE_BESIDE(R.string.source_split_tile, XnotesIcons.columns),
}

private val handwrittenTools = setOf(
    PdfTool.SIGNATURE, PdfTool.STAMP, PdfTool.WATERMARK, PdfTool.PAGE_NUMBERS,
    PdfTool.PASSWORD, PdfTool.COMPRESS, PdfTool.SAVE_AS, PdfTool.EXPORT,
)

private val pdfToolGroups = listOf(
    R.string.pdf_tools_edit_group to listOf(PdfTool.EDIT, PdfTool.REDACT, PdfTool.OCR, PdfTool.FORMS, PdfTool.READ),
    R.string.pdf_tools_pages_group to listOf(
        PdfTool.BLANK, PdfTool.TEMPLATE, PdfTool.IMPORT, PdfTool.SCAN, PdfTool.SPLIT,
        PdfTool.ROTATE, PdfTool.REORDER, PdfTool.DELETE,
    ),
    R.string.pdf_tools_mark_group to listOf(PdfTool.SIGNATURE, PdfTool.IMAGE, PdfTool.STAMP, PdfTool.BATES, PdfTool.EXHIBIT,
        PdfTool.WATERMARK, PdfTool.HEADER_FOOTER, PdfTool.PAGE_NUMBERS, PdfTool.SUMMARY, PdfTool.NOTE_BESIDE,
    ),
    R.string.pdf_tools_protect_group to listOf(PdfTool.PASSWORD, PdfTool.COMPRESS, PdfTool.SAVE_AS, PdfTool.EXPORT),
)

internal fun Editor.openPdfToolsEditor(index: Int, redact: Boolean) {
    // Text is edited in place on the page; the full-screen editor is for redaction.
    if (!redact) return startPdfInlineEditing()
    if (!readOnly && PdfKit.available && pdfEditTarget(index) != null) {
        pdfEditStartsInRedact = redact
        pdfEditPage = index
    }
}

@Composable
internal fun PdfToolsButton(editor: Editor) {
    ToolbarIcon(
        XnotesIcons.pdfTools,
        stringResource(if (editor.canUseHandwrittenTools) R.string.handwritten_tools_title else R.string.pdf_tools_title),
        active = editor.pdfToolsDocument === editor.state.document,
        enabled = !editor.readOnly,
    ) {
        editor.pdfToolsDocument = editor.state.document
    }
}

@Composable
internal fun PdfToolsOverlay(
    editor: Editor, onSaveAs: (Editor) -> Unit, onExport: (Editor) -> Unit,
    onSaveEditable: (Editor) -> Unit,
    onExportCopy: (Editor, PdfProtection?, PdfCompressPreset?) -> Unit,
    onInsertPdf: (Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val document = remember(editor, editor.contentVersion) { editor.state.document }
    DisposableEffect(editor, document) {
        onDispose { if (editor.pdfToolsDocument === document) editor.pdfToolsDocument = null }
    }
    val hub = editor.pdfToolsDocument === document
    val closeHub = { editor.pdfToolsDocument = null }
    var detail by remember(editor, document) { mutableStateOf<Pair<PdfTool, Page>?>(null) }
    var pendingImage by remember(editor, document) { mutableStateOf<Page?>(null) }
    var ocrAll by remember(editor, document) { mutableStateOf(false) }
    LaunchedEffect(editor.pdfOcrRequested) {
        if (editor.pdfOcrRequested) {
            editor.pdfOcrRequested = false
            editor.currentPage?.let { ocrAll = true; detail = PdfTool.OCR to it }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val page = pendingImage
        pendingImage = null
        if (page != null && uri != null) scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (editor.state.document !== document) return@launch
            if (bytes == null) editor.message = context.getString(R.string.err_read_image)
            else editor.placePdfImage(page, bytes)
        }
    }
    if (editor.readOnly) return
    if (hub) {
        BackHandler(onBack = closeHub)
        // Compress and Note beside work on a PDF file; a note with PDF pages offers them greyed.
        // Text recognition needs models this build may not carry; a tile that can only say no is left out.
        val canOcr = remember(context) { PdfOcr(context.applicationContext).available() }
        PdfToolsSheet(
            canSplit = editor.pageCount > 1, isPdfFile = editor.openIsPdf,
            handwritten = editor.canUseHandwrittenTools, hasPdf = editor.hasPdf,
            canOcr = canOcr, onDismiss = closeHub,
        ) { tool ->
            val page = editor.currentPage ?: return@PdfToolsSheet
            ocrAll = false
            val index = editor.pageIndexOf(page)
            if (index < 0) return@PdfToolsSheet
            closeHub()
            when (tool) {
                PdfTool.IMPORT -> onInsertPdf(index)
                PdfTool.READ -> ReadAloud.start(editor)
                PdfTool.SAVE_AS -> if (editor.canUseHandwrittenTools) onSaveEditable(editor) else onSaveAs(editor)
                PdfTool.EXPORT -> onExport(editor)
                PdfTool.REORDER -> {
                    editor.sidePanelTab = SidePanelTab.PAGES
                    editor.sidebarVisible = true
                }
                PdfTool.IMAGE -> {
                    pendingImage = page
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                else -> detail = tool to page
            }
        }
    }

    val (tool, page) = detail ?: return
    val dismiss = { detail = null }
    val index = editor.pageIndexOf(page)
    if (index < 0) {
        LaunchedEffect(page) { dismiss() }
        return
    }
    when (tool) {
        PdfTool.EDIT, PdfTool.REDACT -> PdfToolsEditEntry(editor, index, tool == PdfTool.REDACT, dismiss)
        PdfTool.OCR -> PdfToolsOcrDialog(editor, index, ocrAll, dismiss)
        PdfTool.FORMS -> PdfFormsToolsDialog(editor, page, dismiss)
        PdfTool.BLANK -> PdfPagesInsertDialog(editor, page, before = false, kind = PdfInsertKind.BLANK, onDismiss = dismiss)
        PdfTool.TEMPLATE -> PdfPagesInsertDialog(editor, page, before = false, kind = PdfInsertKind.TEMPLATE, onDismiss = dismiss)
        PdfTool.SPLIT -> PdfPagesSplitDialog(editor, onDismiss = dismiss)
        PdfTool.SCAN -> ScanPagesDialog(editor, page, dismiss)
        PdfTool.ROTATE -> PdfToolsRotateDialog(editor, page, dismiss)
        PdfTool.DELETE -> PdfToolsDeleteDialog(editor, page, dismiss)
        PdfTool.SIGNATURE -> SignatureLibraryDialog(editor, page, onDismiss = dismiss)
        PdfTool.STAMP -> PdfPagesStampDialog(editor, page, onDismiss = dismiss)
        PdfTool.BATES -> PdfPagesStampDialog(editor, page, startInBates = true, onDismiss = dismiss)
        PdfTool.EXHIBIT -> PdfPagesExhibitDialog(editor, page, onDismiss = dismiss)
        PdfTool.WATERMARK -> PdfPagesMarksDialog(editor, page, PdfMarkKind.WATERMARK, dismiss)
        PdfTool.HEADER_FOOTER -> PdfPagesMarksDialog(editor, page, PdfMarkKind.HEADER_FOOTER, dismiss)
        PdfTool.PAGE_NUMBERS -> PdfPagesMarksDialog(editor, page, PdfMarkKind.PAGE_NUMBERS, dismiss)
        PdfTool.PASSWORD -> if (editor.canUseHandwrittenTools) {
            HandwrittenProtectDialog(dismiss) { protection -> onExportCopy(editor, protection, null) }
        } else PdfToolsPasswordDialog(editor, dismiss)
        PdfTool.COMPRESS -> if (editor.canUseHandwrittenTools) {
            HandwrittenCompressDialog(dismiss) { preset -> onExportCopy(editor, null, preset) }
        } else PdfCompressDialog(editor, dismiss)
        PdfTool.SUMMARY -> AnnotationSummaryDialog(editor, dismiss)
        PdfTool.NOTE_BESIDE -> SourceSplitDialog(editor, dismiss)
        PdfTool.IMPORT, PdfTool.REORDER, PdfTool.IMAGE, PdfTool.SAVE_AS, PdfTool.EXPORT, PdfTool.READ -> Unit
    }
}

@Composable
private fun PdfToolsSheet(
    canSplit: Boolean, isPdfFile: Boolean, handwritten: Boolean, hasPdf: Boolean,
    canOcr: Boolean, onDismiss: () -> Unit, onChoose: (PdfTool) -> Unit,
) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.large
    val title = stringResource(if (handwritten) R.string.handwritten_tools_title else R.string.pdf_tools_title)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.28f))
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } },
        )
        val sheetHeight = maxHeight * 0.88f
        val sheetWidth = minOf((maxWidth - 24.dp).coerceAtLeast(0.dp), 580.dp)
        val columns = if (sheetWidth >= 475.dp) 3 else 2
        val frame = if (glassHere()) {
            Modifier.glass(shape, sheet = true)
        } else {
            Modifier.background(palette.panel.toComposeColor(), shape)
                .border(1.dp, palette.border.toComposeColor(), shape)
        }
        Column(
            Modifier.navigationBarsPadding().padding(bottom = 12.dp)
                .widthIn(max = sheetWidth).fillMaxWidth().heightIn(max = sheetHeight)
                .then(frame).clip(shape)
                .semantics { paneTitle = title }
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                .padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    Modifier.weight(1f).padding(start = 8.dp),
                    color = palette.text.toComposeColor(),
                    fontWeight = FontWeight.Medium,
                    fontSize = 18.sp,
                )
                IconButton(onClick = onDismiss) {
                    Icon(XnotesIcons.close, stringResource(R.string.tab_close), tint = palette.textDim.toComposeColor())
                }
            }
            if (handwritten) Text(
                stringResource(R.string.handwritten_tools_help),
                Modifier.padding(horizontal = 8.dp),
                color = palette.textDim.toComposeColor(), fontSize = 13.sp,
            )
            Column(
                Modifier.testTag("pdf-tools-tiles").verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for ((heading, group) in pdfToolGroups) {
                    val items = group.filter { (!handwritten || hasPdf || it in handwrittenTools) && (canOcr || it != PdfTool.OCR) }
                    if (items.isEmpty()) continue
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(heading),
                            Modifier.padding(start = 8.dp),
                            color = palette.textDim.toComposeColor(),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        for (row in items.chunked(columns)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (tool in row) {
                                    val enabled = (canSplit || tool != PdfTool.SPLIT) &&
                                        (isPdfFile || tool != PdfTool.NOTE_BESIDE) &&
                                        (isPdfFile || handwritten || tool != PdfTool.COMPRESS)
                                    PdfToolsTile(tool, enabled, handwritten) { onChoose(tool) }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.PdfToolsTile(tool: PdfTool, enabled: Boolean, handwritten: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    val textColor = (if (enabled) palette.text else palette.disabled).toComposeColor()
    Row(
        Modifier.weight(1f).heightIn(min = 52.dp).clip(shape)
            .border(1.dp, palette.border.toComposeColor(), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(tool.icon, null, Modifier.size(18.dp), tint = textColor)
        Text(stringResource(if (handwritten && tool == PdfTool.SAVE_AS) R.string.handwritten_save_as else if (handwritten && tool == PdfTool.COMPRESS) R.string.handwritten_compress_copy else tool.label), color = textColor, fontSize = 13.sp, lineHeight = 17.sp)
    }
}
