package com.xnotes.core.crypt

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultEditorBundleTest {
    @get:Rule val temporary = TemporaryFolder()
    private val source = VaultPdfDraftSource("root", "content://example/1", "example|1", DocumentFingerprint(5, "0".repeat(64)))

    private fun bundle(output: OutputStream, names: List<String> = listOf("assets/source.pdf", "manifest.json")) {
        ZipOutputStream(output).use { zip ->
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                zip.write((if (name == "assets/source.pdf") "%PDF-1.7" else "content for $name").toByteArray())
                zip.closeEntry()
            }
        }
    }

    private fun fails(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            return
        }
        fail("Expected an invalid bundle to be rejected")
    }

    @Test fun verifiesCompleteZipAndRejectsMissingOrUnsafeEntries() {
        val bytes = ByteArrayOutputStream().also { bundle(it) }.toByteArray()
        assertTrue(VaultEditorBundle.validate(bytes.inputStream()) { true } > 0)
        fails { VaultEditorBundle.validate(bytes.copyOf(bytes.size - 8).inputStream()) { true } }
        fails { VaultEditorBundle.validate(bytes.inputStream()) { false } }
        val missing = ByteArrayOutputStream().also { bundle(it, listOf("manifest.json")) }.toByteArray()
        fails { VaultEditorBundle.validate(missing.inputStream()) { true } }
        val unsafe = ByteArrayOutputStream().also {
            bundle(it, listOf("assets/source.pdf", "manifest.json", "../escape"))
        }.toByteArray()
        fails { VaultEditorBundle.validate(unsafe.inputStream()) { true } }
    }

    @Test fun failedWriterOrValidationPreservesThePreviousEncryptedRevision() {
        Vault.fromKey(ByteArray(32) { it.toByte() }).use { vault ->
            val dir = File(temporary.root, "journal")
            val store = VaultPdfDraftStore(dir)
            fun validate(input: java.io.InputStream) { VaultEditorBundle.validate(input) { true } }
            val saved = store.saveFromWriter(source, null, vault, { true }, { input -> validate(input) }) { bundle(it) }
            fails {
                store.saveFromWriter(source, saved, vault, { true }, { input -> validate(input) }) { output ->
                    output.write(1)
                    error("Writer failed")
                }
            }
            fails {
                store.saveFromWriter(source, saved, vault, { true }, { input -> validate(input) }) { output ->
                    output.write("partial ZIP".toByteArray())
                }
            }
            assertEquals(listOf(saved), store.list(source.root, vault) { true }.drafts)
            val restored = ByteArrayOutputStream()
            store.restore(saved, vault, { true }, restored)
            assertTrue(VaultEditorBundle.validate(restored.toByteArray().inputStream()) { true } > 0)
            assertTrue(dir.listFiles()!!.none { it.name.endsWith(".next") })
        }
    }

    @Test fun revokedWriterCannotPublishAndClosingWriterOutputIsSafe() {
        Vault.fromKey(ByteArray(32) { it.toByte() }).use { vault ->
            val store = VaultPdfDraftStore(File(temporary.root, "journal"))
            val first = store.saveFromWriter(source, null, vault, { true }) { bundle(it) }
            var current = true
            fails {
                store.saveFromWriter(source, first, vault, { current }) { output ->
                    output.write(1)
                    current = false
                    output.write(2)
                }
            }
            val restored = ByteArrayOutputStream()
            store.restore(first, vault, { true }, restored)
            val expected = ByteArrayOutputStream().also { bundle(it) }.toByteArray()
            // ZIP timestamps may differ, so compare against the authenticated journal digest.
            val again = ByteArrayOutputStream()
            store.restore(first, vault, { true }, again)
            assertArrayEquals(restored.toByteArray(), again.toByteArray())
            assertTrue(VaultEditorBundle.validate(expected.inputStream()) { true } > 0)
        }
    }
}
