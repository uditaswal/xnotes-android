package com.xnotes.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.canvas.TYPED_NOTE_GUTTER_DP
import com.xnotes.core.ooxml.ImportKind
import com.xnotes.core.ooxml.ImportedNote
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.OfficeFiles
import com.xnotes.platform.OfficeImport
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The strip under the title of a note imported from Word: it says so, and offers the three things
 * a Word file is usually wanted for. Export to Word and Export to PDF save a copy where the user
 * picks; Annotate as PDF renders the note to a PDF beside it and opens that, so ink, signatures,
 * stamps and Bates numbers all apply. Drawn only for such notes.
 */
@Composable
internal fun ImportedFileBanner(editor: Editor, onOpen: (String) -> Unit) {
    val doc = editor.state.document
    val source = remember(doc) { doc.markdownSource }
    if (source == null || source.setting(ImportedNote.KEY) != ImportedNote.WORD) return
    val sourceName = remember(source) { source.setting("source-name").orEmpty() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalPalette.current
    var working by remember { mutableStateOf(false) }
    var pendingText by remember { mutableStateOf<String?>(null) }

    fun finish(ok: Boolean, done: Int, failed: Int) {
        working = false
        editor.message = context.getString(if (ok) done else failed)
    }

    val wordLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ImportKind.WORD_MIME)) { uri ->
        val text = pendingText
        pendingText = null
        val noteUri = doc.path
        if (uri != null && text != null && noteUri != null) {
            working = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching { OfficeFiles(context).exportWordText(editor.embeds.expandForExport(text), uri, OfficeImport(context).pictures(noteUri)) }.isSuccess
                }
                finish(ok, R.string.imported_exported_word, R.string.imported_export_failed)
            }
        }
    }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            working = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        check(editor.state.document === doc) // the picker was open while another note came up
                        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { editor.exportPdf(it) }
                    }.isSuccess
                }
                finish(ok, R.string.imported_exported_pdf, R.string.imported_export_failed)
            }
        }
    }
    val title = editor.shownTitle

    Column(
        Modifier.fillMaxWidth().padding(horizontal = TYPED_NOTE_GUTTER_DP.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp)).background(palette.panel.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp).testTag("imported-banner"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(XnotesIcons.file, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.imported_from_word), color = palette.text.toComposeColor(), fontSize = 14.sp)
            if (sourceName.isNotEmpty()) Text(sourceName, color = palette.textDim.toComposeColor(), fontSize = 13.sp, maxLines = 1)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BannerAction(R.string.imported_export_word, "imported-export-word", !working) {
                val text = markdownText(doc)
                if (text != null) {
                    pendingText = text
                    wordLauncher.launch("$title.docx")
                }
            }
            BannerAction(R.string.imported_export_pdf, "imported-export-pdf", !working) { pdfLauncher.launch("$title.pdf") }
            BannerAction(R.string.imported_annotate_pdf, "imported-annotate-pdf", !working) {
                working = true
                scope.launch {
                    val made = withContext(Dispatchers.IO) { runCatching { annotatableCopy(editor, doc, title, context.cacheDir) }.getOrNull() }
                    working = false
                    if (made != null) onOpen(made) else editor.message = context.getString(R.string.imported_annotate_failed)
                }
            }
        }
    }
    if (working) ProgressDialog(
        title = stringResource(R.string.imported_working),
        detail = title,
        onCancel = null,
    )
}

@Composable
private fun BannerAction(label: Int, tag: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()
    Text(
        stringResource(label),
        color = if (enabled) accent else palette.disabled.toComposeColor(),
        fontSize = 14.sp,
        modifier = Modifier.clip(CircleShape).border(1.dp, accent.copy(alpha = if (enabled) 0.5f else 0.2f), CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp).testTag(tag),
    )
}

/**
 * Renders the open typed note to a PDF with the note export and stores it beside the note, named
 * after it; the new file's uri. IO. The PDF is a separate file: the note itself is not changed.
 */
private fun annotatableCopy(editor: Editor, doc: com.xnotes.core.model.Document, title: String, cache: File): String {
    val tree = checkNotNull(editor.browseRoot)
    val note = checkNotNull(doc.path)
    val parent = checkNotNull(editor.markdownNotes.parentId(note, android.net.Uri.parse(tree)))
    val temp = File(File(cache, "office-annotate").apply { mkdirs() }, "annotate.pdf")
    try {
        temp.outputStream().use { editor.exportPdf(it) }
        check(editor.state.document === doc)
        val name = editor.uniqueDocumentName(tree, parent, title, DocumentKind.PDF)
        return checkNotNull(editor.createNoteFile(tree, parent, name, mime = "application/pdf") { out ->
            temp.inputStream().use { it.copyTo(out) }
        })
    } finally {
        temp.delete()
    }
}
