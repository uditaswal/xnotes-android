package com.xnotes.core.crypt

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID

/** The document and provider bytes on which an unsaved PDF was based. */
data class VaultPdfDraftSource(
    val root: String,
    val uri: String,
    val identity: String,
    val base: DocumentFingerprint,
)

/** An authenticated reference to one complete draft revision. */
data class VaultPdfDraft(
    val id: String,
    val generation: String,
    val revision: Long,
    val source: VaultPdfDraftSource,
    val content: DocumentFingerprint,
)

/** Unreadable journals may belong to another vault or may be damaged. */
data class VaultPdfDraftListing(val drafts: List<VaultPdfDraft>, val unreadableIds: List<String>)

/**
 * Stores complete unsaved PDFs as encrypted streams in private, non-backup storage.
 * An encrypted journal selects the durable revision. The previous revision survives
 * any failure before journal replacement. No key or plaintext is retained here.
 *
 * Callers must supply a live session check and discard restored output if restoration
 * fails. The store is intended for one application process.
 */
class VaultPdfDraftStore(
    private val directory: File,
    private val maxDraftBytes: Long = 512L * 1024 * 1024,
    private val maxStoreBytes: Long = 2L * 1024 * 1024 * 1024,
    private val maxDrafts: Int = 64,
) {
    companion object {
        private val monitor = Any()
        private val idPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val hashPattern = Regex("[0-9a-f]{64}")
        private const val MAX_JOURNAL_BYTES = 64 * 1024
        private const val VERSION = 1
    }

    /** Lists only metadata authenticated by this vault and belonging to [root]. */
    fun list(root: String, vault: Vault, isCurrent: () -> Boolean): VaultPdfDraftListing = synchronized(monitor) {
        current(isCurrent)
        val drafts = mutableListOf<VaultPdfDraft>()
        val unreadable = mutableListOf<String>()
        files().filter { it.name.endsWith(".journal") }.forEach { file ->
            current(isCurrent)
            val id = file.name.removeSuffix(".journal")
            requireId(id)
            val draft = try {
                readJournal(id, vault)
            } catch (_: Exception) {
                current(isCurrent)
                unreadable.add(id)
                null
            }
            if (draft != null && draft.source.root == root) drafts.add(draft)
        }
        current(isCurrent)
        VaultPdfDraftListing(drafts.sortedBy { it.id }, unreadable.sorted())
    }

    /**
     * Saves a full plaintext PDF from [input]. Supply the last returned [previous]
     * when updating a draft, so stale writers cannot replace a newer revision.
     */
    fun save(
        source: VaultPdfDraftSource,
        previous: VaultPdfDraft?,
        vault: Vault,
        isCurrent: () -> Boolean,
        input: () -> InputStream,
    ): VaultPdfDraft = saveFromWriter(source, previous, vault, isCurrent) { output ->
        input().use { plain -> copy(plain, output, isCurrent) }
    }

    /**
     * Saves a streamed bundle. The writer may close its output, as ZIP writers do.
     * Publication happens only after the writer finishes and the stage is verified.
     */
    fun saveFromWriter(
        source: VaultPdfDraftSource,
        previous: VaultPdfDraft?,
        vault: Vault,
        isCurrent: () -> Boolean,
        validate: ((InputStream) -> Unit)? = null,
        write: (OutputStream) -> Unit,
    ): VaultPdfDraft = synchronized(monitor) {
        current(isCurrent)
        validateSource(source)
        require(maxDraftBytes >= 0 && maxStoreBytes > 0 && maxDrafts > 0)
        ensureDirectory()
        if (previous != null) {
            check(previous.source == source && readJournal(previous.id, vault) == previous) {
                "The draft changed before saving."
            }
        } else {
            check(files().count { it.name.endsWith(".journal") } < maxDrafts) { "Too many PDF drafts." }
        }
        val id = previous?.id ?: UUID.randomUUID().toString()
        check(previous != null || !journal(id).exists()) { "Draft ID already exists." }
        val generation = UUID.randomUUID().toString()
        val stage = stage(id, generation)
        val next = File(directory, "$id.$generation.next")
        check(!stage.exists() && !next.exists()) { "Draft generation already exists." }
        var publishing = false
        try {
            val content = writeEncryptedStage(stage, vault, isCurrent, write)
            verifyStage(stage, content, vault, isCurrent)
            if (validate != null) {
                stage.inputStream().use { encrypted ->
                    vault.unlockingStream(encrypted).use { plain -> validate(plain) }
                }
                current(isCurrent)
            }
            val revision = if (previous == null) 1L else Math.addExact(previous.revision, 1L)
            val draft = VaultPdfDraft(id, generation, revision, source, content)
            val journalBytes = encodeJournal(draft, vault)
            check(journalBytes.size <= MAX_JOURNAL_BYTES)
            current(isCurrent)
            ensureSpace(journalBytes.size.toLong())
            FileOutputStream(next).use { disk ->
                disk.write(journalBytes)
                disk.fd.sync()
            }
            current(isCurrent)
            publishing = true
            Files.move(next.toPath(), journal(id).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            syncDirectory(directory)
            // Once the journal is durable, old generations are no longer needed.
            removeOtherGenerations(draft)
            current(isCurrent)
            draft
        } catch (e: Exception) {
            // A failed rename or directory sync can leave the new journal visible.
            // Preserve its stage when publication may have taken place.
            if (!publishing) {
                stage.delete()
                next.delete()
            }
            throw e
        }
    }

    /**
     * Authenticates the entire draft before copying it to [output]. The caller owns
     * [output] and must discard it on failure or session revocation.
     */
    fun restore(draft: VaultPdfDraft, vault: Vault, isCurrent: () -> Boolean, output: OutputStream) =
        synchronized(monitor) {
            current(isCurrent)
            check(readJournal(draft.id, vault) == draft) { "The draft changed before recovery." }
            val file = stage(draft.id, draft.generation)
            verifyStage(file, draft.content, vault, isCurrent)
            val copied = file.inputStream().use { encrypted ->
                vault.unlockingStream(encrypted).use { plain -> copy(plain, output, isCurrent) }
            }
            check(copied == draft.content) { "The recovered draft changed." }
            current(isCurrent)
        }

    /**
     * Supplies an authenticated stream for a scoped operation. The consumer must
     * read through EOF so the journal fingerprint is checked before it can commit.
     */
    fun <T> withVerifiedInput(
        draft: VaultPdfDraft, vault: Vault, isCurrent: () -> Boolean, block: (InputStream) -> T,
    ): T = synchronized(monitor) {
        current(isCurrent)
        check(readJournal(draft.id, vault) == draft) { "The draft changed before recovery." }
        val file = stage(draft.id, draft.generation)
        verifyStage(file, draft.content, vault, isCurrent)
        file.inputStream().use { encrypted ->
            vault.unlockingStream(encrypted).use { plain ->
                val digest = MessageDigest.getInstance("SHA-256")
                var length = 0L
                var finished = false
                val checked = object : InputStream() {
                    override fun read(): Int {
                        val one = ByteArray(1)
                        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
                    }
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (len == 0) return 0
                        current(isCurrent)
                        if (finished) return -1
                        val n = plain.read(b, off, len)
                        if (n < 0) {
                            val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                            check(DocumentFingerprint(length, hash) == draft.content) { "The draft changed." }
                            finished = true
                        } else {
                            check(n > 0 && n.toLong() <= maxDraftBytes - length) { "Invalid PDF draft stream." }
                            length += n
                            digest.update(b, off, n)
                        }
                        return n
                    }
                }
                val result = block(checked)
                check(finished) { "The draft stream was not fully consumed." }
                current(isCurrent)
                result
            }
        }
    }

    /** Removes exactly the authenticated revision the caller chose to discard. */
    fun discard(draft: VaultPdfDraft, vault: Vault, isCurrent: () -> Boolean) = synchronized(monitor) {
        current(isCurrent)
        check(readJournal(draft.id, vault) == draft) { "The draft changed before discarding." }
        current(isCurrent)
        check(journal(draft.id).delete()) { "Cannot remove the draft journal." }
        syncDirectory(directory)
        removeFilesFor(draft.id)
        syncDirectory(directory)
    }

    /**
     * Removes abandoned unpublished generations. Journals that cannot be opened
     * are left intact with all their files for a later authenticated recovery.
     */
    fun prune(vault: Vault, isCurrent: () -> Boolean) = synchronized(monitor) {
        current(isCurrent)
        val ids = files().mapNotNull { it.name.substringBefore('.').takeIf(idPattern::matches) }.distinct()
        for (id in ids) {
            current(isCurrent)
            if (!journal(id).exists()) {
                removeFilesFor(id)
            } else {
                val draft = try {
                    readJournal(id, vault).also {
                        verifyStage(stage(it.id, it.generation), it.content, vault, isCurrent)
                    }
                } catch (_: Exception) {
                    current(isCurrent)
                    continue
                }
                removeOtherGenerations(draft)
            }
        }
        if (directory.exists()) syncDirectory(directory)
        Unit
    }

    private fun writeEncryptedStage(
        file: File, vault: Vault, isCurrent: () -> Boolean, write: (OutputStream) -> Unit,
    ): DocumentFingerprint {
        var result: DocumentFingerprint? = null
        val allowance = availableSpace()
        FileOutputStream(file).use { disk ->
            var written = 0L
            val limited = object : FilterOutputStream(disk) {
                override fun write(b: Int) {
                    check(written < allowance) { "PDF draft storage is full." }
                    disk.write(b)
                    written++
                }
                override fun write(b: ByteArray, off: Int, len: Int) {
                    check(len.toLong() <= allowance - written) { "PDF draft storage is full." }
                    disk.write(b, off, len)
                    written += len
                }
                override fun close() = flush()
            }
            vault.lockingStream(limited).use { sealed ->
                val digest = MessageDigest.getInstance("SHA-256")
                var size = 0L
                val counted = object : OutputStream() {
                    override fun write(b: Int) {
                        current(isCurrent)
                        check(size < maxDraftBytes) { "The PDF draft is too large." }
                        sealed.write(b)
                        digest.update(b.toByte())
                        size++
                    }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        current(isCurrent)
                        check(len.toLong() <= maxDraftBytes - size) { "The PDF draft is too large." }
                        sealed.write(b, off, len)
                        digest.update(b, off, len)
                        size += len
                    }
                    override fun flush() = sealed.flush()
                    override fun close() = flush()
                }
                write(counted)
                current(isCurrent)
                result = DocumentFingerprint(size, digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
            }
            disk.fd.sync()
        }
        syncDirectory(directory)
        return requireNotNull(result)
    }

    private fun verifyStage(file: File, expected: DocumentFingerprint, vault: Vault, isCurrent: () -> Boolean) {
        val actual = file.inputStream().use { encrypted ->
            vault.unlockingStream(encrypted).use { plain -> copy(plain, null, isCurrent) }
        }
        check(actual == expected) { "The encrypted PDF draft is damaged." }
    }

    private fun copy(input: InputStream, output: OutputStream?, isCurrent: () -> Boolean): DocumentFingerprint {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        try {
            while (true) {
                current(isCurrent)
                val n = input.read(buffer)
                if (n < 0) break
                check(n > 0) { "The draft stream returned an empty read." }
                check(n.toLong() <= maxDraftBytes - size) { "The PDF draft is too large." }
                size += n
                output?.write(buffer, 0, n)
                digest.update(buffer, 0, n)
            }
            current(isCurrent)
        } finally {
            buffer.fill(0)
        }
        return DocumentFingerprint(size, digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
    }

    private fun encodeJournal(draft: VaultPdfDraft, vault: Vault): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(VERSION)
            out.writeUTF(draft.id)
            out.writeUTF(draft.generation)
            out.writeLong(draft.revision)
            out.writeUTF(draft.source.root)
            out.writeUTF(draft.source.uri)
            out.writeUTF(draft.source.identity)
            for (fp in listOf(draft.source.base, draft.content)) {
                out.writeLong(fp.length)
                out.writeUTF(fp.sha256)
            }
        }
        val plain = bytes.toByteArray()
        return try { vault.lock(plain) } finally { plain.fill(0) }
    }

    private fun readJournal(id: String, vault: Vault): VaultPdfDraft {
        requireId(id)
        val file = journal(id)
        check(file.length() in 1..MAX_JOURNAL_BYTES.toLong()) { "Invalid PDF draft journal." }
        val encrypted = file.readBytes()
        val plain = vault.unlock(encrypted)
        try {
            return DataInputStream(ByteArrayInputStream(plain)).use { input ->
                check(input.readInt() == VERSION) { "Unknown PDF draft journal version." }
                val savedId = input.readUTF()
                val generation = input.readUTF()
                requireId(generation)
                check(savedId == id)
                val revision = input.readLong()
                check(revision > 0)
                val root = input.readUTF()
                val uri = input.readUTF()
                val identity = input.readUTF()
                fun fingerprint(): DocumentFingerprint {
                    val result = DocumentFingerprint(input.readLong(), input.readUTF())
                    validateFingerprint(result)
                    return result
                }
                val source = VaultPdfDraftSource(root, uri, identity, fingerprint())
                validateSource(source)
                val content = fingerprint()
                check(content.length <= maxDraftBytes && input.read() == -1) { "Invalid PDF draft journal." }
                VaultPdfDraft(id, generation, revision, source, content)
            }
        } finally {
            plain.fill(0)
        }
    }

    private fun validateSource(source: VaultPdfDraftSource) {
        check(listOf(source.root, source.uri, source.identity).all { it.isNotEmpty() && it.length <= 4096 }) {
            "Invalid PDF draft source."
        }
        validateFingerprint(source.base)
    }

    private fun validateFingerprint(fp: DocumentFingerprint) {
        check(fp.length >= 0 && hashPattern.matches(fp.sha256)) { "Invalid PDF draft fingerprint." }
    }

    private fun current(isCurrent: () -> Boolean) {
        check(isCurrent()) { "The vault session has ended." }
    }

    private fun requireId(id: String) = require(idPattern.matches(id)) { "Invalid PDF draft ID." }

    private fun journal(id: String): File {
        requireId(id)
        return File(directory, "$id.journal")
    }

    private fun stage(id: String, generation: String): File {
        requireId(id)
        requireId(generation)
        return File(directory, "$id.$generation.stage")
    }

    private fun files(): List<File> {
        if (!directory.exists()) return emptyList()
        return requireNotNull(directory.listFiles()) { "Cannot inspect PDF drafts." }.toList()
    }

    private fun availableSpace(): Long {
        var used = 0L
        for (file in files()) used = Math.addExact(used, file.length())
        return (maxStoreBytes - used).coerceAtLeast(0L)
    }

    private fun ensureSpace(bytes: Long) {
        check(bytes <= availableSpace()) { "PDF draft storage is full." }
    }

    private fun ensureDirectory() {
        if (!directory.exists()) {
            check(directory.mkdir()) { "Cannot create PDF draft storage." }
            syncDirectory(requireNotNull(directory.parentFile))
        }
        check(directory.isDirectory)
    }

    private fun syncDirectory(dir: File) {
        FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
    }

    private fun removeOtherGenerations(draft: VaultPdfDraft) {
        val keep = setOf(journal(draft.id), stage(draft.id, draft.generation))
        files().filter { it.name.startsWith("${draft.id}.") && it !in keep }.forEach { it.delete() }
    }

    private fun removeFilesFor(id: String) {
        requireId(id)
        files().filter { it.name.startsWith("$id.") && it != journal(id) }.forEach { it.delete() }
    }
}
