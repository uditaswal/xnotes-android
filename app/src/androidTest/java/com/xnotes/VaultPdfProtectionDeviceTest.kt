package com.xnotes

import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.crypt.Vault
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.PdfExports
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultPdfProtection
import com.xnotes.platform.VaultPdfConsumers
import com.xnotes.platform.VaultPdfDocument
import com.xnotes.platform.VaultSession
import java.io.File
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultPdfProtectionDeviceTest {
    @Test fun conversionPreservesBytesAndHonorsFolderAndSession() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "pdf-protection-${UUID.randomUUID()}").apply { mkdir() }
        val original = TestDocs.fixture("text3.pdf").readBytes()
        val file = File(folder, "Private.pdf").apply { writeBytes(original) }
        val folderId = "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}"
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, "$folderId/${file.name}").toString()
        val key = ByteArray(32) { it.toByte() }
        fun rejected(block: () -> Unit) {
            try {
                block()
                fail("Expected conversion to be rejected")
            } catch (_: IllegalStateException) {
            }
        }
        VaultSession.lock()
        try {
            PdfExports.init(context)
            assertTrue(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
            val generation = VaultSession.ticket()
            rejected { VaultPdfProtection.change(context, uri, true, generation) { false } }
            assertArrayEquals(original, file.readBytes())
            val reader = VaultPdfConsumers.acquire(uri)
            val secondReader = VaultPdfConsumers.acquire(uri)
            try {
                reader.close()
                rejected { VaultPdfProtection.change(context, uri, true, generation) { true } }
            } finally {
                reader.close()
                secondReader.close()
            }
            VaultPdfConsumers.conversion(uri).use {
                rejected { VaultPdfConsumers.acquire(uri).close() }
            }
            // Older OCR entries have only a content hash and no source mapping.
            val legacy = File(com.xnotes.platform.PdfOcr.folder(context), "${"a".repeat(64)}.json")
            legacy.parentFile!!.mkdirs()
            legacy.writeText("[[]]")
            val thumbs = com.xnotes.platform.NoteThumbnailCache(File(context.filesDir, "note_thumbs"))
            val thumbGeneration = thumbs.useTheme("vault-test")
            thumbs.store("private", android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888), thumbGeneration)
            assertTrue(VaultPdfProtection.change(context, uri, true, generation) { true }.changed)
            assertTrue(!legacy.exists())
            assertTrue(!thumbs.isCurrent(thumbGeneration))
            thumbs.store("private", android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888), thumbGeneration)
            assertTrue(thumbs.load("private", thumbs.generation()) == null)
            val owner = VaultPdfDocument.open(context, uri)
            val source = owner.retainSource().use { it.source }
            val renderer = owner.openRenderer(source)
            owner.close()
            try {
                rejected { VaultPdfProtection.change(context, uri, false, generation) { true } }
            } finally {
                renderer.closeAndWait()
            }
            assertArrayEquals(original, Vault.fromKey(key).use { it.unlock(file.readBytes()) })
            assertTrue(VaultFiles.setFolderLocked(context, tree.toString(), folderId, true))
            rejected { VaultPdfProtection.change(context, uri, false, generation) { true } }
            assertTrue(VaultFiles.setFolderLocked(context, tree.toString(), folderId, false))
            VaultSession.lock()
            rejected { VaultPdfProtection.change(context, uri, false, generation) { true } }
            assertTrue(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
            assertTrue(VaultPdfProtection.change(context, uri, false, VaultSession.ticket()) { true }.changed)
            assertArrayEquals(original, file.readBytes())
        } finally {
            VaultSession.lock()
            folder.deleteRecursively()
            key.fill(0)
        }
    }
}
