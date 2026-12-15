package com.xnotes.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Saf
import com.xnotes.core.crypt.Vault
import com.xnotes.core.util.DocumentKind
import com.xnotes.format.CommentSidecar
import com.xnotes.format.SidecarThread

/**
 * Reads and writes the `.<name>.comments.json` file beside a Markdown note, through the same
 * granted tree as the note, so the note's own text stays clean for other editors.
 */
internal class CommentSidecarStore(private val context: Context, private val notes: MarkdownNoteStore) {
    private val resolver = context.contentResolver

    private class Place(val tree: Uri, val parent: String, val name: String)

    private fun place(noteUri: String): Place? {
        val uri = Uri.parse(noteUri)
        val tree = notes.treeOf(uri) ?: return null
        val parent = notes.parentId(noteUri, tree) ?: return null
        val name = notes.displayName(uri) ?: return null
        return Place(tree, parent, CommentSidecar.nameFor(name))
    }

    // A failed listing must not be confused with a note that has no comments.
    private fun existing(p: Place): Uri? {
        val children = Saf.buildChildDocumentsUriUsingTree(p.tree, p.parent)
        val columns = arrayOf(Saf.Document.COLUMN_DISPLAY_NAME, Saf.Document.COLUMN_DOCUMENT_ID)
        checkNotNull(resolver.query(children, columns, null, null, null)).use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(0) == p.name) return Saf.buildDocumentUriUsingTree(p.tree, cursor.getString(1))
            }
        }
        return null
    }

    private fun sealed(uri: Uri): Boolean = checkNotNull(resolver.openInputStream(uri)).use { input ->
        val header = ByteArray(7)
        var size = 0
        while (size < header.size) {
            val n = input.read(header, size, header.size - size)
            if (n < 0) return@use false
            check(n > 0)
            size += n
        }
        Vault.isLocked(header)
    }

    /** Lock the quotes first and unlock them last. A failed transition must not expose a locked note. */
    fun changeProtection(noteUri: String, vault: Vault, lock: Boolean, changeNote: (Boolean) -> Boolean): Boolean =
        synchronized(lockObject) {
            runCatching {
                val file = existing(checkNotNull(place(noteUri))) ?: return@runCatching changeNote(lock)
                fun rewrite(seal: Boolean) =
                    VaultFiles.rewriteNote(context, file.toString(), vault, seal, context.cacheDir, 65536)
                val wasSealed = sealed(file)
                if (lock) {
                    if (!wasSealed && !rewrite(true)) return@runCatching false
                    val changed = changeNote(true)
                    if (!changed && !wasSealed && !sealed(Uri.parse(noteUri))) rewrite(false)
                    changed
                } else {
                    if (!changeNote(false)) return@runCatching false
                    val changed = !wasSealed || rewrite(false)
                    if (!changed) changeNote(true)
                    changed
                }
            }.getOrDefault(false)
        }

    /** Null means unreadable. Do not replace unreadable comments with a new thread. */
    fun read(noteUri: String): List<SidecarThread>? = runCatching {
        val p = checkNotNull(place(noteUri))
        val file = existing(p) ?: return emptyList()
        val text = OfficeFiles(context).read(file) { input ->
            val bytes = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16384)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(bytes.size() + count <= MAX_BYTES)
                bytes.write(buffer, 0, count)
            }
            bytes.toString("UTF-8")
        }
        val json = org.json.JSONObject(text)
        require(json.getInt("version") == CommentSidecar.VERSION)
        CommentSidecar.read(text).also { require(it.size == json.getJSONArray("threads").length()) }
    }.getOrNull()

    fun write(noteUri: String, threads: List<SidecarThread>): Boolean = runCatching {
        val p = place(noteUri) ?: return false
        val file = existing(p)
        val protect = sealed(Uri.parse(noteUri))
        if (protect && VaultSession.get(p.tree.toString()) == null) return false
        if (threads.isEmpty()) return file == null || Saf.deleteDocument(resolver, file)
        val text = CommentSidecar.write(threads)
        require(text.toByteArray().size <= MAX_BYTES)
        val target = file ?: Saf.createDocument(resolver, Saf.buildDocumentUriUsingTree(p.tree, p.parent), "application/json", p.name)
            ?: return false
        try {
            OfficeFiles(context).saveText(target, text, protect)
        } catch (failure: Exception) {
            if (file == null) runCatching { Saf.deleteDocument(resolver, target) }
            throw failure
        }
        true
    }.getOrDefault(false)

    /**
     * Where [noteUri]'s comments are kept, looked up before the note is renamed, moved or trashed, so
     * [follow] can bring them along. Null for a note with none, or for a file that is not a typed note. IO.
     */
    fun locate(noteUri: String): Uri? = runCatching {
        val name = notes.displayName(Uri.parse(noteUri)) ?: return null
        if (DocumentKind.ofName(name) != DocumentKind.MARKDOWN) return null
        existing(place(noteUri) ?: return null)
    }.getOrNull()

    /**
     * Moves and renames [sidecar] (from [locate]) to sit beside the note now at [noteUri], under the name
     * that note looks for. A sidecar already there by that name is left alone, so no thread is overwritten.
     * It takes no [lockObject]: its callers hold the folder-write lock, which [changeProtection] takes inside
     * [lockObject], so taking both here in the other order could deadlock. IO.
     */
    fun follow(sidecar: Uri, noteUri: String): Boolean =
        runCatching {
            val p = checkNotNull(place(noteUri))
            var at = sidecar
            val from = checkNotNull(notes.parentId(sidecar.toString(), p.tree))
            if (from != p.parent) {
                at = checkNotNull(
                    Saf.moveDocument(resolver, at, Saf.buildDocumentUriUsingTree(p.tree, from), Saf.buildDocumentUriUsingTree(p.tree, p.parent)),
                )
            }
            if (notes.displayName(at) != p.name) {
                if (existing(p) != null) return@runCatching false
                checkNotNull(Saf.renameDocument(resolver, at, p.name))
            }
            true
        }.getOrDefault(false)

    /** After the note now at [noteUri] was renamed in place from [oldName]: gives its sidecar the matching name. IO. */
    fun renamed(noteUri: String, oldName: String): Boolean = synchronized(lockObject) {
        runCatching {
            val p = checkNotNull(place(noteUri))
            val old = CommentSidecar.nameFor(oldName)
            if (old == p.name) return@runCatching true
            val file = existing(Place(p.tree, p.parent, old)) ?: return@runCatching true
            if (existing(p) != null) return@runCatching false
            checkNotNull(Saf.renameDocument(resolver, file, p.name))
            true
        }.getOrDefault(false)
    }

    companion object {
        val lockObject = Any()
        private const val MAX_BYTES = 8 * 1024 * 1024
    }
}
