package com.xnotes.core.crypt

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
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID

/** Complete provider bytes, including any vault envelope. */
data class DocumentFingerprint(val length: Long, val sha256: String)

/** The format of the bytes stored at the provider. */
enum class VaultDocumentFormat { PLAIN, SEALED }

/** A provider document. The caller supplies the same identity as its other writers. */
interface VaultTransactionDocument {
    val uri: String
    val identity: String
    fun read(): InputStream
    fun replace(): OutputStream
}

enum class VaultTransactionPhase { PREPARED, WRITING, COMPLETE }
enum class VaultTransactionChoice { ORIGINAL, REPLACEMENT }
enum class VaultTransactionContents { ORIGINAL, REPLACEMENT, OTHER }

/** Metadata needed to locate and inspect an interrupted transaction. */
data class VaultTransactionRecord(
    val id: String,
    val uri: String,
    val identity: String,
    val original: DocumentFingerprint,
    val replacement: DocumentFingerprint,
    val originalFormat: VaultDocumentFormat,
    val replacementFormat: VaultDocumentFormat,
    val phase: VaultTransactionPhase,
    val choice: VaultTransactionChoice,
)

/**
 * Replaces a provider document using two authenticated, encrypted recovery stages.
 * The directory must be private, persistent, and excluded from backup. Callers must
 * also hold their shared document lock, including during recovery. External writers
 * can still race the final provider check.
 */
class VaultDocumentTransaction(private val directory: File) {
    companion object {
        private val monitor = Any()
        private val idPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private const val VERSION = 1
    }

    /** Reads all journals. An unreadable journal fails closed for the whole store. */
    fun pending(): List<VaultTransactionRecord> = synchronized(monitor) {
        if (!directory.exists()) return@synchronized emptyList()
        val files = requireNotNull(directory.listFiles()) { "Cannot inspect the transaction directory." }
        files.filter { it.name.endsWith(".journal") }.map { readRecord(it) }
    }

    /** Reads and, for sealed documents, authenticates the entire provider stream. */
    fun fingerprint(document: VaultTransactionDocument, vault: Vault, format: VaultDocumentFormat): DocumentFingerprint =
        document.read().use { fingerprint(it, vault, format) }

    /**
     * Stages and verifies both versions before opening the provider for writing.
     * [replacement] supplies the complete plaintext document. For sealed output it
     * is encrypted while streaming, then checked against the input digest.
     * Failures after journaling leave the stages available for inspection and recovery.
     */
    fun replace(
        document: VaultTransactionDocument,
        vault: Vault,
        expectedOriginal: DocumentFingerprint,
        originalFormat: VaultDocumentFormat,
        replacementFormat: VaultDocumentFormat,
        mayWrite: () -> Boolean = { true },
        replacement: () -> InputStream,
    ) = synchronized(monitor) {
        check(pending().none { it.identity == document.identity }) { "This document needs recovery first." }
        ensureDirectory()
        val id = UUID.randomUUID().toString()
        val originalStage = stage(id, VaultTransactionChoice.ORIGINAL)
        val replacementStage = stage(id, VaultTransactionChoice.REPLACEMENT)
        try {
            val original = document.read().use { stageBytes(it, originalStage, vault) }
            check(original == expectedOriginal) { "The document changed before staging." }
            verifyStage(originalStage, original, vault, originalFormat)
            val updated = replacement().use {
                stageReplacement(it, replacementStage, vault, replacementFormat)
            }
            verifyStage(replacementStage, updated.first, vault, replacementFormat, updated.second)
            var record = VaultTransactionRecord(
                id, document.uri, document.identity, original, updated.first, originalFormat,
                replacementFormat, VaultTransactionPhase.PREPARED, VaultTransactionChoice.REPLACEMENT,
            )
            save(record)
            check(fingerprint(document, vault, originalFormat) == original) { "The document changed before writing." }
            record = record.copy(phase = VaultTransactionPhase.WRITING)
            save(record)
            writeStage(document, vault, record, VaultTransactionChoice.REPLACEMENT, original, mayWrite)
            complete(document, vault, record)
            record.replacement
        } catch (e: Exception) {
            // A journal may already have been renamed even if syncing its directory failed.
            if (!journal(id).exists()) {
                originalStage.delete()
                replacementStage.delete()
            }
            throw e
        }
    }

    /** Reads the current raw fingerprint, including for a partially written document. */
    fun currentFingerprint(document: VaultTransactionDocument): DocumentFingerprint =
        document.read().use { fingerprintRaw(it) }

    /** Inspects current provider content without changing it. */
    fun inspect(record: VaultTransactionRecord, document: VaultTransactionDocument): VaultTransactionContents =
        synchronized(monitor) {
            val saved = checkedRecord(record.id, document)
            val actual = document.read().use { fingerprintRaw(it) }
            when (actual) {
                saved.original -> VaultTransactionContents.ORIGINAL
                saved.replacement -> VaultTransactionContents.REPLACEMENT
                else -> VaultTransactionContents.OTHER
            }
        }

    /**
     * Clears an interrupted write only when the provider contains its intended,
     * authenticated output. An ambiguous provider is never overwritten here.
     */
    fun finishIfWritten(record: VaultTransactionRecord, document: VaultTransactionDocument, vault: Vault): Boolean =
        synchronized(monitor) {
            val saved = checkedRecord(record.id, document)
            if (saved.phase == VaultTransactionPhase.PREPARED) return@synchronized false
            val actual = currentFingerprint(document)
            if (actual != expected(saved, saved.choice)) return@synchronized false
            // Plain output cannot authenticate the vault. Authenticate a remaining
            // stage before removing it, including after a crash during cleanup.
            val remaining = (listOf(saved.choice) + VaultTransactionChoice.values().filter { it != saved.choice })
                .firstOrNull { stage(saved.id, it).exists() }
            if (remaining != null) {
                verifyStage(stage(saved.id, remaining), expected(saved, remaining), vault, format(saved, remaining))
            } else {
                check(saved.phase == VaultTransactionPhase.COMPLETE) { "The recovery stages are missing." }
            }
            complete(document, vault, saved)
            true
        }

    /**
     * Replaces the provider only after an explicit choice and a fresh comparison
     * with the fingerprint shown to the user. Recovery itself is journaled.
     */
    fun recover(
        record: VaultTransactionRecord,
        document: VaultTransactionDocument,
        vault: Vault,
        choice: VaultTransactionChoice,
        expectedCurrent: DocumentFingerprint,
        mayWrite: () -> Boolean = { true },
    ) = synchronized(monitor) {
        var saved = checkedRecord(record.id, document)
        verifyStage(stage(saved.id, choice), expected(saved, choice), vault, format(saved, choice))
        val actual = document.read().use { fingerprintRaw(it) }
        check(actual == expectedCurrent) { "The document changed during recovery." }
        saved = saved.copy(phase = VaultTransactionPhase.WRITING, choice = choice)
        save(saved)
        writeStage(document, vault, saved, choice, expectedCurrent, mayWrite)
        complete(document, vault, saved)
    }

    private fun complete(document: VaultTransactionDocument, vault: Vault, record: VaultTransactionRecord) {
        check(fingerprint(document, vault, format(record, record.choice)) == expected(record, record.choice)) {
            "The provider did not retain the complete document."
        }
        save(record.copy(phase = VaultTransactionPhase.COMPLETE))
        // Keep the journal until both stages have been removed.
        for (choice in VaultTransactionChoice.values()) {
            val file = stage(record.id, choice)
            check(!file.exists() || file.delete()) { "Cannot remove a recovery stage." }
        }
        syncDirectory(directory)
        check(journal(record.id).delete()) { "Cannot remove the completed journal." }
        syncDirectory(directory)
    }

    private fun writeStage(
        document: VaultTransactionDocument, vault: Vault, record: VaultTransactionRecord,
        choice: VaultTransactionChoice, expectedCurrent: DocumentFingerprint, mayWrite: () -> Boolean,
    ) {
        val file = stage(record.id, choice)
        verifyStage(file, expected(record, choice), vault, format(record, choice))
        file.inputStream().use { disk ->
            vault.unlockingStream(disk).use { input ->
                // Stage verification and journal sync can take time. Check again
                // immediately before opening the destructive provider stream.
                check(currentFingerprint(document) == expectedCurrent) { "The document changed before writing." }
                check(mayWrite()) { "The vault session has ended." }
                document.replace().use { output -> copyFingerprint(input, output) }
            }
        }
    }

    private fun stageBytes(input: InputStream, file: File, vault: Vault): DocumentFingerprint {
        var result: DocumentFingerprint? = null
        FileOutputStream(file).use { disk ->
            vault.lockingStream(keepOpen(disk)).use { sealed -> result = copyFingerprint(input, sealed) }
            disk.fd.sync()
        }
        syncDirectory(directory)
        return requireNotNull(result)
    }

    private fun keepOpen(disk: FileOutputStream): OutputStream = object : FilterOutputStream(disk) {
        override fun write(b: ByteArray, off: Int, len: Int) = disk.write(b, off, len)
        override fun close() = flush()
    }

    private fun stageReplacement(
        input: InputStream, file: File, vault: Vault, format: VaultDocumentFormat,
    ): Pair<DocumentFingerprint, DocumentFingerprint?> {
        if (format == VaultDocumentFormat.PLAIN) return stageBytes(input, file, vault) to null
        var result: Pair<DocumentFingerprint, DocumentFingerprint>? = null
        FileOutputStream(file).use { disk ->
            vault.lockingStream(keepOpen(disk)).use { stage ->
                val digest = MessageDigest.getInstance("SHA-256")
                var length = 0L
                val counted = object : OutputStream() {
                    override fun write(b: Int) {
                        stage.write(b)
                        digest.update(b.toByte())
                        length++
                    }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        stage.write(b, off, len)
                        digest.update(b, off, len)
                        length += len
                    }
                }
                val plaintext = vault.lockingStream(counted).use { sealed -> copyFingerprint(input, sealed) }
                result = DocumentFingerprint(length, digest.digest().hex()) to plaintext
            }
            disk.fd.sync()
        }
        syncDirectory(directory)
        return requireNotNull(result)
    }

    private fun verifyStage(
        file: File, expected: DocumentFingerprint, vault: Vault, format: VaultDocumentFormat,
        expectedPlaintext: DocumentFingerprint? = null,
    ) {
        val raw = file.inputStream().use { disk ->
            vault.unlockingStream(disk).use { fingerprintRaw(it) }
        }
        check(raw == expected) { "A recovery stage is damaged." }
        if (format == VaultDocumentFormat.SEALED) {
            file.inputStream().use { disk ->
                vault.unlockingStream(disk).use { stage ->
                    if (expectedPlaintext == null) {
                        fingerprint(stage, vault, format)
                    } else {
                        vault.unlockingStream(stage).use {
                            check(fingerprintRaw(it) == expectedPlaintext) { "The sealed PDF differs from its source." }
                        }
                    }
                }
            }
        }
    }

    private fun fingerprint(input: InputStream, vault: Vault, format: VaultDocumentFormat): DocumentFingerprint {
        if (format == VaultDocumentFormat.PLAIN) return fingerprintRaw(input)
        val digest = MessageDigest.getInstance("SHA-256")
        var length = 0L
        val counted = object : java.io.FilterInputStream(input) {
            override fun read(): Int = `in`.read().also { if (it >= 0) length++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                `in`.read(b, off, len).also {
                    check(len == 0 || it != 0) { "The provider returned an empty read." }
                    if (it > 0) length += it
                }
        }
        vault.unlockingStream(DigestInputStream(counted, digest)).use { opened ->
            val buffer = ByteArray(64 * 1024)
            try {
                while (true) {
                    val n = opened.read(buffer)
                    if (n < 0) break
                    check(n > 0) { "The provider returned an empty read." }
                }
            } finally {
                buffer.fill(0)
            }
        }
        return DocumentFingerprint(length, digest.digest().hex())
    }

    private fun fingerprintRaw(input: InputStream): DocumentFingerprint = copyFingerprint(input, null)

    private fun copyFingerprint(input: InputStream, output: OutputStream?): DocumentFingerprint {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var length = 0L
        try {
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                check(n > 0) { "The provider returned an empty read." }
                output?.write(buffer, 0, n)
                digest.update(buffer, 0, n)
                length += n
            }
        } finally {
            buffer.fill(0)
        }
        return DocumentFingerprint(length, digest.digest().hex())
    }

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun expected(record: VaultTransactionRecord, choice: VaultTransactionChoice) =
        if (choice == VaultTransactionChoice.ORIGINAL) record.original else record.replacement

    private fun format(record: VaultTransactionRecord, choice: VaultTransactionChoice) =
        if (choice == VaultTransactionChoice.ORIGINAL) record.originalFormat else record.replacementFormat

    private fun checkedRecord(id: String, document: VaultTransactionDocument): VaultTransactionRecord {
        val saved = readRecord(journal(id))
        check(saved.identity == document.identity) { "The recovery document does not match." }
        return saved
    }

    private fun stage(id: String, choice: VaultTransactionChoice): File {
        require(idPattern.matches(id))
        return File(directory, "$id.${choice.name.lowercase()}.stage")
    }

    private fun journal(id: String): File {
        require(idPattern.matches(id))
        return File(directory, "$id.journal")
    }

    private fun ensureDirectory() {
        if (!directory.exists()) {
            check(directory.mkdir()) { "Cannot create the transaction directory." }
            syncDirectory(requireNotNull(directory.parentFile))
        }
        check(directory.isDirectory)
    }

    private fun syncDirectory(dir: File) {
        FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
    }

    private fun save(record: VaultTransactionRecord) {
        val dest = journal(record.id)
        val next = File(directory, "${record.id}.next")
        FileOutputStream(next).use { disk ->
            val out = DataOutputStream(disk)
            out.writeInt(VERSION)
            out.writeUTF(record.id)
            out.writeUTF(record.uri)
            out.writeUTF(record.identity)
            for (fp in listOf(record.original, record.replacement)) {
                out.writeLong(fp.length)
                out.writeUTF(fp.sha256)
            }
            out.writeInt(record.originalFormat.ordinal)
            out.writeInt(record.replacementFormat.ordinal)
            out.writeInt(record.phase.ordinal)
            out.writeInt(record.choice.ordinal)
            out.flush()
            disk.fd.sync()
        }
        Files.move(next.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        syncDirectory(directory)
    }

    private fun readRecord(file: File): VaultTransactionRecord = DataInputStream(file.inputStream()).use { input ->
        check(input.readInt() == VERSION) { "Unknown transaction journal version." }
        val id = input.readUTF()
        check(idPattern.matches(id) && file.name == "$id.journal") { "Invalid transaction ID." }
        val uri = input.readUTF()
        val identity = input.readUTF()
        fun readFingerprint(): DocumentFingerprint {
            val length = input.readLong()
            val hash = input.readUTF()
            check(length >= 0 && hash.matches(Regex("[0-9a-f]{64}"))) { "Invalid transaction fingerprint." }
            return DocumentFingerprint(length, hash)
        }
        val original = readFingerprint()
        val replacement = readFingerprint()
        val originalFormat = VaultDocumentFormat.values()[input.readInt()]
        val replacementFormat = VaultDocumentFormat.values()[input.readInt()]
        val phase = VaultTransactionPhase.values()[input.readInt()]
        val choice = VaultTransactionChoice.values()[input.readInt()]
        check(input.read() == -1) { "Invalid transaction journal." }
        VaultTransactionRecord(id, uri, identity, original, replacement, originalFormat, replacementFormat, phase, choice)
    }
}
