package com.xnotes.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Saf
import com.xnotes.format.CommentSidecar
import com.xnotes.format.SidecarThread

/**
 * Reads and writes the `.<name>.comments.json` file beside a Markdown note, through the same
 * granted tree as the note, so the note's own text stays clean for other editors.
 */
internal class CommentSidecarStore(context: Context, private val notes: MarkdownNoteStore) {
    private val resolver = context.contentResolver

    private class Place(val tree: Uri, val parent: String, val name: String)

    private fun place(noteUri: String): Place? {
        val uri = Uri.parse(noteUri)
        val tree = notes.treeOf(uri) ?: return null
        val parent = notes.parentId(noteUri, tree) ?: return null
        val name = notes.displayName(uri) ?: return null
        return Place(tree, parent, CommentSidecar.nameFor(name))
    }

    private fun existing(p: Place): MarkdownNoteStore.Entry? =
        notes.children(p.tree, p.parent).firstOrNull { !it.folder && it.name == p.name }

    fun read(noteUri: String): List<SidecarThread> = runCatching {
        val p = place(noteUri) ?: return emptyList()
        val file = existing(p) ?: return emptyList()
        val text = resolver.openInputStream(file.uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return emptyList()
        CommentSidecar.read(text)
    }.getOrDefault(emptyList())

    /** Saves [threads]; with none left the sidecar is removed so no empty file lingers. */
    fun write(noteUri: String, threads: List<SidecarThread>): Boolean = runCatching {
        val p = place(noteUri) ?: return false
        val file = existing(p)
        if (threads.isEmpty()) {
            if (file != null) Saf.deleteDocument(resolver, file.uri)
            return true
        }
        val target = file?.uri ?: Saf.createDocument(resolver, Saf.buildDocumentUriUsingTree(p.tree, p.parent), "application/json", p.name)
            ?: return false
        resolver.openOutputStream(target, "wt")?.use { it.write(CommentSidecar.write(threads).toByteArray(Charsets.UTF_8)) } ?: return false
        true
    }.getOrDefault(false)
}
