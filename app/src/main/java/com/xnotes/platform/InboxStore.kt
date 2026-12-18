package com.xnotes.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract as Saf
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.IntentCompat
import com.xnotes.core.inbox.InboxEntry
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** Where a share goes: the Inbox note, a folder, or an existing note. */
internal sealed interface InboxTarget {
    /** `Inbox.md` in the notes folder. */
    object Inbox : InboxTarget

    /** A folder of the notes tree, by document id. */
    data class Folder(val docId: String, val name: String) : InboxTarget

    /** A Markdown note that the share is appended to. */
    data class Note(val uri: String, val name: String) : InboxTarget
}

/** The places offered besides the Inbox: folders and notes opened lately. */
internal data class InboxChoices(val folders: List<InboxTarget.Folder>, val notes: List<InboxTarget.Note>)

/** One file that came with a share. */
internal class SharedItem(val uri: Uri, val mime: String, val name: String) {
    val isImage get() = mime.startsWith("image/")
    val isPdf get() = mime == "application/pdf"
}

/** What another app shared: some text, a link, and any files. */
internal class SharedPayload(val text: String?, val subject: String?, val items: List<SharedItem>) {
    val images get() = items.filter { it.isImage }
    val pdfs get() = items.filter { it.isPdf }
    val isEmpty get() = text.isNullOrBlank() && items.isEmpty()

    /** Whether the share is only PDFs, which are saved as files rather than written into a note. */
    val onlyPdfs get() = text.isNullOrBlank() && items.isNotEmpty() && items.all { it.isPdf }

    companion object {
        private const val MAX_ITEMS = 40

        /** Reads a `SEND` or `SEND_MULTIPLE` [intent]; rejects unsupported files before saving anything. */
        fun from(context: Context, intent: Intent): SharedPayload {
            val resolver = context.contentResolver
            val uris = when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else -> emptyList()
            }
            require(uris.size <= MAX_ITEMS)
            val items = uris.map { uri ->
                require(uri.isIncomingDocument(context))
                val mime = (runCatching { resolver.getType(uri) }.getOrNull() ?: intent.type.orEmpty()).lowercase()
                    .takeIf { it.isNotEmpty() && it != "*/*" } ?: guess(uri)
                val usable = mime == "application/pdf" || mime.startsWith("text/") ||
                    (mime.startsWith("image/") && mime != "image/svg+xml")
                require(usable)
                SharedItem(uri, mime, displayName(context, uri))
            }
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            return SharedPayload(text, subject, items)
        }

        private fun guess(uri: Uri): String =
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(uri.toString()).lowercase()).orEmpty()

        private fun displayName(context: Context, uri: Uri): String =
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
    }
}

/** What a save made: the note it wrote, the PDF it made or copied, and a name to show. */
internal class InboxResult(val note: Uri?, val pdf: Uri?, val label: String) {
    /** The file "Open now" shows: the PDF when there is one, else the note. */
    val openable: Uri? get() = pdf ?: note
}

internal class InboxLocked : IllegalStateException()

/**
 * Puts shared text, links, pictures and PDFs into the notes folder. Text is appended to `Inbox.md`
 * (or a chosen note) as a timestamped entry and a link stays a plain Markdown line, so nothing is
 * fetched and it works offline. Pictures go to `attachments/` and are embedded, or become one PDF.
 * Everything is written through the folder access the user granted, and a locked folder refuses.
 * Call [save] off the UI thread.
 */
internal class InboxStore(private val context: Context) {
    private val resolver = context.contentResolver

    private data class Child(val id: String, val name: String, val folder: Boolean)

    private val root: String
        get() = LiveSettings.get(SettingsRepository(context)).browseRoot ?: AppStorageDocumentsProvider.treeUri(context).toString()

    /** Folders and Markdown notes opened lately inside the notes folder, newest first. */
    fun choices(): InboxChoices {
        val tree = Uri.parse(root)
        val rootId = Saf.getTreeDocumentId(tree)
        val folders = LinkedHashMap<String, InboxTarget.Folder>()
        val notes = ArrayList<InboxTarget.Note>()
        for (doc in LiveSettings.get(SettingsRepository(context)).recentDocs) {
            val recent = Uri.parse(doc.uri)
            if (recent.authority != tree.authority) continue
            val id = runCatching { Saf.getDocumentId(recent) }.getOrNull() ?: continue
            if (!isInside(id, rootId)) continue
            val parent = parentOf(id, rootId)
            if (parent != rootId && parent !in folders && folders.size < MAX_FOLDERS) {
                folders[parent] = InboxTarget.Folder(parent, folderName(tree, parent))
            }
            if (notes.size < MAX_NOTES && doc.name.endsWith(".md", ignoreCase = true) &&
                !VaultFiles.isLocked(context, doc.uri)
            ) {
                notes += InboxTarget.Note(Saf.buildDocumentUriUsingTree(tree, id).toString(), doc.name.removeSuffix(".md"))
            }
        }
        return InboxChoices(folders.values.toList(), notes)
    }

    /**
     * Saves [payload] to [target] with an optional [comment]. [imagesAsPdf] turns several pictures
     * into one PDF in the folder instead of attachments. Throws [InboxLocked] for a locked folder.
     */
    fun save(
        payload: SharedPayload,
        target: InboxTarget,
        comment: String,
        imagesAsPdf: Boolean,
        now: Long = System.currentTimeMillis(),
    ): InboxResult {
        val treeString = root
        val tree = Uri.parse(treeString)
        val rootId = Saf.getTreeDocumentId(tree)
        val folderId = when (target) {
            InboxTarget.Inbox -> rootId
            is InboxTarget.Folder -> target.docId
            is InboxTarget.Note -> parentOf(Saf.getDocumentId(Uri.parse(target.uri)), rootId)
        }
        require(isInside(folderId, rootId))
        if (target is InboxTarget.Note) {
            val note = Uri.parse(target.uri)
            require(note.authority == tree.authority && Saf.getTreeDocumentId(note) == rootId &&
                isInside(Saf.getDocumentId(note), rootId))
        }
        if (VaultFiles.folderOrAncestorLocked(context, treeString, folderId)) throw InboxLocked()
        if (target is InboxTarget.Note && VaultFiles.isLocked(context, target.uri)) throw InboxLocked()

        val stamp = InboxEntry.stamp(now)
        val embeds = ArrayList<String>()
        val texts = ArrayList<String>()
        payload.text?.takeIf { it.isNotBlank() }?.let { texts += linked(it, payload.subject) }
        var pdf: Uri? = null
        var attachments: Attachments? = null
        val made = ArrayList<Uri>()
        try {
            for (item in payload.items.filter { it.mime.startsWith("text/") }) {
                readText(item.uri).takeIf { it.isNotBlank() }?.let { texts += it }
            }
            val images = payload.images
            if (images.size > 1 && imagesAsPdf) {
                val name = unique(tree, folderId, "Shared pictures $stamp".replace(':', '.'), "pdf")
                val created = create(tree, folderId, "application/pdf", name).also { made += it }
                pdfFrom(images, created)
                pdf = created
                embeds += "[${name.removeSuffix(".pdf")}](${Uri.encode(name)})"
            } else {
                for ((index, item) in images.withIndex()) {
                    val folder = attachments ?: Attachments(tree, folderId).also { attachments = it }
                    val extension = extensionOf(item)
                    val path = folder.add("shared-${stamp.filter(Char::isDigit)}-${index + 1}", extension, item.mime, item.uri) { made += it }
                    embeds += "![]($path)"
                }
            }
            for (item in payload.pdfs) {
                val name = unique(tree, folderId, item.name.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Shared" }, "pdf")
                val created = create(tree, folderId, "application/pdf", name).also { made += it }
                copy(item.uri, created)
                pdf = pdf ?: created
                embeds += "[${name.removeSuffix(".pdf")}](${Uri.encode(name)})"
            }

            val text = texts.joinToString("\n\n")
            val note: Uri? = VaultFiles.withFolderPolicy {
                // Files may take some time to copy. Recheck protection at the actual note write.
                if (VaultFiles.folderOrAncestorLocked(context, treeString, folderId)) throw InboxLocked()
                when {
                    payload.onlyPdfs && comment.isBlank() && target == InboxTarget.Inbox -> null
                    target == InboxTarget.Inbox -> appendTo(tree, folderId, InboxEntry.FILE, InboxEntry.format(stamp, text, comment, embeds), header = true)
                    target is InboxTarget.Note -> appendUri(Uri.parse(target.uri), InboxEntry.format(stamp, text, comment, embeds), header = false)
                    // Only files were saved, with nothing to say about them: there is no note to make.
                    text.isBlank() && comment.isBlank() && attachments == null -> null
                    else -> newNote(tree, folderId, InboxEntry.title(text.ifBlank { null }, "Shared $stamp".replace(':', '.')), InboxEntry.format(null, text, comment, embeds))
                }
            }
            if (note != null) NoteSearchIndexer.saved(context, note.toString())
            val label = when (target) {
                InboxTarget.Inbox -> if (note == null) context.getString(com.xnotes.R.string.share_in_notes_folder) else InboxEntry.FILE
                is InboxTarget.Folder -> target.name
                is InboxTarget.Note -> target.name
            }
            return InboxResult(note, pdf, label)
        } catch (failure: Throwable) {
            made.forEach { runCatching { Saf.deleteDocument(resolver, it) } }
            throw failure
        }
    }

    /** A link shared with a page title (the subject) reads better as `[title](url)`; anything else is kept as sent. */
    private fun linked(text: String, subject: String?): String {
        val title = subject?.trim()?.replace(Regex("\\s+"), " ")?.replace("[", "(")?.replace("]", ")")
        return if (!title.isNullOrEmpty() && InboxEntry.isLink(text) && title != text.trim()) "[$title](${text.trim()})" else text.trim()
    }

    private fun readText(uri: Uri): String =
        checkNotNull(resolver.openInputStream(uri)).use { input ->
            val bytes = input.readNBytesCapped(MAX_TEXT_BYTES)
            String(bytes, Charsets.UTF_8).removePrefix("﻿")
        }

    private fun pdfFrom(images: List<SharedItem>, destination: Uri) {
        val temps = ArrayList<File>()
        try {
            for (item in images) {
                val file = File.createTempFile("inbox-", ".img", context.cacheDir).also { temps += it }
                resolver.openInputStream(item.uri)?.use { input -> file.outputStream().use { copyCapped(input, it) } } ?: error("Unreadable picture")
            }
            checkNotNull(resolver.openOutputStream(destination, "wt")).use { InboxImagePdf.write(temps, it) }
        } finally {
            temps.forEach { it.delete() }
        }
    }

    private fun copy(source: Uri, destination: Uri) {
        checkNotNull(resolver.openInputStream(source)).use { input ->
            checkNotNull(resolver.openOutputStream(destination, "wt")).use { copyCapped(input, it) }
        }
    }

    /** Appends [entry] to [name] in [folderId], creating it when absent. */
    private fun appendTo(tree: Uri, folderId: String, name: String, entry: String, header: Boolean): Uri {
        val existing = children(tree, folderId).firstOrNull { !it.folder && it.name.equals(name, ignoreCase = true) }
        val uri = existing?.let { Saf.buildDocumentUriUsingTree(tree, it.id) }
            ?: checkNotNull(Saf.createDocument(resolver, Saf.buildDocumentUriUsingTree(tree, folderId), "text/markdown", name))
        if (existing != null && VaultFiles.isLocked(context, uri.toString())) throw InboxLocked()
        if (existing != null) return appendUri(uri, entry, header)
        // A note made for this share goes again if the share fails, rather than stay behind empty.
        return try {
            appendUri(uri, entry, header)
        } catch (failure: Throwable) {
            runCatching { Saf.deleteDocument(resolver, uri) }
            throw failure
        }
    }

    private fun appendUri(uri: Uri, entry: String, header: Boolean): Uri {
        val bytes = checkNotNull(resolver.openInputStream(uri)).use { it.readNBytesCapped(MAX_NOTE_BYTES) }
        if (com.xnotes.core.crypt.Vault.isLocked(bytes)) throw InboxLocked()
        val old = String(bytes, Charsets.UTF_8)
        // Write only the tail, so a note's earlier text (and its frontmatter) is never rewritten.
        val tail = InboxEntry.addition(old, entry, header)
        if (old.isEmpty()) {
            checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(tail.toByteArray(Charsets.UTF_8)) }
            return uri
        }
        // Some cloud providers refuse append mode: the whole text, already read in full, is written instead.
        val appended = runCatching {
            checkNotNull(resolver.openOutputStream(uri, "wa")).use { it.write(tail.toByteArray(Charsets.UTF_8)) }
        }
        if (appended.isFailure) {
            checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write((old + tail).toByteArray(Charsets.UTF_8)) }
        }
        return uri
    }

    private fun newNote(tree: Uri, folderId: String, title: String, text: String): Uri {
        val name = unique(tree, folderId, title, "md")
        val uri = create(tree, folderId, "text/markdown", name)
        try {
            checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        } catch (failure: Throwable) {
            runCatching { Saf.deleteDocument(resolver, uri) }
            throw failure
        }
        return uri
    }

    private fun create(tree: Uri, folderId: String, mime: String, name: String): Uri = VaultFiles.withFolderPolicy {
        if (mime == "application/pdf" && !VaultFiles.allowsPlainPdf(context, tree.toString(), folderId)) throw InboxLocked()
        checkNotNull(Saf.createDocument(resolver, Saf.buildDocumentUriUsingTree(tree, folderId), mime, name)) { "Could not create $name" }
    }

    /** A file name in [folderId] built from [base] and [extension] that no sibling has. */
    private fun unique(tree: Uri, folderId: String, base: String, extension: String): String {
        val clean = base.map { if (it in "/\\\u0000:*?\"<>|") '_' else it }.joinToString("").trim('.', ' ').take(100).ifBlank { "Shared" }
        val taken = children(tree, folderId).map { it.name.lowercase() }.toSet()
        var name = "$clean.$extension"
        var index = 1
        while (name.lowercase() in taken) name = "${clean}_${index++}.$extension"
        return name
    }

    /** The name the provider shows for folder [id]; the end of its id only when it will not say. */
    private fun folderName(tree: Uri, id: String): String = runCatching {
        resolver.query(Saf.buildDocumentUriUsingTree(tree, id), arrayOf(Saf.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: id.substringAfterLast('/').substringAfterLast(':')

    private fun children(tree: Uri, parent: String): List<Child> = buildList {
        val uri = Saf.buildChildDocumentsUriUsingTree(tree, parent)
        resolver.query(
            uri,
            arrayOf(Saf.Document.COLUMN_DOCUMENT_ID, Saf.Document.COLUMN_DISPLAY_NAME, Saf.Document.COLUMN_MIME_TYPE),
            null, null, null,
        )?.use { cursor ->
            while (cursor.moveToNext() && size < MAX_SCAN) {
                val id = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                add(Child(id, name, cursor.getString(2) == Saf.Document.MIME_TYPE_DIR))
            }
        }
    }

    /** The `attachments/` folder beside a note, made when the first picture arrives. */
    private inner class Attachments(private val tree: Uri, private val parent: String) {
        private val folder: String by lazy {
            children(tree, parent).firstOrNull { it.folder && it.name == "attachments" }?.id
                ?: Saf.getDocumentId(
                    checkNotNull(Saf.createDocument(resolver, Saf.buildDocumentUriUsingTree(tree, parent), Saf.Document.MIME_TYPE_DIR, "attachments")),
                )
        }

        /** Copies [source] in as `[stem]-<id>.[extension]`; returns its path relative to the note. */
        fun add(stem: String, extension: String, mime: String, source: Uri, track: (Uri) -> Unit): String {
            val name = "$stem-${UUID.randomUUID().toString().take(8)}.$extension"
            val file = checkNotNull(Saf.createDocument(resolver, Saf.buildDocumentUriUsingTree(tree, folder), mime, name))
            track(file)
            copy(source, file)
            val actual = resolver.query(file, arrayOf(Saf.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
            return "attachments/${Uri.encode(actual)}"
        }
    }

    // Only picture extensions: a sender's file name must not plant a note (.xnote, .md, .xsheet) in the folder.
    private fun extensionOf(item: SharedItem): String =
        (MimeTypeMap.getSingleton().getExtensionFromMimeType(item.mime) ?: item.name.substringAfterLast('.', ""))
            .lowercase(java.util.Locale.ROOT).takeIf { it in IMAGE_EXTENSIONS } ?: "img"

    private fun InputStream.readNBytesCapped(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            check(out.size() + count <= limit) { "Too large" }
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }

    private fun copyCapped(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return
            total += count
            check(total <= MAX_FILE_BYTES) { "File is too large" }
            output.write(buffer, 0, count)
        }
    }

    private fun isInside(docId: String, rootId: String): Boolean =
        docId == rootId || docId.startsWith(if (rootId.endsWith("/") || rootId.endsWith(":")) rootId else "$rootId/")

    /** The folder holding the document [docId], never above [rootId]. */
    private fun parentOf(docId: String, rootId: String): String {
        val slash = docId.lastIndexOf('/')
        return if (slash < 0 || docId.length <= rootId.length) rootId else docId.substring(0, slash).takeIf { it.length >= rootId.length } ?: rootId
    }

    private companion object {
        const val MAX_FOLDERS = 4
        const val MAX_NOTES = 3
        const val MAX_SCAN = 5000
        const val MAX_TEXT_BYTES = 1 * 1024 * 1024
        const val MAX_NOTE_BYTES = 16 * 1024 * 1024
        const val MAX_FILE_BYTES = 256L * 1024 * 1024
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "avif")
    }
}
