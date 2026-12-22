package com.xnotes.platform.sync

import com.xnotes.core.sync.Folder
import com.xnotes.core.sync.LocalItem
import com.xnotes.core.sync.SyncPaths
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.PdfExports
import java.io.File

/**
 * The explorer's folder as sync's [Folder], over [tree]. What sync changes goes through [host] as
 * the explorer's own changes do: Trash is xnotes Trash, and tabs and tiles follow moves and downloads.
 */
internal class SafFolder(val tree: LocalTree, private val vaultAllowed: () -> Boolean, private val host: () -> SyncHost?) : Folder {

    override fun scan(): Folder.Scan {
        val s = tree.scan(includeVault = vaultAllowed())
        return Folder.Scan(s.items, s.unread, s.empty, s.protectedPaths, s.interruptedMoves)
    }

    override fun md5(path: String): String? = tree.md5(path)

    override fun protectionEpoch(): Long = com.xnotes.platform.VaultFiles.protectionEpoch()

    override fun vaultProtected(path: String): Boolean? = tree.vaultProtected(path)

    override fun vaultMetadataCompatible(path: String, remoteFile: File): Boolean =
        vaultAllowed() && com.xnotes.platform.VaultFiles.withFolderPolicy { tree.mayWriteVaultMetadata(path, remoteFile) }

    override fun linkedFileCompatible(path: String, source: File): Boolean =
        com.xnotes.platform.VaultFiles.withFolderPolicy { allowsVaultFile(path, source) && tree.mayWriteDocument(path, source) }

    private fun allowsVaultFile(path: String, from: File): Boolean {
        val metadata = SyncPaths.kind(path, false, includeVault = true) == SyncPaths.Kind.VAULT
        val sealed = isSealedSnapshot(from)
        if (!vaultAllowed() && (metadata || sealed)) return false
        // A sealed document without its wrapped key cannot be opened on another device.
        if (!metadata && sealed && !tree.hasValidVaultKey()) return false
        return true
    }

    override fun stamp(path: String): LocalItem? = tree.stamp(path)?.let { LocalItem(path, false, it.size, it.modified) }

    override fun snapshot(path: String, to: File): Folder.Snap? = com.xnotes.platform.VaultFiles.withFolderPolicy {
        val uri = tree.uriOf(path) ?: return@withFolderPolicy null
        // An xnotes PDF whose pages are still being drawn goes once the export is in.
        if (DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.PDF && PdfExports.isWaiting(uri)) return@withFolderPolicy null
        val snapshot = tree.snapshot(path, to) ?: return@withFolderPolicy null
        // A folder lock is written before its notes are sealed. Never send one of those
        // still-plaintext notes, and do not send an unreadable or downgraded sealed file.
        if (!allowsVaultFile(path, to) || !tree.mayWriteVaultMetadata(path, to) || !tree.mayWriteDocument(path, to)) {
            to.delete()
            return@withFolderPolicy null
        }
        Folder.Snap(snapshot.md5, snapshot.size, snapshot.modified,
            isSealedSnapshot(to) || SyncPaths.kind(path, false, includeVault = true) == SyncPaths.Kind.VAULT)
    }

    override fun snapshotEncryptedAttachment(path: String, to: File, stopped: () -> Boolean): Folder.Snap? =
        com.xnotes.platform.VaultFiles.withFolderPolicy {
            if (!vaultAllowed() || SyncPaths.kind(path, false) != SyncPaths.Kind.ASSET) return@withFolderPolicy null
            val ticket = com.xnotes.platform.VaultSession.ticket()
            val vault = com.xnotes.platform.VaultSession.borrow(tree.root) ?: return@withFolderPolicy null
            try {
                val result = tree.snapshotEncryptedAttachment(path, to, vault) {
                    stopped() || !vaultAllowed() || com.xnotes.platform.VaultSession.ticket() != ticket
                } ?: return@withFolderPolicy null
                if (!vaultAllowed() || com.xnotes.platform.VaultSession.ticket() != ticket) {
                    to.delete()
                    return@withFolderPolicy null
                }
                val (snap, plainMd5) = result
                Folder.Snap(snap.md5, snap.size, snap.modified, vaultProtected = true, localMd5 = plainMd5)
            } finally {
                vault.close()
            }
        }

    override fun restoreEncryptedAttachment(path: String, from: File, planned: LocalItem?, stopped: () -> Boolean): Folder.Restored? =
        com.xnotes.platform.VaultFiles.withFolderPolicy {
            if (!vaultAllowed() || SyncPaths.kind(path, false) != SyncPaths.Kind.ASSET || !isSealedSnapshot(from)) return@withFolderPolicy null
            val ticket = com.xnotes.platform.VaultSession.ticket()
            val vault = com.xnotes.platform.VaultSession.borrow(tree.root) ?: return@withFolderPolicy null
            var temporary: File? = null
            try {
                val plain = tree.temporaryFile().also { temporary = it }
                val digest = java.security.MessageDigest.getInstance("MD5")
                java.security.DigestOutputStream(plain.outputStream(), digest).use { target ->
                    from.inputStream().use { source ->
                        com.xnotes.core.sync.AttachmentVaultTransfer.decrypt(vault, source, target) {
                            stopped() || !vaultAllowed() || com.xnotes.platform.VaultSession.ticket() != ticket
                        }
                    }
                }
                if (stopped() || !vaultAllowed() || com.xnotes.platform.VaultSession.ticket() != ticket) return@withFolderPolicy null
                val before = tree.stamp(path)
                if (planned == null && before != null || planned != null &&
                    (before == null || before.size != planned.size || before.modified != planned.modified)) return@withFolderPolicy null
                if (before == null) {
                    val (_, landed) = tree.create(path, plain) ?: return@withFolderPolicy null
                    if (SyncPaths.key(landed) != SyncPaths.key(path)) {
                        tree.delete(landed)
                        return@withFolderPolicy null
                    }
                } else {
                    val uri = tree.uriOf(path) ?: return@withFolderPolicy null
                    if (!tree.overwrite(path, plain)) return@withFolderPolicy null
                    host()?.replaced(uri)
                }
                changed(path)
                val stamp = tree.stamp(path) ?: return@withFolderPolicy null
                Folder.Restored(digest.digest().joinToString("") { "%02x".format(it) }, stamp.size, stamp.modified)
            } finally {
                // The local attachment is plaintext too; do not leave the staging copy behind.
                temporary?.let(tree::clearTemporary)
                vault.close()
            }
        }

    override fun readText(path: String): String? = tree.readText(path)

    override fun readMarkdown(path: String, maxBytes: Int): String? =
        com.xnotes.platform.VaultFiles.withFolderPolicy { tree.readMarkdown(path, maxBytes, allowSealed = vaultAllowed()) }

    override fun create(path: String, from: File): Boolean = com.xnotes.platform.VaultFiles.withFolderPolicy {
        if (!allowsVaultFile(path, from) || !tree.mayWriteVaultMetadata(path, from) || !tree.mayWriteDocument(path, from)) return@withFolderPolicy false
        if (SyncPaths.key(path) == SyncPaths.key(SyncPaths.IGNORE_PATH) || isLockMarker(path) ||
            DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.MARKDOWN && isSealedSnapshot(from)) {
            com.xnotes.platform.VaultFiles.protectionChanging()
        }
        val (_, landed) = tree.create(path, from) ?: return@withFolderPolicy false
        // The provider picked a name of its own: the path is taken by something the scan did not see.
        if (SyncPaths.key(landed) != SyncPaths.key(path)) {
            tree.delete(landed)
            return@withFolderPolicy false
        }
        changed(path)
        true
    }

    override fun overwrite(path: String, from: File): Boolean {
        val needsSealing = com.xnotes.platform.VaultFiles.withFolderPolicy { tree.needsCommentSealing(path, from) } ?: return false
        if (!needsSealing) return overwriteUnderPolicy(path, from)
        if (!vaultAllowed()) return false
        val expected = tree.stamp(path) ?: return false
        val uri = tree.uriOf(path) ?: return false
        // Comment protection takes its own lock before the folder-policy lock.
        return host()?.replaceProtectingComments(uri) { overwriteUnderPolicy(path, from, expected) } == true
    }

    private fun overwriteUnderPolicy(path: String, from: File, expected: com.xnotes.core.util.FileStamp? = null): Boolean =
        com.xnotes.platform.VaultFiles.withFolderPolicy {
            if (expected != null && tree.stamp(path) != expected) return@withFolderPolicy false
            if (!allowsVaultFile(path, from) || !tree.mayWriteVaultMetadata(path, from) || !tree.mayWriteDocument(path, from)) return@withFolderPolicy false
            val uri = tree.uriOf(path) ?: return@withFolderPolicy false
            if (SyncPaths.key(path) == SyncPaths.key(SyncPaths.IGNORE_PATH) || isLockMarker(path) ||
                DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.MARKDOWN && isSealedSnapshot(from)) {
                com.xnotes.platform.VaultFiles.protectionChanging()
            }
            val ok = if (DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.PDF) PdfExports.locked(uri) { tree.overwrite(path, from) } else tree.overwrite(path, from)
            if (!ok) return@withFolderPolicy false
            host()?.replaced(uri)
            changed(path)
            true
        }

    private enum class MoveOutcome { MOVED, UNCHANGED, UNCERTAIN }

    override fun move(from: String, to: String): Boolean = com.xnotes.platform.VaultFiles.withFolderPolicy {
        if (SyncPaths.key(from) != SyncPaths.key(to) && tree.stamp(to) != null) return@withFolderPolicy false
        val old = tree.uriOf(from) ?: return@withFolderPolicy false
        if (!vaultAllowed() && tree.vaultProtected(from) != false) return@withFolderPolicy false
        if (!tree.mayMoveDocument(from, to)) return@withFolderPolicy false
        val before = tree.stamp(from) ?: return@withFolderPolicy false
        val crossFolderMarkdown = DocumentKind.ofName(SyncPaths.name(from)) == DocumentKind.MARKDOWN &&
            SyncPaths.key(SyncPaths.parent(from)) != SyncPaths.key(SyncPaths.parent(to))
        val noteMd5 = if (crossFolderMarkdown) tree.md5(from) ?: return@withFolderPolicy false else null
        val references = if (crossFolderMarkdown) {
            val text = tree.readMarkdown(from, 8 * 1024 * 1024, allowSealed = vaultAllowed()) ?: return@withFolderPolicy false
            runCatching { com.xnotes.core.sync.MarkdownAssets.references(from, text) }.getOrNull() ?: return@withFolderPolicy false
        } else emptySet()
        val assets = if (references.isNotEmpty()) {
            // Stop any other upload before placing plaintext assets in the destination.
            com.xnotes.platform.VaultFiles.protectionChanging()
            tree.stageMoveAssets(from, to, references) ?: return@withFolderPolicy false
        } else null
        var outcome = MoveOutcome.UNCHANGED
        try {
            if (tree.stamp(from) != before || noteMd5 != null && tree.md5(from) != noteMd5 || assets?.unchanged() == false) return@withFolderPolicy false
            // An unexpected exception may occur after the provider already moved the note.
            outcome = MoveOutcome.UNCERTAIN
            outcome = moveWithComments(from, to, old)
            outcome == MoveOutcome.MOVED
        } finally {
            when (outcome) {
                MoveOutcome.MOVED -> assets?.commit()
                MoveOutcome.UNCHANGED -> assets?.rollback()
                // Leave the barrier and both copies for recovery when the provider left an uncertain move.
                MoveOutcome.UNCERTAIN -> Unit
            }
        }
    }

    /** Moves a note with its sidecar, retaining both copies if a provider operation fails. */
    private fun moveWithComments(from: String, to: String, old: String): MoveOutcome {
        val comments = tree.commentMoveSource(from)
        if (!comments.readable) return MoveOutcome.UNCHANGED
        val source = comments.path
        if (source == null) {
            val new = tree.move(from, to) ?: return if (tree.stamp(from) != null) MoveOutcome.UNCHANGED else MoveOutcome.UNCERTAIN
            host()?.moved(old, new, SyncPaths.name(to).takeIf { it != SyncPaths.name(from) })
            changed(to)
            return MoveOutcome.MOVED
        }
        val target = SyncPaths.join(SyncPaths.parent(to), com.xnotes.format.CommentSidecar.nameFor(SyncPaths.name(to)))
        val destinationComments = tree.commentMoveSource(to)
        if (!destinationComments.readable || destinationComments.path != null) return MoveOutcome.UNCHANGED
        // Case-only renames cannot safely stage a second sidecar on case-insensitive providers.
        if (SyncPaths.key(source) == SyncPaths.key(target)) return MoveOutcome.UNCHANGED
        val before = tree.stamp(source) ?: return MoveOutcome.UNCHANGED
        val backup = tree.temporaryFile()
        try {
            val snapshot = tree.snapshot(source, backup) ?: return MoveOutcome.UNCHANGED
            val (_, landed) = tree.create(target, backup) ?: return MoveOutcome.UNCHANGED
            if (SyncPaths.key(landed) != SyncPaths.key(target)) {
                tree.delete(landed)
                return MoveOutcome.UNCHANGED
            }
            if (tree.stamp(source) != before || tree.md5(source) != snapshot.md5) {
                tree.delete(target)
                return MoveOutcome.UNCHANGED
            }
            val new = tree.move(from, to)
            if (new == null) {
                return if (tree.stamp(from) != null) {
                    tree.delete(target)
                    MoveOutcome.UNCHANGED
                } else MoveOutcome.UNCERTAIN
            }
            if (tree.stamp(source) != before || tree.md5(source) != snapshot.md5) {
                // Keep both comment copies if rollback fails; the original is never deleted.
                if (tree.move(to, from) != null) {
                    tree.delete(target)
                    return MoveOutcome.UNCHANGED
                }
                host()?.moved(old, new, SyncPaths.name(to).takeIf { it != SyncPaths.name(from) })
                changed(to)
                return MoveOutcome.UNCERTAIN
            }
            // A failed cleanup leaves an extra copy rather than losing the comment.
            tree.delete(source)
            host()?.moved(old, new, SyncPaths.name(to).takeIf { it != SyncPaths.name(from) })
            changed(to)
            return MoveOutcome.MOVED
        } finally {
            tree.clearTemporary(backup)
        }
    }

    override fun delete(path: String): Boolean {
        if (path == SyncPaths.VAULT_KEYS || path == SyncPaths.VAULT_RECOVERY) return false
        if (!vaultAllowed() && tree.vaultProtected(path) != false) return false
        if (isLockMarker(path) || SyncPaths.key(path) == SyncPaths.key(SyncPaths.IGNORE_PATH)) com.xnotes.platform.VaultFiles.protectionChanging()
        val ok = tree.delete(path)
        if (ok) changed(path)
        return ok
    }

    override fun removeIfEmpty(path: String): Boolean = tree.removeIfEmpty(path)

    override fun trash(path: String): Boolean {
        if (path == SyncPaths.VAULT_KEYS || path == SyncPaths.VAULT_RECOVERY) return false
        if (!vaultAllowed() && tree.vaultProtected(path) != false) return false
        if (isLockMarker(path) || SyncPaths.key(path) == SyncPaths.key(SyncPaths.IGNORE_PATH)) com.xnotes.platform.VaultFiles.protectionChanging()
        if (SyncPaths.commentOwner(path) != null || SyncPaths.kind(path, false) == SyncPaths.Kind.ASSET) {
            // Sidecars and attachments may be hidden from the explorer, so its Trash action cannot find them.
            // Keep a copy in xnotes Trash before removing the unchanged local sidecar.
            val temp = tree.temporaryFile()
            try {
                val before = tree.stamp(path) ?: return false
                tree.snapshot(path, temp) ?: return false
                if (!allowsVaultFile(path, temp) || !tree.mayWriteDocument(path, temp)) return false
                if (host()?.keepInTrash(temp, SyncPaths.name(path), SyncPaths.parent(path).split('/').filter { it.isNotEmpty() }) != true) return false
                if (tree.stamp(path) != before) return false
                val ok = tree.delete(path)
                if (ok) changed(path)
                return ok
            } finally {
                temp.delete()
            }
        }
        val uri = tree.uriOf(path) ?: return false
        val ok = host()?.trash(uri) == true
        if (ok) tree.forget(path)
        return ok
    }

    override fun keepInTrash(file: File, path: String): Boolean =
        allowsVaultFile(path, file) && host()?.keepInTrash(file, SyncPaths.name(path), SyncPaths.parent(path).split('/').filter { it.isNotEmpty() }) == true

    override fun isEncryptedAttachment(file: File): Boolean = isSealedSnapshot(file)

    override fun keepLinkedVersionInTrash(file: File, path: String, stopped: () -> Boolean): Boolean {
        if (SyncPaths.kind(path, false) != SyncPaths.Kind.ASSET || !isSealedSnapshot(file)) return keepInTrash(file, path)
        if (!vaultAllowed()) return false
        val ticket = com.xnotes.platform.VaultSession.ticket()
        val vault = com.xnotes.platform.VaultSession.borrow(tree.root) ?: return false
        var temporary: File? = null
        return try {
            val plain = tree.temporaryFile().also { temporary = it }
            file.inputStream().use { source ->
                plain.outputStream().use { target ->
                    com.xnotes.core.sync.AttachmentVaultTransfer.decrypt(vault, source, target) {
                        stopped() || !vaultAllowed() || com.xnotes.platform.VaultSession.ticket() != ticket
                    }
                }
            }
            if (stopped() || !vaultAllowed() || com.xnotes.platform.VaultSession.ticket() != ticket) false
            else host()?.keepInTrash(plain, SyncPaths.name(path), SyncPaths.parent(path).split('/').filter { it.isNotEmpty() }) == true
        } finally {
            temporary?.let(tree::clearTemporary)
            vault.close()
        }
    }

    override fun clearTemporary(file: File) = tree.clearTemporary(file)

    override fun cover(path: String, modified: Long): ByteArray? {
        val name = SyncPaths.name(path)
        val kind = DocumentKind.ofName(name)
        if (kind != DocumentKind.NOTE && kind != DocumentKind.CANVAS) return null
        val uri = tree.uriOf(path) ?: return null
        return host()?.cover(uri, name, modified)
    }

    private fun isLockMarker(path: String): Boolean =
        SyncPaths.name(path) == SyncPaths.VAULT_MARKER && SyncPaths.kind(path, false, includeVault = true) == SyncPaths.Kind.VAULT

    private fun changed(path: String) {
        val h = host() ?: return
        h.changed()
        if (SyncPaths.kind(path, false) == SyncPaths.Kind.TEMPLATE) h.templatesChanged()
    }
}
