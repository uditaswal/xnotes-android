package com.xnotes.ui

import android.net.Uri
import com.xnotes.R
import com.xnotes.core.md.MarkdownLinks
import com.xnotes.core.md.MarkdownSource
import com.xnotes.core.md.NoteIndex
import com.xnotes.core.model.Document
import com.xnotes.core.model.snapshot
import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.Paragraph
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.MarkdownNoteStore
import com.xnotes.platform.TemplateLibrary
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

internal fun Editor.createPlainMarkdown(tree: String, parent: String, title: String, text: String): String? {
    val name = uniqueDocumentName(tree, parent, title, DocumentKind.MARKDOWN)
    return createNoteFile(tree, parent, name, MarkdownNoteStore.MIME) { it.write(text.toByteArray(Charsets.UTF_8)) }
}

internal fun Editor.readMarkdownDocument(uri: String, name: String): Document? {
    val source = markdownNotes.read(uri, unlock = true) ?: return null
    val doc = blankDocument()
    doc.path = uri
    doc.displayName = name
    doc.markdownSource = source
    doc.created = null
    doc.style = markdownPaper(source)
    TemplateLibrary.embed(doc, doc.style.template, recordingDir)
    doc.flow.paragraphs.addAll(source.flow().paragraphs)
    if (doc.flow.paragraphs.isEmpty()) doc.flow.paragraphs.add(Paragraph())
    markdownNotes.loadFlowImages(uri, doc.flow.paragraphs)
    return doc
}

internal fun Editor.writeMarkdown(uri: String, doc: Document, latest: MarkdownSource): Boolean {
    val text = markdownText(doc, latest) ?: return false
    val sealed = shouldLock(uri)
    if (text != latest.text || sealed && !com.xnotes.platform.VaultFiles.isLocked(appContext, uri)) {
        val written = if (sealed) writeSealed(uri) { it.write(text.toByteArray(Charsets.UTF_8)) }
            else markdownNotes.write(uri, text, previous = latest.text)
        if (!written) return false
        com.xnotes.platform.NoteSearchIndexer.saved(appContext, uri)
    }
    doc.markdownSource?.rememberSaved(if (text == latest.text) latest else MarkdownSource(text))
    state.lastSaveBytes = text.toByteArray(Charsets.UTF_8).size.toLong()
    return true
}

internal fun Editor.updateMarkdownSetting(uri: String, key: String, value: String): Boolean = synchronized(saveLock) {
    markdownNotes.update(uri, key, value)
}

internal fun Editor.shareMarkdown() = copyMarkdown(share = true)

internal fun Editor.copyMarkdown() = copyMarkdown(share = false)

private fun Editor.copyMarkdown(share: Boolean) {
    val doc = state.document.snapshot()
    autosaveScope.launch {
        val text = withContext(Dispatchers.IO) { markdownText(doc, doc.path?.let { markdownNotes.read(it) }) }
        if (text == null) {
            say(string(R.string.markdown_save_failed))
            return@launch
        }
        if (!share) {
            val copied = runCatching {
                val clipboard = requireNotNull(appContext.getSystemService(android.content.ClipboardManager::class.java))
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText(doc.title, text))
            }.isSuccess
            say(string(if (copied) R.string.markdown_copied else R.string.markdown_save_failed))
        } else if (!shareMarkdownFile(appContext, doc.title, text)) {
            say(string(R.string.markdown_save_failed))
        }
    }
}

internal fun Editor.exportAsMarkdown(uri: String? = null, onDone: () -> Unit = {}) {
    val current = state.document.takeIf { uri == null || it.path?.let { current -> isSameDocument(current, uri) } == true }
    if (current != null) flowText.flushBurst()
    val snapshot = current?.snapshot()
    val source = uri ?: snapshot?.path ?: return
    val destinationRoot = browseRoot
    val recognizer = handwritingText
    autosaveScope.launch {
        noteWriteJob?.join()
        val made = withContext(Dispatchers.IO) {
            runCatching {
                val tree = markdownNotes.treeOf(Uri.parse(source))
                    ?: destinationRoot?.let(Uri::parse) ?: return@runCatching null
                val parent = markdownNotes.parentId(source, tree) ?: browseRootDocId(tree.toString())
                val name = queryDisplayName(Uri.parse(source))
                val doc = snapshot ?: readStoredNote(source, name) ?: return@runCatching null
                try {
                    markdownNotes.export(tree, parent, doc, recognizer) { text ->
                        createPlainMarkdown(tree.toString(), parent, name ?: doc.title, text)
                    }
                } finally {
                    if (snapshot == null) deleteImageTemps(doc)
                }
            }.getOrNull()
        }
        if (made == null) say(string(R.string.markdown_export_failed))
        else {
            invalidateExplorerTree()
            say(string(R.string.markdown_exported), string(R.string.open) to { openInPane?.invoke(made) ?: tabs.open(made) })
            onDone()
        }
    }
}

internal suspend fun Editor.markdownBacklinks(uri: String): List<NoteIndex.Note> = withContext(Dispatchers.IO) {
    markdownNotes.treeOf(Uri.parse(uri))?.let { markdownNotes.index(it) { isActive }.backlinks(uri) }.orEmpty()
}

internal fun Editor.openMarkdownNote(uri: String, heading: String = "") {
    if (currentUri?.let { isSameDocument(it, uri) } == true) {
        jumpToMarkdownHeading(heading)
        return
    }
    if (heading.isNotBlank()) {
        val pane = tabs.tabFor(uri)?.let { tabs.paneOf(it.id) }
        if (pane == null) tabs.markdownHeading = uri to heading else pane.jumpToMarkdownHeading(heading)
    }
    openInPane?.invoke(uri) ?: tabs.open(uri)
}

internal fun Editor.jumpToMarkdownHeading(heading: String) {
    if (heading.isBlank()) return
    val index = state.document.flow.paragraphs.indexOfFirst {
        it.headingLevel > 0 && it.plainText().trim().equals(heading.trim(), ignoreCase = true)
    }
    if (index >= 0) flowText.surface.frame?.caretRect(FlowPos(index, 0))?.let { (page, rect) ->
        state.goToPage(page)
        flowText.surface.toContent(page, rect)?.let { state.scrollIntoView(it, 16.0 * state.devicePxPerDp) }
        afterView()
    }
}

internal fun Editor.followMarkdownLink(link: String): Boolean {
    val origin = currentUri ?: return false
    val wiki = MarkdownLinks.wikiSource(link)
    val relative = MarkdownLinks.relativeDestination(link) ?: MarkdownLinks.imageDestination(link)
    if (wiki == null && relative == null) return false
    autosaveScope.launch {
        if (wiki != null) {
            val address = MarkdownLinks.wikiAddress(wiki)
            com.xnotes.core.md.PageLink.parse(address)?.takeIf { com.xnotes.core.md.Embeds.kindOf(it.target) == com.xnotes.core.md.Embeds.Kind.PDF }
                ?.let { return@launch openPdfPageLink(origin, it) }
            val target = if (address.startsWith('#')) origin else withContext(Dispatchers.IO) {
                markdownNotes.treeOf(Uri.parse(origin))?.let { markdownNotes.index(it) { isActive }.resolve(origin, address)?.uri }
            }
            if (currentUri != origin) return@launch
            if (target != null) openMarkdownNote(target, address.substringAfter('#', ""))
            else browseRoot?.let { taskWikiNote(appContext.contentResolver, it, address.substringBefore('#')) }?.let { openMarkdownNote(it.destination, address.substringAfter('#', "")) }
                ?: say(string(R.string.markdown_link_unavailable))
        } else if (relative != null) {
            if (relative.startsWith('#')) {
                jumpToMarkdownHeading(Uri.decode(relative.removePrefix("#")))
                return@launch
            }
            val (destination, kind) = withContext(Dispatchers.IO) {
                val uri = markdownNotes.relativeUri(origin, relative)
                uri to DocumentKind.ofName(uri?.let { queryDisplayName(it) }.orEmpty())
            }
            if (currentUri != origin) return@launch
            if (destination == null) say(string(R.string.markdown_link_unavailable))
            else if (kind == DocumentKind.MARKDOWN) {
                openMarkdownNote(destination.toString(), Uri.parse(relative).fragment.orEmpty())
            } else if (!openMarkdownAttachment(appContext, destination)) say(string(R.string.markdown_link_unavailable))
        }
    }
    return true
}

internal fun Editor.attachMarkdownFile(uri: Uri) = insertMarkdownAttachment { note ->
    val resolver = appContext.contentResolver
    val label = markdownNotes.displayName(uri) ?: string(R.string.markdown_attachment)
    val mime = resolver.getType(uri) ?: "application/octet-stream"
    if (mime.startsWith("image/")) {
        return@insertMarkdownAttachment markdownImageParagraph(note, label) { resolver.openInputStream(uri) }
    }
    val path = markdownNotes.attach(note, label, mime) { out ->
        requireNotNull(resolver.openInputStream(uri)).use { markdownNotes.copyLimited(it, out) }
    } ?: return@insertMarkdownAttachment null
    markdownAttachmentParagraph(label, path)
}

internal fun Editor.attachMarkdownImage(open: () -> InputStream?) =
    insertMarkdownAttachment { note -> markdownImageParagraph(note, "", open) }

internal fun Editor.attachMarkdownImageAt(range: FlowRange, open: () -> InputStream?, stillCurrent: () -> Boolean) =
    insertMarkdownAttachment(range, stillCurrent) { note -> markdownImageParagraph(note, "", open) }

private fun Editor.markdownImageParagraph(note: String, label: String, open: () -> InputStream?): Paragraph? =
    markdownNotes.attachFlowImage(note, open)?.let { (image, path) ->
        markdownAttachmentParagraph(label, path, image)
    }

private fun Editor.insertMarkdownAttachment(
    range: FlowRange? = null,
    stillCurrent: () -> Boolean = { true },
    copy: (String) -> Paragraph?,
) {
    if (!openIsMarkdown || readOnly || !stillCurrent()) return
    val doc = state.document
    val uri = doc.path ?: return
    autosaveScope.launch {
        val paragraph = withContext(Dispatchers.IO) { runCatching { copy(uri) }.getOrNull() }
        if (paragraph == null) {
            say(string(R.string.markdown_attachment_failed))
            return@launch
        }
        if (state.document !== doc || doc.path != uri || readOnly || !stillCurrent()) {
            val style = paragraph.runs.single().style
            val path = MarkdownLinks.imageDestination(style.link) ?: MarkdownLinks.relativeDestination(style.link)
            withContext(Dispatchers.IO) {
                style.image?.source?.file?.delete()
                if (path != null) markdownNotes.discardAttachment(uri, path)
            }
            return@launch
        }
        if (range != null) {
            val run = paragraph.runs.single()
            flowText.replaceExternal(range, run.text, run.style)
            if (flowText.active) flowText.requestIme()
            return@launch
        }
        flowText.flushBurst()
        val anchor = if (flowText.active) flowText.selection.normalized().end.para + 1 else doc.flow.paragraphs.size
        val at = CellIndex(doc.flow.paragraphs).blockAt(anchor - 1)?.let { it.last + 1 } ?: anchor
        val command = FlowEditor(doc.flow).insertParagraphs(at.coerceIn(0, doc.flow.paragraphs.size), listOf(paragraph))
        flowText.commitEdit(command, null)
    }
}

