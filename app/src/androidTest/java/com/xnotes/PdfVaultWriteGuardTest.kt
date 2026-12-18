package com.xnotes

import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.crypt.Vault
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.PdfExports
import java.io.File
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfVaultWriteGuardTest {
    @Test fun pdfReplacementAndExportLeaveASealedDocumentUntouched() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "pdf-guard-${UUID.randomUUID()}").apply { mkdir() }
        val original = TestDocs.fixture("text3.pdf").readBytes()
        val sealed = Vault.fromKey(ByteArray(32) { it.toByte() }).use { it.lock(original) }
        val target = File(folder, "Private.pdf").apply { writeBytes(sealed) }
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}/${target.name}",
        ).toString()
        val replacement = File.createTempFile("replacement", ".pdf", context.cacheDir).apply { writeBytes(original) }
        try {
            PdfExports.init(context)
            assertFalse(PdfExports.replace(uri, target.name, replacement))
            assertFalse(PdfExports.exportNow(uri, target.name))
            assertArrayEquals(sealed, target.readBytes())
            assertTrue(replacement.exists())
        } finally {
            replacement.delete()
            folder.deleteRecursively()
            original.fill(0)
        }
    }

    @Test fun interruptedVaultWriteBlocksOrdinaryReplacementEvenWithEmptyProvider() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "pdf-pending-${UUID.randomUUID()}").apply { mkdir() }
        val original = TestDocs.fixture("text3.pdf").readBytes()
        val key = ByteArray(32) { it.toByte() }
        val target = File(folder, "Private.pdf").apply {
            writeBytes(Vault.fromKey(key).use { it.lock(original) })
        }
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}/${target.name}",
        ).toString()
        val replacement = File.createTempFile("replacement", ".pdf", context.cacheDir).apply { writeBytes(original) }
        val transactions = com.xnotes.core.crypt.VaultDocumentTransaction(
            File(context.noBackupFilesDir, "vault-pdf-transactions"),
        )
        var failWrite = true
        val document = object : com.xnotes.core.crypt.VaultTransactionDocument {
            override val uri = uri
            override val identity = PdfExports.keyOf(uri)
            override fun read() = target.inputStream()
            override fun replace(): java.io.OutputStream {
                if (failWrite) {
                    target.outputStream().close()
                    throw java.io.IOException("Simulated interrupted provider")
                }
                return target.outputStream()
            }
        }
        try {
            PdfExports.init(context)
            Vault.fromKey(key).use { vault ->
                val before = transactions.currentFingerprint(document)
                try {
                    transactions.replace(
                        document, vault, before,
                        com.xnotes.core.crypt.VaultDocumentFormat.SEALED,
                        com.xnotes.core.crypt.VaultDocumentFormat.SEALED,
                    ) { original.inputStream() }
                    org.junit.Assert.fail("The simulated write succeeded")
                } catch (_: java.io.IOException) {
                }
                assertTrue(target.length() == 0L)
                val record = com.xnotes.platform.VaultPdfTransactions.pending(context, uri).single()
                assertFalse(PdfExports.replace(uri, target.name, replacement))
                assertFalse(PdfExports.exportNow(uri, target.name))
                assertTrue(target.length() == 0L)
                assertTrue(replacement.exists())
                assertTrue(com.xnotes.platform.VaultPdfTransactions.pending(context, uri).single() == record)
                failWrite = false
                transactions.recover(
                    record, document, vault, com.xnotes.core.crypt.VaultTransactionChoice.ORIGINAL,
                    transactions.currentFingerprint(document),
                )
                assertArrayEquals(original, vault.unlock(target.readBytes()))
            }
        } finally {
            // Remove only this test's journal and stages if the assertion failed.
            val dir = File(context.noBackupFilesDir, "vault-pdf-transactions")
            val ids = runCatching { com.xnotes.platform.VaultPdfTransactions.pending(context, uri).map { it.id } }.getOrDefault(emptyList())
            dir.listFiles()?.filter { file -> ids.any { file.name.startsWith("$it.") } }?.forEach { it.delete() }
            replacement.delete()
            folder.deleteRecursively()
            original.fill(0)
            key.fill(0)
        }
    }

}
