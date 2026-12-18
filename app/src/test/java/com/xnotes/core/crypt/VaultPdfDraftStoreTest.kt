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

class VaultPdfDraftStoreTest {
    @get:Rule val temporary = TemporaryFolder()
    private val vault = Vault.fromKey(ByteArray(32) { it.toByte() })
    private val source = VaultPdfDraftSource(
        "library", "content://example/document/1", "example|1", DocumentFingerprint(42, "0".repeat(64)),
    )

    private fun directory() = File(temporary.root, "drafts")
    private fun store() = VaultPdfDraftStore(directory())
    private fun save(store: VaultPdfDraftStore, data: ByteArray, previous: VaultPdfDraft? = null) =
        store.save(source, previous, vault, { true }) { data.inputStream() }

    private fun fails(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            return
        }
        fail("Expected the operation to fail")
    }

    private fun restore(store: VaultPdfDraftStore, draft: VaultPdfDraft): ByteArray =
        ByteArrayOutputStream().also { store.restore(draft, vault, { true }, it) }.toByteArray()

    @Test fun revisionsAreEncryptedAndRecoverableAfterReopening() {
        val first = "confidential draft".repeat(10_000).toByteArray()
        val second = "updated confidential draft".repeat(10_000).toByteArray()
        val old = save(store(), first)
        val updated = save(store(), second, old)
        assertEquals(old.id, updated.id)
        assertEquals(2L, updated.revision)
        assertFalse(old.generation == updated.generation)
        val reopened = store()
        assertEquals(listOf(updated), reopened.list(source.root, vault) { true }.drafts)
        assertArrayEquals(second, restore(reopened, updated))
        directory().listFiles()!!.forEach {
            val text = it.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse(text.contains("confidential draft"))
            assertFalse(text.contains(source.uri))
        }
        assertFalse(File(directory(), "${old.id}.${old.generation}.stage").exists())
    }

    @Test fun staleWritersAndDiscardsCannotRemoveNewerDrafts() {
        val store = store()
        val old = save(store, "first".toByteArray())
        val latest = save(store, "second".toByteArray(), old)
        fails { save(store, "stale".toByteArray(), old) }
        fails { store.discard(old, vault) { true } }
        assertArrayEquals("second".toByteArray(), restore(store, latest))
        store.discard(latest, vault) { true }
        assertTrue(store.list(source.root, vault) { true }.drafts.isEmpty())
    }

    @Test fun interruptedInputAndRevocationPreserveThePreviousRevision() {
        val store = store()
        val old = save(store, "original".toByteArray())
        val broken = object : InputStream() {
            var readOnce = false
            override fun read() = throw IOException("failed")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (readOnce) throw IOException("failed")
                readOnce = true
                b[off] = 1
                return 1
            }
        }
        fails { store.save(source, old, vault, { true }) { broken } }
        var live = true
        val revoked = object : ByteArrayInputStream(ByteArray(100_000)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = super.read(b, off, len)
                live = false
                return n
            }
        }
        fails { store.save(source, old, vault, { live }) { revoked } }
        assertArrayEquals("original".toByteArray(), restore(store, old))
        assertEquals(listOf(old), store.list(source.root, vault) { true }.drafts)
    }

    @Test fun limitsRejectNewDataWithoutReplacingTheOldRevision() {
        val store = VaultPdfDraftStore(directory(), maxDraftBytes = 8, maxStoreBytes = 4096, maxDrafts = 1)
        val old = save(store, "first".toByteArray())
        fails { save(store, ByteArray(9), old) }
        fails { save(store, "other".toByteArray()) }
        assertArrayEquals("first".toByteArray(), restore(store, old))
        val small = VaultPdfDraftStore(directory(), maxDraftBytes = 8, maxStoreBytes = 1)
        fails { save(small, "next".toByteArray(), old) }
        assertArrayEquals("first".toByteArray(), restore(store, old))
    }

    @Test fun wrongVaultAndDamagedStageCannotRestoreOrPruneTheDraft() {
        val store = store()
        val draft = save(store, ByteArray(100_000) { 7 })
        Vault.fromKey(ByteArray(32) { 99 }).use { wrong ->
            val listing = store.list(source.root, wrong) { true }
            assertTrue(listing.drafts.isEmpty())
            assertEquals(listOf(draft.id), listing.unreadableIds)
            fails { store.restore(draft, wrong, { true }, ByteArrayOutputStream()) }
            store.prune(wrong) { true }
        }
        val file = File(directory(), "${draft.id}.${draft.generation}.stage")
        val bytes = file.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        file.writeBytes(bytes)
        val output = ByteArrayOutputStream()
        fails { store.restore(draft, vault, { true }, output) }
        assertEquals(0, output.size())
        assertTrue(file.exists())
    }

    @Test fun pruningRemovesOnlyUnpublishedFilesForReadableJournals() {
        val store = store()
        val draft = save(store, "saved".toByteArray())
        val orphan = File(directory(), "${draft.id}.00000000-0000-0000-0000-000000000000.next")
        val abandoned = File(directory(), "11111111-1111-1111-1111-111111111111.00000000-0000-0000-0000-000000000000.stage")
        orphan.writeBytes(byteArrayOf(1))
        abandoned.writeBytes(byteArrayOf(2))
        Vault.fromKey(ByteArray(32) { 99 }).use { wrong -> store.prune(wrong) { true } }
        assertTrue(orphan.exists())
        assertFalse(abandoned.exists())
        store.prune(vault) { true }
        assertFalse(orphan.exists())
        assertArrayEquals("saved".toByteArray(), restore(store, draft))
    }

    @Test fun pruningKeepsOlderFilesWhenTheSelectedStageIsDamaged() {
        val store = store()
        val draft = save(store, "saved".toByteArray())
        val older = File(directory(), "${draft.id}.00000000-0000-0000-0000-000000000000.stage")
        older.writeBytes(byteArrayOf(1))
        File(directory(), "${draft.id}.${draft.generation}.stage").writeBytes(byteArrayOf(2))
        store.prune(vault) { true }
        assertTrue(older.exists())
        assertEquals(listOf(draft), store.list(source.root, vault) { true }.drafts)
    }

    @Test fun revokedRestoreDoesNotPublishACompleteResult() {
        val store = store()
        val draft = save(store, ByteArray(100_000))
        var live = true
        val output = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) {
                super.write(b, off, len)
                live = false
            }
        }
        fails { store.restore(draft, vault, { live }, output) }
        assertEquals(listOf(draft), store.list(source.root, vault) { true }.drafts)
    }
}
