package com.xnotes

import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.crypt.Vault
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.PdfExports
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultPdfProtection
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
            assertTrue(VaultPdfProtection.change(context, uri, true, generation) { true }.changed)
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
