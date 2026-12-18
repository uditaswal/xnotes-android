package com.xnotes

import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.crypt.Vault
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.xnotes.core.model.Document
import com.xnotes.platform.PdfNote
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.VaultSession
import com.xnotes.ui.VaultPdfOwners
import com.xnotes.ui.VaultPdfReader
import java.io.File
import java.io.IOException
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultPdfReaderDeviceTest {
    @Test fun authenticatedPdfIsOwnedByThePrivateWorkspace() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "vault-reader-${UUID.randomUUID()}").apply { mkdir() }
        val original = TestDocs.fixture("text3.pdf").readBytes()
        val key = ByteArray(32) { it.toByte() }
        val target = File(folder, "Private.pdf").apply { writeBytes(Vault.fromKey(key).use { it.lock(original) }) }
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}/${target.name}",
        ).toString()
        try {
            VaultSession.lock()
            assertTrue(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
            val doc = VaultPdfReader.read(context, uri, decode = { _, _, _ -> error("Unexpected embedded note") })
            try {
                assertTrue(VaultPdfOwners.contains(doc))
                val file = requireNotNull(doc.pdfFile)
                assertTrue(file.canonicalPath.startsWith(context.noBackupFilesDir.canonicalPath + File.separator))
                assertArrayEquals(original, file.readBytes())
                assertTrue(doc.pages.isNotEmpty())
                VaultSession.lock()
                assertTrue(VaultPdfOwners.revoked(doc))
            } finally {
                VaultPdfOwners.release(doc)
            }
        } finally {
            VaultSession.lock()
            folder.deleteRecursively()
            key.fill(0)
        }
    }

    @Test fun innerPasswordPdfCannotFallBackToTheOrdinaryPasswordWorkspace() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "vault-password-${UUID.randomUUID()}").apply { mkdir() }
        val key = ByteArray(32) { it.toByte() }
        val target = File(folder, "Private.pdf").apply {
            writeBytes(Vault.fromKey(key).use { it.lock(TestDocs.fixture("password-1234.pdf").readBytes()) })
        }
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}/${target.name}",
        ).toString()
        try {
            VaultSession.lock()
            assertTrue(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
            try {
                val doc = VaultPdfReader.read(context, uri, decode = { _, _, _ -> error("Unexpected embedded note") })
                VaultPdfOwners.release(doc)
                fail("A password PDF was opened without a private password session")
            } catch (_: IOException) {
            }
            assertFalse(VaultPdfReader.editorReady())
        } finally {
            VaultSession.lock()
            folder.deleteRecursively()
            key.fill(0)
        }
    }

    @Test fun embeddedNoteExtractsOnlyIntoTheOwnedWorkspace() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "vault-embedded-${UUID.randomUUID()}").apply { mkdir() }
        val note = File.createTempFile("test-note", ".xnote", context.cacheDir)
        val pdf = File.createTempFile("test-pdf", ".pdf", context.cacheDir)
        val key = ByteArray(32) { it.toByte() }
        val payload = "synthetic embedded note".toByteArray()
        try {
            note.writeBytes(payload)
            val attachment = PdfNote(note, "Private.xnote")
            PDDocument.load(TestDocs.fixture("text3.pdf")).use {
                attachment.attachTo(it)
                it.save(pdf)
            }
            attachment.seal(pdf)
            val target = File(folder, "Private.pdf").apply { writeBytes(Vault.fromKey(key).use { it.lock(pdf.readBytes()) }) }
            val uri = DocumentsContract.buildDocumentUriUsingTree(
                tree, "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}/${target.name}",
            ).toString()
            VaultSession.lock()
            assertTrue(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
            var extracted: File? = null
            val doc = VaultPdfReader.read(context, uri, decode = { input, assets, _ ->
                assertArrayEquals(payload, input.readBytes())
                val image = File(assets, "image").apply { writeText("private image") }
                extracted = image
                Document()
            })
            try {
                assertTrue(VaultPdfOwners.contains(doc))
                assertTrue(requireNotNull(extracted).canonicalPath.startsWith(context.noBackupFilesDir.canonicalPath + File.separator))
            } finally {
                VaultPdfOwners.release(doc)
            }
            assertFalse(requireNotNull(extracted).exists())
        } finally {
            VaultSession.lock()
            folder.deleteRecursively()
            note.delete()
            pdf.delete()
            key.fill(0)
        }
    }
}
