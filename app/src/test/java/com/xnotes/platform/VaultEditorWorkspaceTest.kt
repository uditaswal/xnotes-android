package com.xnotes.platform

import com.xnotes.core.crypt.Vault
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultEditorWorkspaceTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun restoredBundleAndAssetsLiveUntilTheLastLeaseCloses() {
        val directory = temporary.newFolder()
        val bundle = "editor bundle".toByteArray()
        editorTestWorkspace(directory, { _, _ -> true }).use { workspace ->
            val lease = workspace.restoreBundle("root", 1) { output ->
                output.use { it.write(bundle) }
            }
            val source = lease.source
            val asset = File(lease.assets, "source.pdf").apply { writeText("%PDF-") }
            val retained = lease.retain()
            lease.close()
            assertTrue(source.exists())
            assertTrue(retained.owns(asset))
            assertArrayEquals(bundle, retained.source.readBytes())
            retained.close()
            assertFalse(source.exists())
            assertFalse(asset.exists())
        }
    }

    @Test fun revokedOrOversizedRestorePublishesNoFiles() {
        val directory = temporary.newFolder()
        var current = true
        editorTestWorkspace(directory, { _, _ -> current }, maxBytes = 4).use { workspace ->
            try {
                workspace.restoreBundle("root", 1) { it.write(ByteArray(5)) }.close()
                fail("An oversized bundle was accepted")
            } catch (_: IllegalStateException) {
            }
            try {
                workspace.restoreBundle("root", 1) {
                    it.write(1)
                    current = false
                    it.write(2)
                }.close()
                fail("A revoked bundle was accepted")
            } catch (_: IllegalStateException) {
            }
            assertFalse(directory.listFiles()!!.any { it.name.startsWith("session-") })
        }
    }
}

private fun editorTestWorkspace(
    directory: File,
    authorized: (String, Long) -> Boolean,
    maxBytes: Long = 1024L * 1024 * 1024,
) = VaultPdfWorkspace(directory, authorized, maxBytes, java.util.concurrent.Executor { it.run() })
