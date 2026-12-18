package com.xnotes.core.crypt

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultPdfConversionTest {
    @get:Rule val temporary = TemporaryFolder()
    private val key = ByteArray(32) { it.toByte() }
    private val plain = VaultDocumentFormat.PLAIN
    private val sealed = VaultDocumentFormat.SEALED
    private val pdf = "%PDF-1.7\n".toByteArray() + ByteArray(180_000) { (it * 7).toByte() }

    private class Document(var bytes: ByteArray) : VaultTransactionDocument {
        override val uri = "content://example/document/1"
        override val identity = "example|1"
        var reads = 0
        var writes = 0
        var substituteRead: Int? = null
        var substitute = ByteArray(0)
        var afterWrite: (() -> Unit)? = null

        override fun read(): InputStream {
            reads++
            return (if (reads == substituteRead) substitute else bytes).inputStream()
        }

        override fun replace(): OutputStream {
            writes++
            bytes = ByteArray(0)
            val buffer = ByteArrayOutputStream()
            return object : OutputStream() {
                override fun write(b: Int) = write(byteArrayOf(b.toByte()))
                override fun write(b: ByteArray, off: Int, len: Int) {
                    buffer.write(b, off, len)
                    bytes = buffer.toByteArray()
                    afterWrite?.invoke()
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
        fail("Expected conversion to fail")
    }

    @Test fun roundTripPreservesEveryPdfByte() {
        Vault.fromKey(key).use { vault ->
            val store = store()
            val conversion = VaultPdfConversion(store)
            val document = Document(pdf.copyOf())
            val sealedRevision = conversion.convert(document, vault, plain, sealed) { true }
            assertTrue(Vault.isLocked(document.bytes))
            assertArrayEquals(pdf, vault.unlock(document.bytes))
            assertEquals(store.fingerprint(document, vault, sealed), sealedRevision)
            val plainRevision = conversion.convert(document, vault, sealed, plain) { true }
            assertArrayEquals(pdf, document.bytes)
            assertEquals(store.fingerprint(document, vault, plain), plainRevision)
            assertTrue(store.pending().isEmpty())
        }
    }

    @Test fun aChangedValidatedPdfCannotBeConverted() {
        Vault.fromKey(key).use { vault ->
            val document = Document(pdf.copyOf())
            val expected = DocumentFingerprint(pdf.size.toLong(), "0".repeat(64))
            fails { VaultPdfConversion(store()).convert(document, vault, plain, sealed, expected) { true } }
            assertEquals(0, document.writes)
            assertArrayEquals(pdf, document.bytes)
        }
    }

    @Test fun changedPlaintextDuringStagingNeverOpensTheProvider() {
        Vault.fromKey(key).use { vault ->
            val store = store()
            val document = Document(pdf.copyOf()).apply {
                substituteRead = 3
                substitute = pdf.copyOf().also { it[100] = (it[100] + 1).toByte() }
            }
            fails { VaultPdfConversion(store).convert(document, vault, plain, sealed) { true } }
            assertEquals(0, document.writes)
            assertArrayEquals(pdf, document.bytes)
            assertTrue(store.pending().isEmpty())
        }
    }

    @Test fun wrongKeyAndNonPdfCannotBeConverted() {
        Vault.fromKey(key).use { vault ->
            val locked = Document(vault.lock(pdf))
            Vault.fromKey(ByteArray(32) { 42 }).use { wrong ->
                fails { VaultPdfConversion(store()).convert(locked, wrong, sealed, plain) { true } }
            }
            val other = Document("not a PDF".toByteArray())
            fails { VaultPdfConversion(store()).convert(other, vault, plain, sealed) { true } }
            assertEquals(0, locked.writes)
            assertEquals(0, other.writes)
        }
    }

    @Test fun revocationDuringWriteRetainsRecoverableEncryptedStages() {
        Vault.fromKey(key).use { vault ->
            val store = store()
            val document = Document(pdf.copyOf())
            var authorized = true
            document.afterWrite = { authorized = false }
            fails { VaultPdfConversion(store).convert(document, vault, plain, sealed) { authorized } }
            val record = store.pending().single()
            assertEquals(VaultTransactionPhase.WRITING, record.phase)
            assertFalse(document.bytes.contentEquals(pdf))
            document.afterWrite = null
            val current = store.currentFingerprint(document)
            store.recover(record, document, vault, VaultTransactionChoice.ORIGINAL, current)
            assertArrayEquals(pdf, document.bytes)
            assertTrue(store.pending().isEmpty())
        }
    }
}
