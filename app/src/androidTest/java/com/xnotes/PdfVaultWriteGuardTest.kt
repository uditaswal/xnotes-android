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

}
