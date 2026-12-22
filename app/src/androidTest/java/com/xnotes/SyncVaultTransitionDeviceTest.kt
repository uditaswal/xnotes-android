package com.xnotes

import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.crypt.Bip39
import com.xnotes.core.crypt.Vault
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.CommentSidecarStore
import com.xnotes.platform.MarkdownNoteStore
import com.xnotes.platform.sync.LocalTree
import com.xnotes.platform.sync.SafFolder
import com.xnotes.platform.sync.SyncHost
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the note/comment transition used when a locked note arrives from Drive. */
@RunWith(AndroidJUnit4::class)
class SyncVaultTransitionDeviceTest {
    @Test fun lockedReplacementSealsCommentsAndFailedReplacementRollsThemBack() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val base = AppStorageDocumentsProvider.treeUri(context)
        val directory = File(AppStorageDocumentsProvider.rootDir(context), "sync-vault-${java.util.UUID.randomUUID()}")
        check(directory.mkdir())
        val treeId = "${DocumentsContract.getTreeDocumentId(base)}/${directory.name}"
        val tree = DocumentsContract.buildTreeDocumentUri(base.authority, treeId)
        val source = File.createTempFile("sync-locked-", ".bin", context.cacheDir)
        try {
            val words = context.resources.openRawResource(R.raw.bip39_english).bufferedReader().use { it.readLines() }
            val made = Vault.create("password".toCharArray(), Bip39(words), 1_000)
            made.vault.use { vault ->
                File(directory, ".xnotes-vault").mkdirs()
                File(directory, ".xnotes-vault/keys.bin").writeBytes(made.keyFile.toBytes())
                val note = File(directory, "private.md").apply { writeText("local note") }
                val comments = File(directory, ".private.md.comments.json").apply { writeText("local comments") }
                source.writeBytes(vault.lock("remote locked note".toByteArray()))
                val sidecars = CommentSidecarStore(context, MarkdownNoteStore(context, context.cacheDir))
                var refuse = true
                val host = object : SyncHost {
                    override val root: String = tree.toString()
                    override fun busy(uri: String) = false
                    override fun trash(uri: String) = false
                    override fun keepInTrash(file: File, name: String, folder: List<String>) = false
                    override fun replaceProtectingComments(uri: String, replace: () -> Boolean): Boolean =
                        sidecars.changeProtection(uri, vault, true) { protect -> protect && !refuse && replace() }
                    override fun replaced(uri: String) = Unit
                    override fun moved(old: String, new: String, name: String?) = Unit
                    override fun changed() = Unit
                    override fun templatesChanged() = Unit
                    override fun cover(uri: String, name: String, modified: Long): ByteArray? = null
                }
                val folder = SafFolder(LocalTree(context, tree.toString()), { true }) { host }
                assertFalse(folder.overwrite("private.md", source))
                assertEquals("local note", note.readText())
                assertEquals("local comments", comments.readText())
                refuse = false
                val ambiguous = File(directory, ".PRIVATE.md.comments.json")
                if (!ambiguous.exists()) {
                    ambiguous.writeText("other comments")
                    assertFalse(folder.overwrite("private.md", source))
                    assertEquals("local note", note.readText())
                    assertEquals("other comments", ambiguous.readText())
                    check(ambiguous.delete())
                }
                assertTrue(folder.overwrite("private.md", source))
                assertTrue(Vault.isLocked(note.readBytes()))
                assertTrue(Vault.isLocked(comments.readBytes()))
                assertEquals("local comments", vault.unlock(comments.readBytes()).toString(Charsets.UTF_8))
            }
        } finally {
            source.delete()
            directory.deleteRecursively()
        }
    }

    @Test fun syncRenameCarriesCommentsAndRefusesACommentCollision() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val base = AppStorageDocumentsProvider.treeUri(context)
        val directory = File(AppStorageDocumentsProvider.rootDir(context), "sync-move-${java.util.UUID.randomUUID()}")
        check(directory.mkdir())
        val treeId = "${DocumentsContract.getTreeDocumentId(base)}/${directory.name}"
        val tree = DocumentsContract.buildTreeDocumentUri(base.authority, treeId)
        try {
            val note = File(directory, "old.md").apply { writeText("note") }
            val comments = File(directory, ".old.md.comments.json").apply { writeText("comments") }
            val occupied = File(directory, ".new.md.comments.json").apply { writeText("other comments") }
            val folder = SafFolder(LocalTree(context, tree.toString()), { false }) { null }
            assertFalse(folder.move("old.md", "new.md"))
            assertEquals("note", note.readText())
            assertEquals("comments", comments.readText())
            assertEquals("other comments", occupied.readText())
            check(occupied.delete())
            assertTrue(folder.move("old.md", "new.md"))
            assertEquals("note", File(directory, "new.md").readText())
            assertEquals("comments", File(directory, ".new.md.comments.json").readText())
            assertFalse(note.exists())
            assertFalse(comments.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun syncMoveCopiesLinkedPicturesWithoutRemovingTheSharedOriginal() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val base = AppStorageDocumentsProvider.treeUri(context)
        val directory = File(AppStorageDocumentsProvider.rootDir(context), "sync-asset-move-${java.util.UUID.randomUUID()}")
        check(directory.mkdir())
        val treeId = "${DocumentsContract.getTreeDocumentId(base)}/${directory.name}"
        val tree = DocumentsContract.buildTreeDocumentUri(base.authority, treeId)
        try {
            val note = File(directory, "old.md").apply { writeText("![photo](attachments/a.png)") }
            val attachmentDir = File(directory, "attachments").apply { mkdir() }
            val picture = File(attachmentDir, "a.png").apply { writeText("picture") }
            File(directory, "Other").mkdir()
            val folder = SafFolder(LocalTree(context, tree.toString()), { false }) { null }
            assertTrue(folder.move("old.md", "Other/old.md"))
            assertFalse(note.exists())
            assertEquals("![photo](attachments/a.png)", File(directory, "Other/old.md").readText())
            assertEquals("picture", picture.readText())
            assertEquals("picture", File(directory, "Other/attachments/a.png").readText())
            assertFalse(File(directory, "Other/.xnotes-sync-move-pending").exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun syncMoveDoesNotReplaceADifferentDestinationAttachment() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val base = AppStorageDocumentsProvider.treeUri(context)
        val directory = File(AppStorageDocumentsProvider.rootDir(context), "sync-asset-collision-${java.util.UUID.randomUUID()}")
        check(directory.mkdir())
        val treeId = "${DocumentsContract.getTreeDocumentId(base)}/${directory.name}"
        val tree = DocumentsContract.buildTreeDocumentUri(base.authority, treeId)
        try {
            val note = File(directory, "old.md").apply { writeText("![photo](attachments/a.png)") }
            File(directory, "attachments").mkdir()
            File(directory, "attachments/a.png").writeText("source picture")
            File(directory, "Other/attachments").mkdirs()
            val occupied = File(directory, "Other/attachments/a.png").apply { writeText("different picture") }
            val folder = SafFolder(LocalTree(context, tree.toString()), { false }) { null }
            assertFalse(folder.move("old.md", "Other/old.md"))
            assertTrue(note.exists())
            assertEquals("different picture", occupied.readText())
            assertFalse(File(directory, "Other/.xnotes-sync-move-pending").exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun interruptedAttachmentMoveHoldsTheDestinationFromSync() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val base = AppStorageDocumentsProvider.treeUri(context)
        val directory = File(AppStorageDocumentsProvider.rootDir(context), "sync-asset-barrier-${java.util.UUID.randomUUID()}")
        check(directory.mkdir())
        val treeId = "${DocumentsContract.getTreeDocumentId(base)}/${directory.name}"
        val tree = DocumentsContract.buildTreeDocumentUri(base.authority, treeId)
        try {
            File(directory, "Other").mkdir()
            File(directory, "Other/.xnotes-sync-move-pending").writeText("")
            val scan = LocalTree(context, tree.toString()).scan()
            assertTrue("Other" in scan.unread)
            assertTrue("Other" in scan.interruptedMoves)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun commentCollisionRollsBackStagedAttachments() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val base = AppStorageDocumentsProvider.treeUri(context)
        val directory = File(AppStorageDocumentsProvider.rootDir(context), "sync-combined-collision-${java.util.UUID.randomUUID()}")
        check(directory.mkdir())
        val treeId = "${DocumentsContract.getTreeDocumentId(base)}/${directory.name}"
        val tree = DocumentsContract.buildTreeDocumentUri(base.authority, treeId)
        try {
            val note = File(directory, "old.md").apply { writeText("![photo](attachments/a.png)") }
            val comments = File(directory, ".old.md.comments.json").apply { writeText("local comments") }
            File(directory, "attachments").mkdir()
            val picture = File(directory, "attachments/a.png").apply { writeText("picture") }
            File(directory, "Other").mkdir()
            val occupied = File(directory, "Other/.old.md.comments.json").apply { writeText("other comments") }
            val folder = SafFolder(LocalTree(context, tree.toString()), { false }) { null }
            assertFalse(folder.move("old.md", "Other/old.md"))
            assertTrue(note.exists())
            assertEquals("local comments", comments.readText())
            assertEquals("picture", picture.readText())
            assertEquals("other comments", occupied.readText())
            assertFalse(File(directory, "Other/attachments/a.png").exists())
            assertFalse(File(directory, "Other/.xnotes-sync-move-pending").exists())
        } finally {
            directory.deleteRecursively()
        }
    }
}
