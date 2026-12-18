package com.xnotes.format

import com.xnotes.core.FakeImageCodec
import com.xnotes.core.FakeTextMeasurer
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class VaultDecodeLimitsTest {
    private fun bundle(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun rejected(block: () -> Unit) {
        try {
            block()
            fail("Expected the vault decoder to reject this input")
        } catch (_: IllegalStateException) {
        }
    }

    @Test fun skippedEntriesCountTowardExpansionAndRevocation() {
        val bytes = bundle("unknown" to ByteArray(8192), "manifest.json" to "{}".toByteArray())
        rejected {
            VaultDecodeZip(bytes.inputStream(), VaultDecodeLimits({ true }, expanded = 1024)).use {
                it.nextEntry
                it.closeEntry()
            }
        }
        var current = true
        rejected {
            VaultDecodeZip(bytes.inputStream(), VaultDecodeLimits({ current })).use {
                it.nextEntry
                current = false
                it.closeEntry()
            }
        }
    }

    @Test fun entryNamesAndAggregateTemplatesAreBounded() {
        val badName = bundle("../escape" to byteArrayOf(1))
        rejected { VaultDecodeZip(badName.inputStream(), VaultDecodeLimits({ true })).use { it.nextEntry } }
        val templates = bundle("templates/a" to ByteArray(6), "templates/b" to ByteArray(6))
        rejected {
            VaultDecodeZip(templates.inputStream(), VaultDecodeLimits({ true }, text = 10)).use {
                it.nextEntry
                it.closeEntry()
                it.nextEntry
                it.closeEntry()
            }
        }
    }

    @Test fun xmlRejectsEntitiesAndExcessiveNesting() {
        val limits = VaultDecodeLimits({ true })
        validateVaultXml("<flow><p>safe</p></flow>".toByteArray(), limits)
        rejected { validateVaultXml("<!DOCTYPE flow [<!ENTITY x 'x'>]><flow>&x;</flow>".toByteArray(), limits) }
        try {
            validateVaultXml(("<a>".repeat(65) + "</a>".repeat(65)).toByteArray(), limits)
            fail("Expected excessive XML nesting to be rejected")
        } catch (_: org.xml.sax.SAXException) {
        }
    }

    @Test fun manifestLimitsDepthAndStringSize() {
        rejected {
            val json = JsonPull(("[".repeat(65) + "]".repeat(65)).reader(), VaultDecodeLimits({ true }))
            repeat(65) { json.beginArray() }
        }
        rejected {
            val json = JsonPull(("\"" + "x".repeat(4 * 1024 * 1024 + 1) + "\"").reader(), VaultDecodeLimits({ true }))
            json.nextString()
        }
    }

    @Test fun failedVaultReadRemovesAlreadyExtractedFiles() {
        val directory = createTempDir(prefix = "vault-decode-")
        try {
            val bytes = bundle("assets/source.pdf" to "%PDF-1.4".toByteArray(), "manifest.json" to "{".toByteArray())
            val codec = DocumentCodec(FakeImageCodec(), FakeTextMeasurer())
            try {
                codec.readVault(bytes.inputStream(), directory, directory) { true }
                fail("Expected an invalid manifest to be rejected")
            } catch (_: XNoteFormatException) {
            }
            assertEquals(0, directory.listFiles().orEmpty().size)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun vaultReadDoesNotDeleteUnrelatedFilesOnRevocation() {
        val directory = createTempDir(prefix = "vault-decode-")
        val unrelated = File(directory, "keep").apply { writeText("owned elsewhere") }
        try {
            val bytes = bundle("assets/source.pdf" to ByteArray(8192))
            val codec = DocumentCodec(FakeImageCodec(), FakeTextMeasurer())
            rejected {
                codec.readVault(bytes.inputStream(), directory, directory) {
                    directory.listFiles().orEmpty().none { it.name.startsWith("src") && it.length() > 0 }
                }
            }
            assertTrue(unrelated.exists())
            assertFalse(directory.listFiles().orEmpty().any { it != unrelated })
        } finally {
            directory.deleteRecursively()
        }
    }
}
