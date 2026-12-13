package com.xnotes.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.core.crypt.Vault
import com.xnotes.core.crypt.VaultKeyFile

/**
 * Where the vault lives on disk: its key file in a hidden `.xnotes-vault` folder at the root of the
 * notes folder, so it travels with the notes through whatever syncs them, and the lock markers of
 * locked folders. Locked notes themselves keep their names and extensions; they are told apart by
 * the first bytes of the file ([isLocked]).
 */
object VaultFiles {
    private const val DIR = ".xnotes-vault"
    private const val KEYS = "keys.bin"

    /** A folder holding this file keeps every note saved in it locked. */
    const val FOLDER_MARKER = ".xnotes-folder-lock"

    /** Whether the file at [uri] is a locked note. Reads only its first bytes. */
    fun isLocked(context: Context, uri: String): Boolean = runCatching {
        context.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
            val head = ByteArray(7)
            var n = 0
            while (n < head.size) {
                val got = input.read(head, n, head.size - n)
                if (got < 0) break
                n += got
            }
            n == head.size && Vault.isLocked(head)
        } ?: false
    }.getOrDefault(false)

    /** The vault's key file in the folder [tree], or null when there is none. IO. */
    fun readKeyFile(context: Context, tree: String): VaultKeyFile? = runCatching {
        val treeUri = Uri.parse(tree)
        val root = DocumentsContract.getTreeDocumentId(treeUri)
        val dir = findChild(context, treeUri, root, DIR, directory = true) ?: return null
        val file = findChild(context, treeUri, dir, KEYS, directory = false) ?: return null
        context.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(treeUri, file))
            ?.use { VaultKeyFile.fromBytes(it.readBytes()) }
    }.getOrNull()

    /** Writes [file] as the vault's key file in the folder [tree], creating its folder. IO. */
    fun writeKeyFile(context: Context, tree: String, file: VaultKeyFile): Boolean = runCatching {
        val treeUri = Uri.parse(tree)
        val root = DocumentsContract.getTreeDocumentId(treeUri)
        val resolver = context.contentResolver
        val dir = findChild(context, treeUri, root, DIR, directory = true) ?: run {
            val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, root)
            DocumentsContract.getDocumentId(DocumentsContract.createDocument(resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, DIR) ?: return false)
        }
        val existing = findChild(context, treeUri, dir, KEYS, directory = false)
        val target = if (existing != null) {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, existing)
        } else {
            val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, dir)
            DocumentsContract.createDocument(resolver, parent, "application/octet-stream", KEYS) ?: return false
        }
        resolver.openOutputStream(target, "wt")?.use { it.write(file.toBytes()) } != null
    }.getOrDefault(false)

    /** Whether folder [folderDocId] of [tree] is marked to keep its notes locked. IO. */
    fun folderIsLocked(context: Context, tree: String, folderDocId: String): Boolean = runCatching {
        findChild(context, Uri.parse(tree), folderDocId, FOLDER_MARKER, directory = false) != null
    }.getOrDefault(false)

    /** Marks or unmarks folder [folderDocId] as locked. IO. */
    fun setFolderLocked(context: Context, tree: String, folderDocId: String, locked: Boolean): Boolean = runCatching {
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
    }.getOrDefault(false)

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
