package com.xnotes.ui

import android.net.Uri
import com.xnotes.R
import com.xnotes.core.md.MarkdownSource
import com.xnotes.core.model.snapshot
import com.xnotes.core.text.FlowEditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun Editor.applyTypedNoteTemplate(template: MarkdownNoteTemplate) {
    val asset = template.asset ?: return
    val doc = state.document
    val uri = doc.path ?: return
    val name = shownTitle
    if (!openIsMarkdown || readOnly || !doc.flow.isEmpty) return
    autosaveScope.launch {
        val paragraphs = withContext(Dispatchers.IO) {
            runCatching {
                val initial = readMarkdownTemplate(appContext.assets, asset)
                val text = if (template == MarkdownNoteTemplate.DAILY_TIMETABLE) dailyMarkdownHours(appContext, name, initial) else initial
                TemplatePreviewRecents.recordTyped(appContext, asset)
                MarkdownSource(text).flow().paragraphs.also { markdownNotes.loadFlowImages(uri, it) }
            }.getOrNull()
        }
        if (state.document !== doc || doc.path != uri || readOnly || !doc.flow.isEmpty) return@launch
        if (paragraphs == null) {
            say(string(R.string.typed_note_template_failed))
            return@launch
        }
        flowText.endSession()
        val command = FlowEditor(doc.flow).replaceParagraphs(0, doc.flow.paragraphs.size, paragraphs)
        flowText.commitEdit(command, null)
    }
}

/** Write a sibling with pages and embedded images so ink can be added immediately. */
internal fun Editor.drawOnTypedNote(onOpen: (String) -> Unit, onFinished: () -> Unit) {
    val doc = state.document
    val uri = doc.path ?: return onFinished()
    if (!openIsMarkdown || readOnly) return onFinished()
    flowText.endSession()
    val snapshot = doc.snapshot()
    autosaveScope.launch {
        val made = withContext(Dispatchers.IO) {
            runCatching {
                val tree = markdownNotes.treeOf(Uri.parse(uri)) ?: return@runCatching null
                val parent = markdownNotes.parentId(uri, tree) ?: return@runCatching null
                writeTypedNoteAsHandwriting(snapshot, uri, tree.toString(), parent)
            }.getOrNull()
        }
        onFinished()
        if (made == null) {
            say(string(R.string.typed_note_draw_failed))
            return@launch
        }
        invalidateExplorerTree()
        if (state.document === doc) onOpen(made)
        else say(string(R.string.typed_note_draw_created), string(R.string.open) to { onOpen(made) })
    }
}
