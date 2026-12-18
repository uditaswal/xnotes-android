package com.xnotes

import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.xnotes.core.crypt.Vault
import com.xnotes.format.DocumentCodec
import com.xnotes.platform.AndroidImageCodec
import com.xnotes.platform.AndroidTextMeasurer
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.PdfNote
import com.xnotes.platform.VaultSession
import com.xnotes.ui.VaultPdfReader
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultDecodeDeviceTest {
    @Test fun oversizedEmbeddedFlowFailsAndClosesPrivateWorkspace() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "vault-decode-${UUID.randomUUID()}").apply { mkdir() }
        val note = File.createTempFile("vault-note", ".xnote", context.cacheDir)
        val pdf = File.createTempFile("vault-pdf", ".pdf", context.cacheDir)
        val key = ByteArray(32) { it.toByte() }
        var assets: File? = null
        try {
            ZipOutputStream(note.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("assets/source.pdf"))
                zip.write("%PDF-1.4".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("flow.xml"))
                val chunk = ByteArray(64 * 1024)
                repeat(129) { zip.write(chunk) }
                zip.closeEntry()
            }
            val attachment = PdfNote(note, "Private.xnote")
            PDDocument.load(TestDocs.fixture("text3.pdf")).use {
                attachment.attachTo(it)
                it.save(pdf)
            }
            attachment.seal(pdf)
            val target = File(folder, "Private.pdf").apply {
                writeBytes(Vault.fromKey(key).use { it.lock(pdf.readBytes()) })
            }
            val uri = DocumentsContract.buildDocumentUriUsingTree(
                tree, "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}/${target.name}",
            ).toString()
            VaultSession.lock()
            check(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
            val codec = DocumentCodec(AndroidImageCodec(), AndroidTextMeasurer())
            try {
                VaultPdfReader.read(context, uri, decode = { input, directory, current ->
                    assets = directory
                    codec.readVault(input, directory, directory, isCurrent = current)
                })
                fail("The oversized embedded flow was accepted")
            } catch (_: IllegalStateException) {
            }
            assertFalse(requireNotNull(assets).exists())
        } finally {
            VaultSession.lock()
            folder.deleteRecursively()
            note.delete()
            pdf.delete()
            key.fill(0)
        }
    }
}
