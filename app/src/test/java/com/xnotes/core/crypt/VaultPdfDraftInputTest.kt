package com.xnotes.core.crypt

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VaultPdfDraftInputTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun scopedInputRequiresTheWholeCurrentRevision() {
        Vault.fromKey(ByteArray(32) { it.toByte() }).use { vault ->
            val store = VaultPdfDraftStore(File(temporary.root, "drafts"))
            val source = VaultPdfDraftSource("root", "content://example/1", "example|1", DocumentFingerprint(0, "0".repeat(64)))
            val bytes = ByteArray(100_000) { it.toByte() }
            val draft = store.save(source, null, vault, { true }) { bytes.inputStream() }
            assertArrayEquals(bytes, store.withVerifiedInput(draft, vault, { true }) { it.readBytes() })
            try {
                store.withVerifiedInput(draft, vault, { true }) { it.read() }
                fail("Partial consumption was accepted")
            } catch (_: IllegalStateException) {
            }
            val next = store.save(source, draft, vault, { true }) { "next".byteInputStream() }
            try {
                store.withVerifiedInput(draft, vault, { true }) { it.readBytes() }
                fail("A stale draft was accepted")
            } catch (_: IllegalStateException) {
            }
            assertEquals(2L, next.revision)
        }
    }
}
