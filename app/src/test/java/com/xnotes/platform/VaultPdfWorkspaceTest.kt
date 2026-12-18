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
            testWorkspace(dir, { _, _ -> true }).use { workspace ->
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
    fun lastCloseQueuesCleanupAndKeepsWorkspaceLockedUntilItFinishes() {
        val dir = temporary.newFolder()
        val tasks = mutableListOf<Runnable>()
        vault().use { vault ->
            val workspace = VaultPdfWorkspace(dir, { _, _ -> true }, cleanup = java.util.concurrent.Executor { tasks.add(it) })
            val lease = workspace.open("root", 1, vault, ByteArrayInputStream(vault.lock(pdf())))
            val file = lease.source
            val retained = lease.retain()
            lease.close()
            assertTrue(tasks.isEmpty())
            retained.close()
            assertTrue(file.exists())
            assertTrue(tasks.size == 1)
            try {
                workspace.close()
                fail("The workspace closed before cleanup")
            } catch (_: IllegalStateException) {
            }
            tasks.single().run()
            assertFalse(file.exists())
            workspace.close()
        }
    }

    @Test
    fun slowRestoreDoesNotHoldTheLeaseLock() {
        val dir = temporary.newFolder()
        val entered = java.util.concurrent.CountDownLatch(1)
        val resume = java.util.concurrent.CountDownLatch(1)
        val workers = java.util.concurrent.Executors.newFixedThreadPool(2)
        vault().use { vault ->
            testWorkspace(dir, { _, _ -> true }).use { workspace ->
                val lease = workspace.open("root", 1, vault, ByteArrayInputStream(vault.lock(pdf())))
                val restore = workers.submit<VaultPdfWorkspace.Lease> {
                    workspace.restoreBundle("root", 1) {
                        entered.countDown()
                        check(resume.await(5, java.util.concurrent.TimeUnit.SECONDS))
                        it.write(1)
                    }
                }
                try {
                    assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    workers.submit { lease.close() }.get(2, java.util.concurrent.TimeUnit.SECONDS)
                } finally {
                    resume.countDown()
                    restore.get(5, java.util.concurrent.TimeUnit.SECONDS).close()
                    workers.shutdownNow()
                }
            }
        }
    }

    @Test
    fun damagedAndOversizedStreamsLeaveNoSessionFiles() {
        val dir = temporary.newFolder()
        vault().use { vault ->
            val sealed = vault.lock(pdf())
            val damaged = sealed.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
            testWorkspace(dir, { _, _ -> true }).use { workspace ->
                for (bytes in listOf(damaged, sealed.copyOf(sealed.size - 1))) {
                    try {
                        workspace.open("root", 1, vault, ByteArrayInputStream(bytes)).close()
                        fail("Damaged content was published")
                    } catch (_: Exception) {
                    }
                    assertFalse(dir.listFiles()!!.any { it.name.startsWith("session-") })
                }
            }
            testWorkspace(dir, { _, _ -> true }, maxBytes = 10).use { workspace ->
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
            testWorkspace(dir, { _, _ -> current }).use { workspace ->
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
            testWorkspace(dir, { _, _ -> true }).use { workspace ->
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
            testWorkspace(dir, { _, _ -> ++checks < 3 }).use { workspace ->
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
        testWorkspace(dir, { _, _ -> true }).use { workspace ->
            assertFalse(stale.exists())
            vault().use { vault ->
                val lease = workspace.open("root", 1, vault, ByteArrayInputStream(vault.lock(pdf())))
                val file = lease.source
                try {
                    testWorkspace(dir, { _, _ -> true }).close()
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
            testWorkspace(dir, { _, _ -> current }).use { workspace ->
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
            testWorkspace(unreadable, { _, _ -> true }).close()
            fail("An uninspectable workspace was accepted")
        } catch (_: IllegalStateException) {
        }
        testWorkspace(dir, { _, _ -> true }).close()
    }

}

private fun testWorkspace(
    directory: File,
    authorized: (String, Long) -> Boolean,
    maxBytes: Long = 1024L * 1024 * 1024,
) = VaultPdfWorkspace(directory, authorized, maxBytes, java.util.concurrent.Executor { it.run() })
