package com.xnotes.platform.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.xnotes.core.sync.LocalItem
import com.xnotes.core.sync.SyncPaths
import com.xnotes.core.util.DocumentKind
import com.xnotes.core.util.FileStamp
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * The folder the explorer browses, as sync reads and writes it: through the Storage Access Framework,
 * by paths relative to its top. The ids a scan meets are kept, so later calls find a path at once.
 */
class LocalTree(context: Context, val root: String) {

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    val tree: Uri = Uri.parse(root)
    val rootId: String = DocumentsContract.getTreeDocumentId(tree)

    private val ids = ConcurrentHashMap<String, String>()

    /** The path each id met was at, as written there: [ids] keys fold case. */
    private val paths = ConcurrentHashMap<String, String>()

    private fun learn(path: String, id: String) {
        ids[SyncPaths.key(path)] = id
        paths[id] = path
    }

    /** What a scan found, and the folders it could not read: what is missing under those is not known to be gone. [empty]: the top folder listed nothing at all. */
    class Scan(val items: List<LocalItem>, val unread: List<String>, val empty: Boolean = false,
        val protectedPaths: Set<String> = emptySet(), val interruptedMoves: List<String> = emptyList()) {
        val byKey: Map<String, LocalItem> = items.associateBy { SyncPaths.key(it.path) }
    }

    /** A file copied aside before it is sent, with the hash of exactly those bytes. */
    class Snap(val file: File, val md5: String, val size: Long, val modified: Long)

    /** Everything sync cares about under the top folder. One query per folder; IO. */
    fun scan(includeVault: Boolean = false): Scan {
        ids.clear()
        paths.clear()
        val items = ArrayList<LocalItem>()
        val unread = ArrayList<String>()
        val protectedPaths = HashSet<String>()
        val interruptedMoves = ArrayList<String>()
        val stack = ArrayDeque<Triple<String, String, Boolean>>().apply { addLast(Triple(rootId, "", false)) }
        val seen = HashSet<String>()
        var empty = false
        while (stack.isNotEmpty()) {
            val (id, path, inheritedLock) = stack.removeLast()
            if (!seen.add(id)) continue
            val rows = children(id)
            if (rows == null) {
                unread += path
                continue
            }
            if (id == rootId && rows.isEmpty()) empty = true
            // An interrupted attachment move must not expose its staged plaintext copies.
            if (rows.any { !it.dir && it.name.equals(MOVE_BARRIER, ignoreCase = true) }) {
                unread += path
                interruptedMoves += path
                continue
            }
            val locked = inheritedLock || rows.any { !it.dir && it.name == com.xnotes.platform.VaultFiles.FOLDER_MARKER }
            for (row in rows) {
                val p = SyncPaths.join(path, row.name)
                val kind = SyncPaths.kind(p, row.dir, includeVault = includeVault)
                if (!SyncPaths.synced(kind)) continue
                if (!row.dir && (kind == SyncPaths.Kind.DOCUMENT || kind == SyncPaths.Kind.COMMENT)) {
                    val sealed = com.xnotes.platform.VaultFiles.isSealed(resolver, docUri(row.id))
                    if (sealed == null) { unread += p; continue }
                    if (kind == SyncPaths.Kind.COMMENT) {
                        val owner = SyncPaths.commentOwner(p) ?: continue
                        val note = rows.singleOrNull { !it.dir && it.name.equals(SyncPaths.name(owner), ignoreCase = true) }
                            ?.takeIf { it.name == SyncPaths.name(owner) }
                        val noteSealed = note?.let { com.xnotes.platform.VaultFiles.isSealed(resolver, docUri(it.id)) }
                        // A protection transition is not complete until note and comments agree.
                        if (noteSealed == null || sealed != noteSealed || locked && !sealed) { unread += p; continue }
                    }
                    if (sealed || locked) {
                        protectedPaths += p
                        if (!includeVault) { unread += p; continue }
                    }
                }
                learn(p, row.id)
                items += LocalItem(p, row.dir, row.size, row.modified)
                if (row.dir) stack.addLast(Triple(row.id, p, locked))
            }
        }
        return Scan(items, unread, empty, protectedPaths, interruptedMoves)
    }

    fun temporaryFile(): File = File.createTempFile("sync-linked-", ".tmp", appContext.cacheDir)

    /** Removes a temporary plaintext copy after a vault transfer. */
    fun clearTemporary(file: File) {
        runCatching {
            val zero = ByteArray(64 * 1024)
            java.io.RandomAccessFile(file, "rw").use { out ->
                var left = out.length()
                while (left > 0) {
                    val count = minOf(left, zero.size.toLong()).toInt()
                    out.write(zero, 0, count)
                    left -= count
                }
                out.fd.sync()
            }
        }
        file.delete()
    }

    private class Row(val id: String, val name: String, val dir: Boolean, val size: Long, val modified: Long)

    /** Protection of a local note or metadata file; unreadable files fail closed. */
    fun vaultProtected(path: String): Boolean? {
        if (SyncPaths.kind(path, false, includeVault = true) == SyncPaths.Kind.VAULT) return true
        if (DocumentKind.ofName(SyncPaths.name(path)) == null && SyncPaths.commentOwner(path) == null) return false
        val uri = uriOf(path) ?: return null
        val type = runCatching { resolver.getType(Uri.parse(uri)) }.getOrNull()
        if (type == Document.MIME_TYPE_DIR) return false
        return com.xnotes.platform.VaultFiles.isSealed(resolver, uri)
    }

    /** [id]'s children, or null when they could not be listed. */
    private fun children(id: String): List<Row>? = runCatching {
        resolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED),
            null, null, null,
        )?.use { c ->
            val out = ArrayList<Row>()
            while (c.moveToNext()) {
                val childId = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                out += Row(childId, name, c.getString(2) == Document.MIME_TYPE_DIR, if (c.isNull(3)) 0L else c.getLong(3), if (c.isNull(4)) 0L else c.getLong(4))
            }
            out
        }
    }.getOrNull()

    // --- paths and ids ---

    fun docUri(id: String): String = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()

    /** The document id at [path], from the last scan or by walking down to it; null when there is none. */
    fun idOf(path: String): String? {
        if (path.isEmpty()) return rootId
        ids[SyncPaths.key(path)]?.let { return it }
        var at = rootId
        var walked = ""
        for (name in path.split('/')) {
            walked = SyncPaths.join(walked, name)
            val row = children(at)?.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
            walked = SyncPaths.join(SyncPaths.parent(walked), row.name)
            at = row.id
            learn(walked, at)
        }
        return at
    }

    fun uriOf(path: String): String? = idOf(path)?.let(::docUri)

    /** Where the document at [uri] lies under the top folder; null outside it. */
    fun pathOf(uri: String): String? {
        val u = Uri.parse(uri)
        if (u.authority != tree.authority) return null
        val id = runCatching { DocumentsContract.getDocumentId(u) }.getOrNull() ?: return null
        if (id == rootId) return ""
        // Path-like ids (the device's storage, the app's own) carry the path; others are looked up.
        val prefix = if (rootId.endsWith(":") || rootId.endsWith("/")) rootId else "$rootId/"
        if (id.startsWith(prefix)) return id.substring(prefix.length)
        return paths[id]
    }

    // --- reading ---

    fun stamp(path: String): FileStamp? {
        val uri = uriOf(path) ?: return null
        return runCatching {
            resolver.query(Uri.parse(uri), arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                if (!c.moveToFirst()) null else FileStamp(if (c.isNull(0)) -1L else c.getLong(0), if (c.isNull(1)) -1L else c.getLong(1))
            }
        }.getOrNull()
    }

    fun md5(path: String): String? {
        val uri = uriOf(path) ?: return null
        return runCatching {
            resolver.openInputStream(Uri.parse(uri))?.use { input ->
                val md = MessageDigest.getInstance("MD5")
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
                hex(md.digest())
            }
        }.getOrNull()
    }

    fun readText(path: String): String? = uriOf(path)?.let { uri ->
        runCatching { resolver.openInputStream(Uri.parse(uri))?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
    }

    /** A bounded, stable read for attachment ownership. Locked notes require the live vault session. */
    fun readMarkdown(path: String, maxBytes: Int, allowSealed: Boolean = false): String? = runCatching {
        val uri = uriOf(path) ?: return@runCatching null
        val before = stamp(path) ?: return@runCatching null
        val sealed = com.xnotes.platform.VaultFiles.isSealed(resolver, uri) ?: return@runCatching null
        if (sealed && !allowSealed) return@runCatching null
        val ticket = com.xnotes.platform.VaultSession.ticket()
        val vault = if (sealed) com.xnotes.platform.VaultSession.borrow(root) ?: return@runCatching null else null
        try {
            val bytes = resolver.openInputStream(Uri.parse(uri))?.use { raw ->
                val input = if (vault != null) vault.unlockingStream(raw) else raw
                input.use { stream ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16384)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        if (count == 0 || count > maxBytes - out.size()) return@runCatching null
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                }
            } ?: return@runCatching null
            try {
                if (stamp(path) != before || com.xnotes.platform.VaultFiles.isSealed(resolver, uri) != sealed ||
                    sealed && com.xnotes.platform.VaultSession.ticket() != ticket) return@runCatching null
                com.xnotes.core.util.TextDecoding.decode(bytes)
            } finally {
                bytes.fill(0)
            }
        } finally {
            vault?.close()
        }
    }.getOrNull()

    /**
     * Copies the file at [path] into [to], hashing it on the way. Null when it could not be read, or
     * changed while it was copied (an autosave landing), or a note's copy is not a whole zip.
     */
    fun snapshot(path: String, to: File): Snap? {
        val uri = uriOf(path) ?: return null
        val before = stamp(path) ?: return null
        val md5 = runCatching {
            resolver.openInputStream(Uri.parse(uri))?.use { input ->
                FileOutputStream(to).use { out ->
                    val md = MessageDigest.getInstance("MD5")
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                    hex(md.digest())
                }
            }
        }.getOrNull() ?: return null.also { to.delete() }
        val after = stamp(path)
        if (after != before) return null.also { to.delete() }
        val kind = DocumentKind.ofName(SyncPaths.name(path))
        if (kind == DocumentKind.NOTE || kind == DocumentKind.CANVAS) {
            // Sealed notes are vault streams, not zip files. Inspect the staged bytes rather than
            // the source, so a lock or unlock racing the copy cannot change what we validate.
            val whole = isSealedSnapshot(to) || runCatching {
                FileInputStream(to).use { com.xnotes.format.ZipTail.read(it.channel) } != null
            }.getOrDefault(false)
            if (!whole) return null.also { to.delete() }
        }
        return Snap(to, md5, before.size, before.modified)
    }

    /** Stages an encrypted attachment without writing its plaintext to a temporary file. */
    fun snapshotEncryptedAttachment(path: String, to: File, vault: com.xnotes.core.crypt.Vault, stopped: () -> Boolean): Pair<Snap, String>? {
        val uri = uriOf(path) ?: return null
        val before = stamp(path) ?: return null
        val plainDigest = MessageDigest.getInstance("MD5")
        val encryptedDigest = MessageDigest.getInstance("MD5")
        val ok = runCatching {
            val input = resolver.openInputStream(Uri.parse(uri)) ?: return@runCatching false
            java.security.DigestInputStream(input, plainDigest).use { source ->
                val target = java.security.DigestOutputStream(FileOutputStream(to), encryptedDigest)
                com.xnotes.core.sync.AttachmentVaultTransfer.encrypt(vault, source, target, stopped)
            }
            !stopped() && stamp(path) == before
        }.getOrDefault(false)
        if (!ok) return null.also { to.delete() }
        return Snap(to, hex(encryptedDigest.digest()), before.size, before.modified) to hex(plainDigest.digest())
    }

    // --- writing ---

    /** The folder at [path], made with any missing above it; its id, or null. */
    fun ensureFolder(path: String): String? {
        if (path.isEmpty()) return rootId
        idOf(path)?.let { return it }
        val parent = ensureFolder(SyncPaths.parent(path)) ?: return null
        val made = runCatching {
            DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), Document.MIME_TYPE_DIR, SyncPaths.name(path))
        }.getOrNull() ?: return null
        val id = DocumentsContract.getDocumentId(made)
        learn(path, id)
        return id
    }

    /**
     * A new file at [path] holding [from]. The provider may pick a name of its own when that one is
     * taken, so the path it landed at comes back with its uri; null when it could not be made.
     */
    fun create(path: String, from: File): Pair<String, String>? {
        val parent = ensureFolder(SyncPaths.parent(path)) ?: return null
        val name = SyncPaths.name(path)
        val mime = if (DocumentKind.ofName(name) == DocumentKind.PDF) "application/pdf" else "application/octet-stream"
        val made = runCatching {
            DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), mime, name)
        }.getOrNull() ?: return null
        val ok = runCatching { com.xnotes.core.util.copyOver(from, COPY_BUFFER) { resolver.openOutputStream(made, "wt") } }.getOrDefault(false)
        if (!ok) {
            runCatching { DocumentsContract.deleteDocument(resolver, made) }
            return null
        }
        val landed = displayName(made.toString()) ?: name
        val landedPath = SyncPaths.join(SyncPaths.parent(path), landed)
        learn(landedPath, DocumentsContract.getDocumentId(made))
        return made.toString() to landedPath
    }

    /** A readable wrapped key must exist before sealed notes can move. */
    fun hasValidVaultKey(): Boolean = runCatching {
        val uri = uriOf(SyncPaths.VAULT_KEYS) ?: return@runCatching false
        val bytes = readVaultMetadata(uri) ?: return@runCatching false
        com.xnotes.core.crypt.VaultKeyFile.fromBytes(bytes)
        true
    }.getOrDefault(false)

    /** Validate an incoming vault file without replacing a different local vault. */
    fun mayWriteVaultMetadata(path: String, source: File): Boolean = runCatching {
        if (SyncPaths.kind(path, false, includeVault = true) != SyncPaths.Kind.VAULT) return@runCatching true
        val existing = uriOf(path)
        when {
            path == SyncPaths.VAULT_KEYS -> {
                if (source.length() !in 1L..1024L) return@runCatching false
                val incoming = com.xnotes.core.crypt.VaultKeyFile.fromBytes(source.readBytes())
                if (existing == null) return@runCatching noLocalSealedNotes()
                val old = readVaultMetadata(existing) ?: return@runCatching false
                if (old.size > 1024) return@runCatching false
                val current = com.xnotes.core.crypt.VaultKeyFile.fromBytes(old)
                current.byRecovery.contentEquals(incoming.byRecovery)
            }
            path == SyncPaths.VAULT_RECOVERY -> {
                if (source.length() !in 1L..1024L || uriOf(SyncPaths.VAULT_KEYS) == null) return@runCatching false
                if (existing == null) return@runCatching true
                val old = readVaultMetadata(existing) ?: return@runCatching false
                old.size <= 1024 && old.contentEquals(source.readBytes())
            }
            SyncPaths.name(path) == SyncPaths.VAULT_MARKER -> {
                if (source.length() != 0L) return@runCatching false
                if (existing != null) return@runCatching true
                val parent = idOf(SyncPaths.parent(path)) ?: return@runCatching true
                noPlainDocuments(parent)
            }
            else -> false
        }
    }.getOrDefault(false)

    private fun readVaultMetadata(uri: String): ByteArray? = runCatching {
        resolver.openInputStream(Uri.parse(uri))?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(256)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0 || out.size() + count > 1024) return@runCatching null
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
    }.getOrNull()

    /** A newly restored key must not silently replace a missing key for other local sealed notes. */
    private fun noLocalSealedNotes(): Boolean = walkDocuments(rootId) { uri ->
        com.xnotes.platform.VaultFiles.isSealed(resolver, uri) == false
    }

    /** A remotely locked folder cannot adopt a marker while local notes are still plaintext. */
    private fun noPlainDocuments(parent: String): Boolean = walkDocuments(parent) { uri ->
        com.xnotes.platform.VaultFiles.isSealed(resolver, uri) == true
    }

    private fun walkDocuments(parent: String, accept: (String) -> Boolean): Boolean {
        val pending = ArrayDeque<String>().apply { add(parent) }
        val seen = HashSet<String>()
        while (pending.isNotEmpty()) {
            val id = pending.removeLast()
            if (!seen.add(id)) continue
            val rows = children(id) ?: return false
            for (row in rows) {
                if (row.name.startsWith(".")) continue
                if (row.dir) pending.add(row.id)
                else if (DocumentKind.ofName(row.name) != null && !accept(docUri(row.id))) return false
            }
        }
        return true
    }

    /** Whether sealing an incoming Markdown note must first protect its local comments. */
    fun needsCommentSealing(path: String, source: File): Boolean? {
        if (DocumentKind.ofName(SyncPaths.name(path)) != DocumentKind.MARKDOWN || !isSealedSnapshot(source)) return false
        if (uriOf(path) == null) return false
        val parent = idOf(SyncPaths.parent(path)) ?: return null
        val rows = children(parent) ?: return null
        val name = com.xnotes.format.CommentSidecar.nameFor(SyncPaths.name(path))
        val matches = rows.filter { !it.dir && it.name.equals(name, ignoreCase = true) }
        if (matches.size > 1) return null
        val sidecar = matches.singleOrNull() ?: return false
        if (sidecar.name != name) return null
        return com.xnotes.platform.VaultFiles.isSealed(resolver, docUri(sidecar.id))?.not()
    }

    /** Checks a download against every local ancestor and the existing file, failing closed on a read error. */
    fun mayWriteDocument(path: String, source: File): Boolean {
        val owner = SyncPaths.commentOwner(path)
        if (owner != null) {
            val note = uriOf(owner) ?: return false
            val noteSealed = com.xnotes.platform.VaultFiles.isSealed(resolver, note) ?: return false
            val sealed = isSealedSnapshot(source)
            if (noteSealed != sealed) return false
            val existing = uriOf(path)
            val wasSealed = existing?.let { com.xnotes.platform.VaultFiles.isSealed(resolver, it) }
            return checkIncomingFolder(path, sealed, wasSealed, existing != null)
        }
        if (DocumentKind.ofName(SyncPaths.name(path)) == null) return true
        val sealed = isSealedSnapshot(source)
        if (sealed && DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.PDF) return false
        val existing = uriOf(path)
        val wasSealed = existing?.let { com.xnotes.platform.VaultFiles.isSealed(resolver, it) }
        // A typed note's comments live separately. Do not replace the note with a sealed
        // version while its local comment sidecar would remain plaintext.
        if (sealed && existing != null && DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.MARKDOWN) {
            val parent = idOf(SyncPaths.parent(path)) ?: return false
            val rows = children(parent) ?: return false
            val expected = com.xnotes.format.CommentSidecar.nameFor(SyncPaths.name(path))
            val matches = rows.filter { !it.dir && it.name.equals(expected, ignoreCase = true) }
            if (matches.size > 1 || matches.any { it.name != expected }) return false
            val sidecar = matches.singleOrNull()
            if (sidecar != null && com.xnotes.platform.VaultFiles.isSealed(resolver, docUri(sidecar.id)) != true) return false
        }
        return checkIncomingFolder(path, sealed, wasSealed, existing != null)
    }

    private fun checkIncomingFolder(path: String, sealed: Boolean, wasSealed: Boolean?, exists: Boolean): Boolean {
        var id = rootId
        val parents = SyncPaths.parent(path).split('/').filter { it.isNotEmpty() }
        for (index in 0..parents.size) {
            val rows = children(id) ?: return false
            if (rows.any { !it.dir && it.name == com.xnotes.platform.VaultFiles.FOLDER_MARKER }) {
                return com.xnotes.core.sync.IncomingDocumentPolicy.allows(sealed, wasSealed, exists, true)
            }
            if (index == parents.size) break
            val next = rows.firstOrNull { it.name.equals(parents[index], ignoreCase = true) }
                ?: return com.xnotes.core.sync.IncomingDocumentPolicy.allows(sealed, wasSealed, exists, false)
            if (!next.dir) return false
            id = next.id
        }
        return com.xnotes.core.sync.IncomingDocumentPolicy.allows(sealed, wasSealed, exists, false)
    }

    /** Puts [from]'s bytes in place of the file at [path]. */
    fun overwrite(path: String, from: File): Boolean {
        val uri = uriOf(path) ?: return false
        return runCatching { com.xnotes.core.util.copyOver(from, COPY_BUFFER) { resolver.openOutputStream(Uri.parse(uri), "wt") } }.getOrDefault(false)
    }

    /** One attachment copy made while a Markdown note moves. */
    internal data class StagedCopy(val path: String, val md5: String)
    internal data class MoveSource(val path: String, val stamp: FileStamp, val md5: String)

    /** A barrier keeps partially staged attachments out of sync if a move is interrupted. */
    internal inner class AssetMoveStage(
        private val markerUri: Uri,
        private val copies: List<StagedCopy>,
        private val sources: List<MoveSource>,
    ) {
        fun unchanged(): Boolean = sources.all { stamp(it.path) == it.stamp && md5(it.path) == it.md5 }

        /** Only remove the barrier after the note is safely at its destination. */
        fun commit(): Boolean = runCatching { DocumentsContract.deleteDocument(resolver, markerUri) }.getOrDefault(false)

        /** Remove only unchanged copies. If cleanup fails, the barrier remains. */
        fun rollback(): Boolean {
            var cleaned = true
            for (copy in copies.asReversed()) {
                if (md5(copy.path) != copy.md5 || !delete(copy.path)) cleaned = false
            }
            return cleaned && commit()
        }

    }

    /** Copies referenced assets before a cross-folder move; originals remain for shared notes. */
    internal fun stageMoveAssets(from: String, to: String, references: Set<String>): AssetMoveStage? {
        if (references.isEmpty()) return null
        val destination = SyncPaths.parent(to)
        val parent = ensureFolder(destination) ?: return null
        val rows = children(parent) ?: return null
        if (rows.any { it.name.equals(MOVE_BARRIER, ignoreCase = true) }) return null
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(tree, parent)
        val marker = runCatching { DocumentsContract.createDocument(resolver, parentUri, "application/octet-stream", MOVE_BARRIER) }.getOrNull() ?: return null
        if (displayName(marker.toString()) != MOVE_BARRIER) {
            runCatching { DocumentsContract.deleteDocument(resolver, marker) }
            return null
        }
        val copies = ArrayList<StagedCopy>()
        val sources = ArrayList<MoveSource>()
        var completed = false
        try {
            val origin = SyncPaths.parent(from)
            for (source in references.sorted()) {
                if (!SyncPaths.within(source, origin) || SyncPaths.key(source) == SyncPaths.key(origin)) return null
                val relative = if (origin.isEmpty()) source else source.substring(origin.length + 1)
                val target = SyncPaths.join(destination, relative)
                if (SyncPaths.key(source) == SyncPaths.key(target)) continue
                // A link to a file that is not here has nothing to carry, and must not hold the note back.
                val before = stamp(source) ?: continue
                val temp = temporaryFile()
                try {
                    val snap = snapshot(source, temp) ?: return null
                    sources += MoveSource(source, before, snap.md5)
                    val existing = idOf(target)
                    if (existing != null) {
                        if (paths[existing] != target || md5(target) != snap.md5) return null
                    } else {
                        val (_, landed) = create(target, temp) ?: return null
                        copies += StagedCopy(landed, snap.md5)
                        if (landed != target) return null
                    }
                    if (stamp(source) != before || md5(source) != snap.md5) return null
                } finally {
                    clearTemporary(temp)
                }
            }
            val stage = AssetMoveStage(marker, copies.toList(), sources.toList())
            completed = true
            return stage
        } finally {
            if (!completed) AssetMoveStage(marker, copies.toList(), sources.toList()).rollback()
        }
    }

    /** A Markdown note's exact sidecar, or an unreadable/ambiguous lookup that must stop a move. */
    data class CommentMoveSource(val readable: Boolean, val path: String? = null)

    fun commentMoveSource(note: String): CommentMoveSource {
        if (DocumentKind.ofName(SyncPaths.name(note)) != DocumentKind.MARKDOWN) return CommentMoveSource(true)
        val parent = idOf(SyncPaths.parent(note)) ?: return CommentMoveSource(false)
        val rows = children(parent) ?: return CommentMoveSource(false)
        val expected = com.xnotes.format.CommentSidecar.nameFor(SyncPaths.name(note))
        val matches = rows.filter { !it.dir && it.name.equals(expected, ignoreCase = true) }
        if (matches.size > 1 || matches.any { it.name != expected }) return CommentMoveSource(false)
        return CommentMoveSource(true, matches.singleOrNull()?.let { SyncPaths.join(SyncPaths.parent(note), it.name) })
    }

    /** Check a sync move with the same folder policy as an explorer transfer. */
    fun mayMoveDocument(from: String, to: String): Boolean {
        val source = uriOf(from) ?: return false
        val parent = ensureFolder(SyncPaths.parent(to)) ?: return false
        return com.xnotes.platform.VaultFiles.allowsRawTransfer(
            appContext, root, parent, source, SyncPaths.name(to), folder = false,
        )
    }

    /** Moves the item at [from] to [to], renaming and changing folder as needed; its new uri, or null. */
    fun move(from: String, to: String): String? {
        val id = idOf(from) ?: return null
        var uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val fromParent = SyncPaths.parent(from)
        val toParent = SyncPaths.parent(to)
        val newName = SyncPaths.name(to)
        return runCatching {
            if (SyncPaths.name(from) != newName) uri = DocumentsContract.renameDocument(resolver, uri, newName) ?: return null
            if (!fromParent.equals(toParent, ignoreCase = true)) {
                val src = idOf(fromParent) ?: return null
                val dst = ensureFolder(toParent) ?: return null
                uri = DocumentsContract.moveDocument(
                    resolver, uri, DocumentsContract.buildDocumentUriUsingTree(tree, src), DocumentsContract.buildDocumentUriUsingTree(tree, dst),
                ) ?: return null
            }
            forget(from)
            learn(to, DocumentsContract.getDocumentId(uri))
            uri.toString()
        }.getOrNull()
    }

    fun delete(path: String): Boolean {
        val uri = uriOf(path) ?: return true
        val ok = runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(uri)) }.getOrDefault(false)
        if (ok) forget(path)
        return ok
    }

    /** Deletes the folder at [path] when no file at all is left inside it, at any depth; true when it went or was gone. */
    fun removeIfEmpty(path: String): Boolean {
        if (path.isEmpty()) return false
        val id = idOf(path) ?: return true
        if (holdsFiles(id)) return false
        val ok = runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }.getOrDefault(false)
        if (ok) forget(path)
        return ok
    }

    /** Whether a file of any kind lies under the folder [id]; one that cannot be listed is taken to hold some. */
    private fun holdsFiles(id: String): Boolean {
        val stack = ArrayDeque<String>().apply { addLast(id) }
        while (stack.isNotEmpty()) {
            val rows = children(stack.removeLast()) ?: return true
            for (row in rows) if (row.dir) stack.addLast(row.id) else return true
        }
        return false
    }

    /** Whether a folder at the top is named [name], as Syncthing's marker is. */
    fun hasTopFolder(name: String): Boolean = children(rootId)?.any { it.dir && it.name == name } == true

    fun displayName(uri: String): String? = runCatching {
        resolver.query(Uri.parse(uri), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    /** Forgets the ids at or under [path], after something else moved or deleted it. */
    fun forget(path: String) {
        for (k in ids.keys.filter { SyncPaths.within(it, path) }) ids.remove(k)?.let { paths.remove(it) }
    }

    companion object {
        private const val MOVE_BARRIER = ".xnotes-sync-move-pending"
        private const val COPY_BUFFER = 1024 * 1024

        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

        fun md5(file: File): String = FileInputStream(file).use { input ->
            val md = MessageDigest.getInstance("MD5")
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
            hex(md.digest())
        }
    }
}

/** Whether a complete snapshot starts with the vault's sealed-note marker. */
internal fun isSealedSnapshot(file: File): Boolean = runCatching {
    FileInputStream(file).use { input ->
        val header = ByteArray(7)
        var count = 0
        while (count < header.size) {
            val read = input.read(header, count, header.size - count)
            if (read <= 0) break
            count += read
        }
        count == header.size && com.xnotes.core.crypt.Vault.isLocked(header)
    }
}.getOrDefault(false)
