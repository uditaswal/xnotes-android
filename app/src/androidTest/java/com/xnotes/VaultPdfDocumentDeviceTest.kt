package com.xnotes

import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.crypt.Vault
import com.xnotes.core.model.Document
import com.xnotes.ui.VaultPdfOwners
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.VaultPdfDocument
import com.xnotes.platform.VaultSession
import java.io.File
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultPdfDocumentDeviceTest {
    @Test fun scopedSourceSavesSealedAndRejectsRevokedGeneration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "pdf-session-${UUID.randomUUID()}").apply { mkdir() }
        val original = TestDocs.fixture("text3.pdf").readBytes()
        val updated = original + "\n% updated\n".toByteArray()
        val key = ByteArray(32) { it.toByte() }
        val target = File(folder, "Private.pdf").apply {
            writeBytes(Vault.fromKey(key).use { it.lock(original) })
        }
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}/${target.name}",
        ).toString()
        try {
            VaultSession.lock()
            assertTrue(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
            VaultPdfDocument.open(context, uri).use { document ->
                val tab = document.retain()
                document.close()
                tab.use {
                    tab.retainSource().use { source ->
                        assertArrayEquals(original, source.source.readBytes())
                        val renderer = tab.openRenderer(source.source)
                        try {
                            assertTrue(renderer.pageCount > 0)
                            val draft = tab.checkpoint { updated.inputStream() }
                            try {
                                tab.commitCheckpoint(draft) { original.inputStream() }
                                fail("A different snapshot was committed")
                            } catch (_: IllegalStateException) {
                            }
                            assertArrayEquals(original, Vault.fromKey(key).use { it.unlock(target.readBytes()) })
                            tab.save { updated.inputStream() }
                            assertArrayEquals(updated, Vault.fromKey(key).use { it.unlock(target.readBytes()) })
                            assertFalse(target.readBytes().contentEquals(updated))
                            VaultSession.lock()
                            try {
                                tab.save { original.inputStream() }
                                fail("A revoked session saved a PDF")
                            } catch (_: IllegalStateException) {
                            }
                            try {
                                source.source
                                fail("A revoked lease exposed its source")
                            } catch (_: IllegalStateException) {
                            }
                            assertTrue(renderer.pageSizePoints(0) == null)
                        } finally {
                            renderer.close()
                        }
                    }
                }
            }
        } finally {
            VaultSession.lock()
            folder.deleteRecursively()
            key.fill(0)
        }
    }

    @Test fun checkpointRejectsDifferentBytesAndPreservesDraftForRecovery() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "pdf-checkpoint-${UUID.randomUUID()}").apply { mkdir() }
        val key = ByteArray(32) { it.toByte() }
        val original = TestDocs.fixture("text3.pdf").readBytes()
        val updated = original + "\n% checkpoint\n".toByteArray()
        val target = File(folder, "Private.pdf").apply { writeBytes(Vault.fromKey(key).use { it.lock(original) }) }
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}/${target.name}",
        ).toString()
        try {
            VaultSession.lock()
            assertTrue(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
            VaultPdfDocument.open(context, uri).use { document ->
                val draft = document.checkpoint { updated.inputStream() }
                try {
                    document.commitCheckpoint(draft) { original.inputStream() }
                    fail("A different PDF was committed")
                } catch (_: IllegalStateException) {
                }
                assertArrayEquals(original, Vault.fromKey(key).use { it.unlock(target.readBytes()) })
                val restored = java.io.ByteArrayOutputStream()
                com.xnotes.platform.VaultPdfDrafts.restore(context, draft, restored)
                assertArrayEquals(updated, restored.toByteArray())
                assertTrue(document.commitCheckpoint(draft) { updated.inputStream() })
                assertArrayEquals(updated, Vault.fromKey(key).use { it.unlock(target.readBytes()) })
            }
        } finally {
            VaultSession.lock()
            folder.deleteRecursively()
            key.fill(0)
        }
    }

    @Test fun revokedCheckpointCanBeRecoveredAfterAuthentication() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "pdf-revoke-${UUID.randomUUID()}").apply { mkdir() }
        val key = ByteArray(32) { it.toByte() }
        val original = TestDocs.fixture("text3.pdf").readBytes()
        val updated = original + "\n% checkpoint\n".toByteArray()
        val target = File(folder, "Private.pdf").apply { writeBytes(Vault.fromKey(key).use { it.lock(original) }) }
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}/${target.name}",
        ).toString()
        try {
            VaultSession.lock()
            assertTrue(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
            VaultPdfDocument.open(context, uri).use { document ->
                val draft = document.checkpoint { updated.inputStream() }
                VaultSession.lock()
                try {
                    document.commitCheckpoint(draft) { updated.inputStream() }
                    fail("A revoked checkpoint was committed")
                } catch (_: IllegalStateException) {
                }
                assertArrayEquals(original, Vault.fromKey(key).use { it.unlock(target.readBytes()) })
                assertTrue(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
                val restored = java.io.ByteArrayOutputStream()
                com.xnotes.platform.VaultPdfDrafts.restore(context, draft, restored)
                assertArrayEquals(updated, restored.toByteArray())
                com.xnotes.platform.VaultPdfDrafts.discard(context, draft)
            }
        } finally {
            VaultSession.lock()
            folder.deleteRecursively()
            key.fill(0)
        }
    }

    @Test fun parkedOwnerCanReleaseWhileSnapshotRetainsTheSource() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "pdf-owner-${UUID.randomUUID()}").apply { mkdir() }
        val key = ByteArray(32) { it.toByte() }
        val original = TestDocs.fixture("text3.pdf").readBytes()
        val target = File(folder, "Private.pdf").apply { writeBytes(Vault.fromKey(key).use { it.lock(original) }) }
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${folder.name}/${target.name}",
        ).toString()
        val document = Document(path = uri)
        try {
            VaultSession.lock()
            assertTrue(VaultSession.unlocked(tree.toString(), Vault.fromKey(key), VaultSession.ticket()))
            VaultPdfDocument.open(context, uri).use { vault ->
                VaultPdfOwners.attach(document, vault.retain())
                val snapshot = requireNotNull(VaultPdfOwners.retain(document))
                snapshot.use {
                    val source = snapshot.retainSource()
                    source.use {
                        val file = source.source
                        VaultPdfOwners.release(document)
                        assertTrue(file.exists())
                        assertArrayEquals(original, file.readBytes())
                    }
                    VaultSession.lock()
                    assertFalse(snapshot.isAvailable())
                    try {
                        snapshot.retain().close()
                        fail("A revoked tab was retained")
                    } catch (_: IllegalStateException) {
                    }
                }
            }
        } finally {
            VaultPdfOwners.release(document)
            VaultSession.lock()
            folder.deleteRecursively()
            key.fill(0)
        }
    }
}
