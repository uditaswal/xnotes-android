package com.xnotes.platform

import com.xnotes.core.crypt.Vault
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class VaultPdfWorkspaceTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun vault() = Vault.fromKey(ByteArray(32) { it.toByte() })
    private fun pdf() = "%PDF-1.7\n".toByteArray() + ByteArray(150_000) { it.toByte() }

    @Test
    fun leasesKeepFilesUntilTheLastConsumerCloses() {
        val dir = temporary.newFolder()
        vault().use { vault ->
            VaultPdfWorkspace(dir, { _, _ -> true }).use { workspace ->
                val lease = workspace.open("root", 1, vault, ByteArrayInputStream(vault.lock(pdf())))
                val file = lease.source
                val assets = lease.assets
                File(assets, "image").writeText("asset")
                assertTrue(lease.owns(file))
                assertTrue(lease.owns(File(assets, "image")))
                assertFalse(lease.owns(File(dir, "outside.pdf")))
                val renderer = lease.retain()
                lease.close()
                lease.close()
                assertTrue(file.exists())
                assertArrayEquals(pdf(), renderer.source.readBytes())
                renderer.close()
                assertFalse(file.exists())
                assertFalse(assets.exists())
            }
        }
    }

    @Test
    fun damagedAndOversizedStreamsLeaveNoSessionFiles() {
        val dir = temporary.newFolder()
        vault().use { vault ->
            val sealed = vault.lock(pdf())
            val damaged = sealed.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
            VaultPdfWorkspace(dir, { _, _ -> true }).use { workspace ->
                for (bytes in listOf(damaged, sealed.copyOf(sealed.size - 1))) {
                    try {
                        workspace.open("root", 1, vault, ByteArrayInputStream(bytes)).close()
                        fail("Damaged content was published")
                    } catch (_: Exception) {
                    }
                    assertFalse(dir.listFiles()!!.any { it.name.startsWith("session-") })
                }
            }
            VaultPdfWorkspace(dir, { _, _ -> true }, maxBytes = 10).use { workspace ->
                try {
                    workspace.open("root", 1, vault, ByteArrayInputStream(sealed)).close()
                    fail("Oversized content was published")
                } catch (_: Exception) {
                }
                assertFalse(dir.listFiles()!!.any { it.name.startsWith("session-") })
            }
        }
    }

    @Test
    fun revokedGenerationCannotRetainOrAccessAFile() {
        val dir = temporary.newFolder()
        var current = true
        vault().use { vault ->
            VaultPdfWorkspace(dir, { _, _ -> current }).use { workspace ->
                val lease = workspace.open("root", 1, vault, ByteArrayInputStream(vault.lock(pdf())))
                val file = lease.source
                current = false
                for (action in listOf<() -> Unit>({ lease.source }, { lease.retain().close() })) {
                    try {
                        action()
                        fail("Revoked lease was usable")
                    } catch (_: IllegalStateException) {
                    }
                }
                assertTrue(file.exists())
                lease.close()
                assertFalse(file.exists())
            }
        }
    }

    @Test
    fun wrongKeysAndRevocationDuringOpeningPublishNothing() {
        val dir = temporary.newFolder()
        vault().use { vault ->
            val sealed = vault.lock(pdf())
            VaultPdfWorkspace(dir, { _, _ -> true }).use { workspace ->
                Vault.fromKey(ByteArray(32) { 42 }).use { wrong ->
                    try {
                        workspace.open("root", 1, wrong, ByteArrayInputStream(sealed)).close()
                        fail("A wrong key opened the PDF")
                    } catch (_: Exception) {
                    }
                }
                assertFalse(dir.listFiles()!!.any { it.name.startsWith("session-") })
            }
            var checks = 0
            VaultPdfWorkspace(dir, { _, _ -> ++checks < 3 }).use { workspace ->
                try {
                    workspace.open("root", 1, vault, ByteArrayInputStream(sealed)).close()
                    fail("A revoked opening published a PDF")
                } catch (_: IllegalStateException) {
                }
                assertFalse(dir.listFiles()!!.any { it.name.startsWith("session-") })
            }
        }
    }

    @Test
    fun startupRemovesAbandonedSessionsOnlyAfterObtainingTheProcessLock() {
        val dir = temporary.newFolder()
        val stale = File(dir, "session-old").apply { mkdirs() }
        File(stale, "source.pdf").writeText("old")
        VaultPdfWorkspace(dir, { _, _ -> true }).use { workspace ->
            assertFalse(stale.exists())
            vault().use { vault ->
                val lease = workspace.open("root", 1, vault, ByteArrayInputStream(vault.lock(pdf())))
                val file = lease.source
                try {
                    VaultPdfWorkspace(dir, { _, _ -> true }).close()
                    fail("A second owner acquired the workspace")
                } catch (_: IllegalStateException) {
                }
                assertTrue(file.exists())
                lease.close()
            }
        }
    }
    @Test
    fun stalledOrRevokedProviderReadsLeaveNoWorkspace() {
        val dir = temporary.newFolder()
        vault().use { vault ->
            val sealed = vault.lock(pdf())
            var current = true
            VaultPdfWorkspace(dir, { _, _ -> current }).use { workspace ->
                val stalled = object : java.io.InputStream() {
                    override fun read() = -1
                    override fun read(b: ByteArray, off: Int, len: Int) = 0
                }
                try {
                    workspace.open("root", 1, vault, stalled).close()
                    fail("A stalled source was published")
                } catch (_: Exception) {
                }
                val revoked = object : ByteArrayInputStream(sealed) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int =
                        super.read(b, off, len).also { current = false }
                }
                try {
                    workspace.open("root", 1, vault, revoked).close()
                    fail("A revoked source was published")
                } catch (_: Exception) {
                }
                assertFalse(dir.listFiles()!!.any { it.name.startsWith("session-") })
            }
        }
    }

    @Test
    fun failedStartupInspectionReleasesTheProcessLock() {
        val dir = temporary.newFolder()
        val unreadable = object : File(dir.path) {
            override fun listFiles(): Array<File>? = null
        }
        try {
            VaultPdfWorkspace(unreadable, { _, _ -> true }).close()
            fail("An uninspectable workspace was accepted")
        } catch (_: IllegalStateException) {
        }
        VaultPdfWorkspace(dir, { _, _ -> true }).close()
    }

}
