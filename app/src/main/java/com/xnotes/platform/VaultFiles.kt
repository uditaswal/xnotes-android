package com.xnotes.platform

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.core.crypt.NewVault
import com.xnotes.core.crypt.Vault
import com.xnotes.core.crypt.VaultKeyFile
import com.xnotes.core.crypt.VaultFolderPolicy
import com.xnotes.core.util.DocumentKind
import com.xnotes.core.util.copyOver
import java.io.File

/**
 * Where the vault lives on disk: its key file in a hidden `.xnotes-vault` folder at the root of the
 * notes folder, so it travels with the notes through whatever syncs them, and the lock markers of
 * locked folders. Locked notes themselves keep their names and extensions; they are told apart by
 * the first bytes of the file ([isLocked]).
 */
object VaultFiles {
    private const val DIR = ".xnotes-vault"
    private const val KEYS = "keys.bin"
    private const val RECOVERY = "recovery.bin"
    private const val KEY_FILE_LIMIT = 1024

    /** A folder holding this file keeps every note saved in it locked. */
    const val FOLDER_MARKER = ".xnotes-folder-lock"

    /** Whether the file at [uri] is a locked note. Reads only its first bytes. */
    fun isLocked(context: Context, uri: String): Boolean =
        isSealed(context.contentResolver, uri) == true

    /** Null means the file could not be inspected. Background readers must keep its content hidden. */
    internal fun isSealed(resolver: ContentResolver, uri: String): Boolean? = runCatching {
        resolver.openInputStream(Uri.parse(uri))?.use { input ->
            val head = ByteArray(7)
            var n = 0
            while (n < head.size) {
                val got = input.read(head, n, head.size - n)
                if (got < 0) break
                check(got > 0)
                n += got
            }
            n == head.size && Vault.isLocked(head)
        }
    }.getOrNull()

    /**
     * Stages both versions so a failed provider write can restore the original bytes.
     *
     * One of the two is plain text, so they are staged out of backups, overwritten before they
     * are deleted, and a crash's leftovers are cleared on the next rewrite.
     */
    internal fun rewriteNote(
        context: Context,
        uri: String,
        vault: Vault,
        seal: Boolean,
        buffer: Int,
    ): Boolean = folderWrite {
        val resolver = context.contentResolver
        val target = Uri.parse(uri)
        val temporaryDirectory = File(context.noBackupFilesDir, "vault-tmp").apply { mkdirs() }
        val stale = System.currentTimeMillis() - 60 * 60 * 1000L
        temporaryDirectory.listFiles()?.filter { it.lastModified() < stale }?.forEach(::wipe)
        val original = File.createTempFile("vault-original", ".tmp", temporaryDirectory)
        try {
            requireNotNull(resolver.openInputStream(target)).use { input ->
                original.outputStream().use { input.copyTo(it, buffer) }
            }
            val updated = File.createTempFile("vault-updated", ".tmp", temporaryDirectory)
            try {
                original.inputStream().use { input ->
                    updated.outputStream().use { output ->
                        if (seal) vault.lockingStream(output).use { input.copyTo(it, buffer) }
                        else vault.unlockingStream(input).use { it.copyTo(output, buffer) }
                    }
                }
                var opened = false
                val written = runCatching {
                    copyOver(updated, buffer) {
                        resolver.openOutputStream(target, "wt")?.also { opened = true }
                    }
                }.getOrDefault(false)
                if (!written && opened) copyOver(original, buffer) { resolver.openOutputStream(target, "wt") }
                if (written && seal) {
                    StickyWidgetProvider.forgetPin(context, uri)
                    runCatching { NoteSearchIndexer.forgetSealed(context, uri) }
                }
                written
            } finally {
                wipe(updated)
            }
        } finally {
            wipe(original)
        }
    } ?: false

    /** Overwrites [file] with zeros, then deletes it. Best effort: flash storage may keep old blocks. */
    private fun wipe(file: File) {
        runCatching {
            val zeros = ByteArray(64 * 1024)
            java.io.RandomAccessFile(file, "rw").use { out ->
                var left = out.length()
                while (left > 0) {
                    val n = minOf(left, zeros.size.toLong()).toInt()
                    out.write(zeros, 0, n)
                    left -= n
                }
                out.fd.sync()
            }
        }
        file.delete()
    }

    /** The library that granted access to a document. */
    fun treeOf(document: Uri): String? = runCatching {
        DocumentsContract.buildTreeDocumentUri(document.authority ?: return null, DocumentsContract.getTreeDocumentId(document)).toString()
    }.getOrNull()

    private fun vaultDir(context: Context, tree: Uri, create: Boolean): String? {
        val root = DocumentsContract.getTreeDocumentId(tree)
        return findChild(context, tree, root, DIR, directory = true) ?: if (create) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, root)
            DocumentsContract.createDocument(context.contentResolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, DIR)
                ?.let(DocumentsContract::getDocumentId)
        } else null
    }

    private fun read(context: Context, tree: String, name: String): ByteArray? = runCatching {
        val uri = Uri.parse(tree)
        val dir = vaultDir(context, uri, create = false) ?: return null
        val id = findChild(context, uri, dir, name, directory = false) ?: return null
        context.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(uri, id))?.use { input ->
            val bytes = ByteArray(KEY_FILE_LIMIT)
            var count = 0
            while (count < bytes.size) {
                val got = input.read(bytes, count, bytes.size - count)
                if (got <= 0) break
                count += got
            }
            if (count < bytes.size) bytes.copyOf(count) else null
        }
    }.getOrNull()

    private fun write(context: Context, tree: String, name: String, bytes: ByteArray): Boolean = runCatching {
        val uri = Uri.parse(tree)
        val resolver = context.contentResolver
        val dir = vaultDir(context, uri, create = true) ?: return false
        val existing = findChild(context, uri, dir, name, directory = false)
        val parent = DocumentsContract.buildDocumentUriUsingTree(uri, dir)
        val target = existing?.let { DocumentsContract.buildDocumentUriUsingTree(uri, it) }
            ?: DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name) ?: return false
        val previous = if (existing != null) read(context, tree, name) else null
        val saved = runCatching {
            resolver.openOutputStream(target, "wt")?.use { it.write(bytes) }
            read(context, tree, name)?.contentEquals(bytes) == true
        }.getOrDefault(false)
        if (!saved) {
            if (previous != null) resolver.openOutputStream(target, "wt")?.use { it.write(previous) }
            else if (existing == null) DocumentsContract.deleteDocument(resolver, target)
        }
        saved
    }.getOrDefault(false)

    fun hasKeyFile(context: Context, tree: String): Boolean = runCatching {
        val uri = Uri.parse(tree)
        val dir = vaultDir(context, uri, create = false) ?: return false
        findChild(context, uri, dir, KEYS, directory = false) != null
    }.getOrDefault(false)

    fun readKeyFile(context: Context, tree: String): VaultKeyFile? =
        runCatching { read(context, tree, KEYS)?.let { VaultKeyFile.fromBytes(it) } }.getOrNull()

    /** Saves a verified new vault without replacing one that already exists. IO. */
    @Synchronized
    fun create(context: Context, tree: String, made: NewVault): Boolean =
        !hasKeyFile(context, tree) &&
            write(context, tree, RECOVERY, made.recoveryCopy) &&
            write(context, tree, KEYS, made.keyFile.toBytes())

    /** Updates the password wrapper if the key file still matches the one authenticated. IO. */
    @Synchronized
    fun changePassword(context: Context, tree: String, old: VaultKeyFile, updated: VaultKeyFile): Boolean =
        read(context, tree, KEYS)?.contentEquals(old.toBytes()) == true &&
            write(context, tree, KEYS, updated.toBytes())

    fun readRecoveryCopy(context: Context, tree: String): ByteArray? = read(context, tree, RECOVERY)

    @Synchronized
    fun writeRecoveryCopy(context: Context, tree: String, file: VaultKeyFile, copy: ByteArray): Boolean =
        readKeyFile(context, tree)?.byRecovery?.contentEquals(file.byRecovery) == true &&
            write(context, tree, RECOVERY, copy)

    /** A plaintext PDF is usable only when its entire folder policy is readable and unmarked. */
    internal fun plainPdfAllowed(context: Context, uri: String): Boolean = runCatching {
        requirePlainAllowed(context, Uri.parse(uri))
        true
    }.getOrDefault(false)

    /** Whether folder [folderDocId] of [tree] is marked to keep its notes locked. IO. */
    fun folderIsLocked(context: Context, tree: String, folderDocId: String): Boolean = runCatching {
        findChild(context, Uri.parse(tree), folderDocId, FOLDER_MARKER, directory = false) != null
    }.getOrDefault(false)

    /**
     * Requires a fully resolved, unmarked ancestor path before exposing plaintext.
     * Call while holding [withFolderPolicy] so a marker cannot change locally.
     */
    internal fun requirePlainAllowed(context: Context, document: Uri) {
        val tree = treeOf(document)
        if (tree == null) {
            requireExternalPlainAllowed(context, document)
            return
        }
        val treeUri = Uri.parse(tree)
        val root = DocumentsContract.getTreeDocumentId(treeUri)
        val id = DocumentsContract.getDocumentId(document)
        val path = folderPath(context, tree, id)
        check(path.firstOrNull() == id && path.lastOrNull() == root && id != root) {
            "The document's folder policy could not be determined."
        }
        for (parent in path.drop(1)) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parent)
            val cursor = context.contentResolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
                null, null, null,
            ) ?: error("The folder policy could not be read.")
            cursor.use {
                while (it.moveToNext()) {
                    check(it.getString(0) != FOLDER_MARKER ||
                        it.getString(1) == DocumentsContract.Document.MIME_TYPE_DIR
                    ) { "Remove the parent folder lock first." }
                }
            }
        }
    }

    /** External grants have no tree component; still honour any library policy we can resolve. */
    private fun requireExternalPlainAllowed(context: Context, document: Uri) {
        if (document.scheme == "file") {
            val privateRoot = context.dataDir.canonicalFile
            var parent = File(checkNotNull(document.path)).canonicalFile.parentFile
            while (parent != null) {
                check(parent.listFiles()?.none { it.name == FOLDER_MARKER && !it.isDirectory } == true) {
                    "The document's folder policy could not be determined or is locked."
                }
                if (parent == privateRoot) break
                parent = parent.parentFile
            }
            return
        }
        check(document.scheme == "content") { "Unsupported document address." }
        if (!DocumentsContract.isDocumentUri(context, document)) return
        val id = DocumentsContract.getDocumentId(document)
        val trees = context.contentResolver.persistedUriPermissions.map { it.uri } +
            AppStorageDocumentsProvider.treeUri(context)
        for (candidate in trees.distinct()) {
            if (candidate.authority != document.authority || !DocumentsContract.isTreeUri(candidate)) continue
            val root = DocumentsContract.getTreeDocumentId(candidate)
            val path = folderPath(context, candidate.toString(), id)
            if (root in path) {
                requirePlainAllowed(context, DocumentsContract.buildDocumentUriUsingTree(candidate, id))
                return
            }
            // An opaque ID is safe to classify as external only when the provider supplies
            // its full ancestry. An unavailable lookup must not bypass a known library lock.
            val actual = DocumentsContract.findDocumentPath(context.contentResolver, document)?.path
            check(actual != null && root !in actual) { "The document's folder policy could not be determined." }
        }
    }

    /** Folder policy includes marked ancestors, including providers with opaque document IDs. */
    fun folderOrAncestorLocked(context: Context, tree: String, folderDocId: String, excluding: String? = null): Boolean {
        if (folderDocId.isEmpty()) return false
        val ids = folderPath(context, tree, folderDocId)
        return ids.any { it != excluding && folderIsLocked(context, tree, it) }
    }

    /** Returns ancestors of a file in its tree, nearest parent first. */
    fun ancestors(context: Context, tree: String, uri: Uri): List<String> {
        val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return emptyList()
        return folderPath(context, tree, id).drop(1)
    }

    private fun folderPath(context: Context, tree: String, documentId: String): List<String> {
        val treeUri = Uri.parse(tree)
        val root = DocumentsContract.getTreeDocumentId(treeUri)
        val document = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        val providerPath = runCatching {
            DocumentsContract.findDocumentPath(context.contentResolver, document)?.path
        }.getOrNull()
        if (providerPath != null && root in providerPath) {
            return providerPath.dropWhile { it != root }.asReversed()
        }
        return buildList {
            var id = documentId
            while (true) {
                add(id)
                if (id == root) break
                val parent = when {
                    '/' in id -> id.substringBeforeLast('/')
                    ':' in id && root == id.substringBefore(':') + ":" -> root
                    else -> break
                }
                if (parent == id) break
                id = parent
            }
        }
    }

    private val folderWrites = Any()
    private val protectionVersion = java.util.concurrent.atomic.AtomicLong()

    /** Changes whenever a local lock or sync exclusion can change upload eligibility. */
    internal fun protectionEpoch(): Long = protectionVersion.get()

    /** Invalidates in-flight uploads before a protection or exclusion change. */
    internal fun protectionChanging() { protectionVersion.incrementAndGet() }

    /** Keep the protection decision and the write together, preserving provider failures. */
    internal fun <T> withFolderPolicy(write: () -> T): T = synchronized(folderWrites, write)

    /** Orders a folder-marker change and a transfer so the transfer sees the active policy. */
    internal fun <T> folderWrite(write: () -> T): T? {
        protectionChanging()
        return synchronized(folderWrites) {
            protectionChanging()
            runCatching(write).getOrNull()
        }
    }

    /** A raw provider transfer into a marked folder must already carry sealed note bytes. */
    internal fun allowsRawTransfer(context: Context, tree: String, parent: String, uri: String, name: String, folder: Boolean): Boolean {
        val locked = policyLocked(context, tree, parent) ?: return false
        if (!locked) return true
        val sameVault = treeOf(Uri.parse(uri)) == tree
        val pdf = DocumentKind.ofName(name) == DocumentKind.PDF ||
            runCatching { context.contentResolver.getType(Uri.parse(uri)) == "application/pdf" }.getOrDefault(true)
        val kindName = if (pdf) "document.pdf" else name
        val sealed = if (!folder && DocumentKind.ofName(kindName) != null && sameVault) isSealed(context.contentResolver, uri) else null
        return VaultFolderPolicy.allowsTransfer(kindName, folder, sameVault, sealed)
    }

    internal enum class FolderCheck { MARKED, CONTAINS_PLAIN_PDF, UNAVAILABLE }

    internal data class FolderPdf(val uri: String, val sealed: Boolean)

    /** Reads every descendant, including hidden folders. Provider failures abort the scan. */
    internal fun folderPdfs(context: Context, tree: String, folderDocId: String): List<FolderPdf> {
        val treeUri = Uri.parse(tree)
        val resolver = context.contentResolver
        val pending = ArrayDeque<String>().apply { add(folderDocId) }
        val seen = HashSet<String>()
        val pdfs = ArrayList<FolderPdf>()
        while (pending.isNotEmpty()) {
            val id = pending.removeLast()
            if (!seen.add(id)) continue
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, id)
            requireNotNull(resolver.query(children, arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            ), null, null, null)).use { cursor ->
                while (cursor.moveToNext()) {
                    val child = requireNotNull(cursor.getString(0))
                    val name = requireNotNull(cursor.getString(1))
                    val mime = requireNotNull(cursor.getString(2))
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) pending.add(child)
                    else if (DocumentKind.ofName(name) == DocumentKind.PDF || mime.equals("application/pdf", true)) {
                        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, child).toString()
                        pdfs.add(FolderPdf(uri, requireNotNull(isSealed(resolver, uri))))
                    }
                }
            }
        }
        return pdfs
    }

    /** Rechecks the folder under the write lock before creating its marker. IO. */
    internal fun markFolderSafely(context: Context, tree: String, folderDocId: String): FolderCheck =
        withFolderPolicy {
            runCatching {
                if (folderPdfs(context, tree, folderDocId).any { !it.sealed }) {
                    FolderCheck.CONTAINS_PLAIN_PDF
                } else if (writeFolderMarker(context, tree, folderDocId, true)) {
                    FolderCheck.MARKED
                } else FolderCheck.UNAVAILABLE
            }.getOrDefault(FolderCheck.UNAVAILABLE)
        }

    /** A failed or incomplete provider lookup must never allow a plaintext write. */
    private fun policyLocked(context: Context, tree: String, parent: String): Boolean? = runCatching {
        val treeUri = Uri.parse(tree)
        val root = DocumentsContract.getTreeDocumentId(treeUri)
        val path = folderPath(context, tree, parent)
        check(root in path)
        path.any { id ->
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, id)
            requireNotNull(context.contentResolver.query(children, arrayOf(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            ), null, null, null)).use { cursor ->
                var found = false
                while (cursor.moveToNext()) {
                    if (cursor.getString(0) == FOLDER_MARKER &&
                        cursor.getString(1) != DocumentsContract.Document.MIME_TYPE_DIR) found = true
                }
                found
            }
        }
    }.getOrNull()

    /** Whether a new plaintext PDF may be created in this folder. IO. */
    fun allowsPlainPdf(context: Context, tree: String, parent: String): Boolean =
        policyLocked(context, tree, parent) == false

    /** Check the library grant as well when a picker returns a narrower tree within it. */
    internal fun allowsPlainPdfDestination(context: Context, destination: Uri, library: String?): Boolean {
        val selected = runCatching { DocumentsContract.getTreeDocumentId(destination) }.getOrNull() ?: return false
        val libraryUri = library?.let(Uri::parse)
        if (library != null && libraryUri != null && libraryUri.authority == destination.authority) {
            val root = runCatching { DocumentsContract.getTreeDocumentId(libraryUri) }.getOrNull()
            if (root != null && root in folderPath(context, library, selected)) {
                return allowsPlainPdf(context, library, selected)
            }
        }
        return allowsPlainPdf(context, destination.toString(), selected)
    }

    /** Marks or unmarks folder [folderDocId] as locked. IO. */
    fun setFolderLocked(context: Context, tree: String, folderDocId: String, locked: Boolean): Boolean =
        if (locked) markFolderSafely(context, tree, folderDocId) == FolderCheck.MARKED
        else writeFolderMarker(context, tree, folderDocId, false)

    private fun writeFolderMarker(context: Context, tree: String, folderDocId: String, locked: Boolean): Boolean = folderWrite {
        val treeUri = Uri.parse(tree)
        val existing = findChild(context, treeUri, folderDocId, FOLDER_MARKER, directory = false)
        when {
            locked && existing == null -> {
                val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, folderDocId)
                DocumentsContract.createDocument(context.contentResolver, parent, "application/octet-stream", FOLDER_MARKER) != null
            }
            !locked && existing != null ->
                DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(treeUri, existing))
            else -> true
        }
    } ?: false

    private fun findChild(context: Context, tree: Uri, parentDocId: String, name: String, directory: Boolean): String? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
        return context.contentResolver.query(
            children,
            arrayOf(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            ),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val isDir = c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                if (isDir == directory && c.getString(0) == name) return@use c.getString(1)
            }
            null
        }
    }
}
