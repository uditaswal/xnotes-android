package com.xnotes.core.crypt

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class VaultDocumentTransactionTest {
    @get:Rule val temporary = TemporaryFolder()
    private val vault = Vault.fromKey(ByteArray(32) { it.toByte() })
    private val plain = VaultDocumentFormat.PLAIN
    private val sealed = VaultDocumentFormat.SEALED

    private class Document(initial: ByteArray) : VaultTransactionDocument {
        override val uri = "content://example/document/1"
        override val identity = "example|1"
        var bytes = initial
        var writes = 0
        var reads = 0
        var failAfter: Int? = null
        var failClose = false
        var denyRead = false
        var emptyRead = false
        var silentlyLimit: Int? = null
        var changeOnRead: Int? = null

        override fun read(): InputStream {
            if (denyRead) throw IOException("Access revoked")
            reads++
            if (reads == changeOnRead) bytes = "external".toByteArray()
            if (emptyRead) return object : InputStream() {
                override fun read() = -1
                override fun read(b: ByteArray, off: Int, len: Int) = 0
            }
            return ByteArrayInputStream(bytes.copyOf())
        }

        override fun replace(): OutputStream {
            writes++
            bytes = ByteArray(0)
            val output = ByteArrayOutputStream()
            return object : OutputStream() {
                override fun write(b: Int) = write(byteArrayOf(b.toByte()))
                override fun write(b: ByteArray, off: Int, len: Int) {
                    val silent = silentlyLimit
                    if (silent != null) {
                        val count = minOf(len, (silent - output.size()).coerceAtLeast(0))
                        output.write(b, off, count)
                        bytes = output.toByteArray()
                        return
                    }
                    val limit = failAfter
                    if (limit != null && output.size() + len > limit) {
                        val count = (limit - output.size()).coerceAtLeast(0)
                        output.write(b, off, count)
                        bytes = output.toByteArray()
                        throw IOException("Provider write failed")
                    }
                    output.write(b, off, len)
                    bytes = output.toByteArray()
                }
                override fun close() {
                    if (failClose) throw IOException("Provider close failed")
                }
            }
        }
    }

    private fun store() = VaultDocumentTransaction(File(temporary.root, "transactions"))

    private fun fails(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            return
        }
        fail("Expected the operation to fail")
    }

    @Test fun successfulReplacementVerifiesAndRemovesStages() {
        val store = store()
        val original = ByteArray(150_000) { (it * 31).toByte() }
        val updated = ByteArray(170_000) { 42 }
        val document = Document(original)
        val expected = store.fingerprint(document, vault, plain)
        store.replace(document, vault, expected, plain, sealed) { updated.inputStream() }
        assertArrayEquals(updated, vault.unlock(document.bytes))
        assertTrue(store.pending().isEmpty())
        assertTrue(File(temporary.root, "transactions").listFiles()!!.isEmpty())
    }

    @Test fun completedReplacementReturnsTheExactProviderRevision() {
        val store = store()
        val document = Document(vault.lock("original".toByteArray()))
        val original = store.fingerprint(document, vault, sealed)
        val revision = store.replace(document, vault, original, sealed, sealed) { "updated".byteInputStream() }
        assertEquals(store.fingerprint(document, vault, sealed), revision)
        assertArrayEquals("updated".toByteArray(), vault.unlock(document.bytes))
        val next = store.replace(document, vault, revision, sealed, sealed) { "next".byteInputStream() }
        assertEquals(store.fingerprint(document, vault, sealed), next)
    }

    @Test fun failedWriteKeepsEncryptedStagesAndRequiresExplicitRecovery() {
        val store = store()
        val original = "confidential original content".toByteArray()
        val document = Document(original)
        val updated = "new content".toByteArray()
        val expected = store.fingerprint(document, vault, plain)
        document.failAfter = 4
        fails { store.replace(document, vault, expected, plain, sealed) { updated.inputStream() } }
        val record = store.pending().single()
        assertEquals(VaultTransactionPhase.WRITING, record.phase)
        assertEquals(VaultTransactionContents.OTHER, store.inspect(record, document))
        assertFalse(store.finishIfWritten(record, document, vault))
        val stages = File(temporary.root, "transactions").listFiles()!!.filter { it.extension == "stage" }
        assertEquals(2, stages.size)
        stages.forEach { assertFalse(it.readBytes().toString(Charsets.ISO_8859_1).contains("confidential original")) }

        val partial = store.currentFingerprint(document)
        document.failAfter = null
        store.recover(record, document, vault, VaultTransactionChoice.ORIGINAL, partial)
        assertArrayEquals(original, document.bytes)
        assertTrue(store.pending().isEmpty())
    }

    @Test fun externalChangeBeforeWriteIsNeverOverwritten() {
        val store = store()
        val document = Document("original".toByteArray())
        val expected = store.fingerprint(document, vault, plain)
        document.changeOnRead = document.reads + 2
        fails { store.replace(document, vault, expected, plain, plain) { "new".byteInputStream() } }
        assertEquals(0, document.writes)
        assertArrayEquals("external".toByteArray(), document.bytes)
        assertEquals(VaultTransactionPhase.PREPARED, store.pending().single().phase)
    }

    @Test fun aChangeAfterJournalSyncIsNotOverwritten() {
        val store = store()
        val document = Document("original".toByteArray())
        val expected = store.fingerprint(document, vault, plain)
        document.changeOnRead = document.reads + 3
        fails { store.replace(document, vault, expected, plain, plain) { "new".byteInputStream() } }
        assertEquals(0, document.writes)
        assertArrayEquals("external".toByteArray(), document.bytes)
        assertEquals(VaultTransactionPhase.WRITING, store.pending().single().phase)
    }

    @Test fun recoveryRechecksAfterJournalSync() {
        val store = store()
        val document = Document("original".toByteArray())
        val expected = store.fingerprint(document, vault, plain)
        document.failAfter = 1
        fails { store.replace(document, vault, expected, plain, plain) { "replacement".byteInputStream() } }
        val record = store.pending().single()
        val seen = store.currentFingerprint(document)
        val writes = document.writes
        document.failAfter = null
        document.changeOnRead = document.reads + 2
        fails { store.recover(record, document, vault, VaultTransactionChoice.ORIGINAL, seen) }
        assertEquals(writes, document.writes)
        assertArrayEquals("external".toByteArray(), document.bytes)
        assertEquals(VaultTransactionChoice.ORIGINAL, store.pending().single().choice)
    }

    @Test fun sealedReadWithNoProgressFailsInsteadOfHanging() {
        val store = store()
        val document = Document(vault.lock("original".toByteArray()))
        document.emptyRead = true
        fails { store.fingerprint(document, vault, sealed) }
        assertEquals(0, document.writes)
    }

    @Test fun silentShortWriteRetainsBothStages() {
        val store = store()
        val document = Document("original".toByteArray())
        val expected = store.fingerprint(document, vault, plain)
        document.silentlyLimit = 2
        fails { store.replace(document, vault, expected, plain, plain) { "replacement".byteInputStream() } }
        val record = store.pending().single()
        assertEquals(VaultTransactionContents.OTHER, store.inspect(record, document))
        assertFalse(store.finishIfWritten(record, document, vault))
        document.silentlyLimit = null
        store.recover(record, document, vault, VaultTransactionChoice.ORIGINAL, store.currentFingerprint(document))
        assertArrayEquals("original".toByteArray(), document.bytes)
    }

    @Test fun recoveryRejectsAnUnseenChangeAndAnUnreadableProvider() {
        val store = store()
        val document = Document("original".toByteArray())
        val expected = store.fingerprint(document, vault, plain)
        document.failAfter = 1
        fails { store.replace(document, vault, expected, plain, plain) { "replacement".byteInputStream() } }
        val record = store.pending().single()
        val seen = store.currentFingerprint(document)
        document.failAfter = null
        document.bytes = "another writer".toByteArray()
        val writes = document.writes
        fails { store.recover(record, document, vault, VaultTransactionChoice.ORIGINAL, seen) }
        document.denyRead = true
        fails { store.recover(record, document, vault, VaultTransactionChoice.ORIGINAL, seen) }
        assertEquals(writes, document.writes)
        assertEquals(1, store.pending().size)
    }

    @Test fun closeFailureCanBeReconciledOnlyAfterFullVerification() {
        val store = store()
        val document = Document("old".toByteArray())
        val expected = store.fingerprint(document, vault, plain)
        val replacement = ByteArray(100_000) { 7 }
        document.failClose = true
        fails { store.replace(document, vault, expected, plain, sealed) { replacement.inputStream() } }
        val record = store.pending().single()
        assertEquals(VaultTransactionContents.REPLACEMENT, store.inspect(record, document))
        assertTrue(store.finishIfWritten(record, document, vault))
        assertTrue(store.pending().isEmpty())
    }

    @Test fun finishingPlainOutputRequiresTheStageVault() {
        val store = store()
        val document = Document("old".toByteArray())
        val expected = store.fingerprint(document, vault, plain)
        document.failClose = true
        fails { store.replace(document, vault, expected, plain, plain) { "new".byteInputStream() } }
        val record = store.pending().single()
        Vault.fromKey(ByteArray(32) { 99 }).use { wrong ->
            fails { store.finishIfWritten(record, document, wrong) }
        }
        assertEquals(1, store.pending().size)
        assertTrue(store.finishIfWritten(record, document, vault))
    }

    @Test fun invalidSealedOriginalNeverOpensTheProvider() {
        val store = store()
        val broken = vault.lock(ByteArray(80_000)).also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        val document = Document(broken)
        val expected = store.currentFingerprint(document)
        fails { store.replace(document, vault, expected, sealed, plain) { "new".byteInputStream() } }
        assertEquals(0, document.writes)
        assertTrue(store.pending().isEmpty())
    }

    @Test fun damagedStageCannotBeUsedForRecovery() {
        val store = store()
        val document = Document("old".toByteArray())
        val expected = store.fingerprint(document, vault, plain)
        document.failAfter = 1
        fails { store.replace(document, vault, expected, plain, plain) { "new".byteInputStream() } }
        val record = store.pending().single()
        val stage = File(temporary.root, "transactions/${record.id}.original.stage")
        val bytes = stage.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        stage.writeBytes(bytes)
        document.failAfter = null
        val current = store.currentFingerprint(document)
        val writes = document.writes
        fails { store.recover(record, document, vault, VaultTransactionChoice.ORIGINAL, current) }
        assertEquals(writes, document.writes)
        assertEquals(1, store.pending().size)
    }

    @Test fun aDamagedJournalBlocksTheStore() {
        val store = store()
        val document = Document("old".toByteArray())
        val expected = store.fingerprint(document, vault, plain)
        document.failAfter = 1
        fails { store.replace(document, vault, expected, plain, plain) { "new".byteInputStream() } }
        val record = store.pending().single()
        File(temporary.root, "transactions/${record.id}.journal").writeBytes(byteArrayOf(1))
        fails { store.pending() }
        fails { store.replace(document, vault, expected, plain, plain) { "new".byteInputStream() } }
    }
}
