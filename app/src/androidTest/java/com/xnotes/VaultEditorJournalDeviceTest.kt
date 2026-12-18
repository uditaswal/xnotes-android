package com.xnotes

import android.provider.DocumentsContract
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.crypt.Vault
import com.xnotes.format.DocumentCodec
import com.xnotes.platform.AndroidImageCodec
import com.xnotes.platform.AndroidTextMeasurer
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.VaultPdfDocument
import com.xnotes.platform.VaultPdfEditorJournal
import com.xnotes.platform.VaultSession
import com.xnotes.settings.ExplorerView
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.VaultPdfOwners
import com.xnotes.ui.VaultPdfReader
import java.io.File
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultEditorJournalDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun restoreFromExplorerRejectsChangedBase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val old = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "editor-journal-${UUID.randomUUID()}").apply { mkdir() }
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val root = tree.toString()
        val key = ByteArray(32) { it.toByte() }
        val original = TestDocs.fixture("text3.pdf").readBytes()
        val sealed = Vault.fromKey(key).use { it.lock(original) }
        val target = File(folder, "Private.pdf").apply { writeBytes(sealed) }
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${target.name}",
        ).toString()
        val prepared = old.copy(
            browseRoot = root, startOnHome = true, lastFolder = null, explorerView = ExplorerView(),
            recentDocs = emptyList(), folderViews = emptyMap(),
            prefs = old.prefs.copy(homeOpensTo = "top", tapPreviews = false),
        )
        val codec = DocumentCodec(AndroidImageCodec(), AndroidTextMeasurer())
        var snapshot: com.xnotes.platform.VaultPdfEditorSnapshot? = null
        fun label(id: Int) = context.getString(id)
        fun click(id: Int) {
            compose.waitUntil(15_000) { compose.onAllNodesWithText(label(id)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(label(id)).performClick()
        }
        VaultSession.lock()
        try {
            assertTrue(VaultSession.unlocked(root, Vault.fromKey(key), VaultSession.ticket()))
            val doc = VaultPdfReader.read(context, uri, decode = { _, _, _ -> error("Unexpected embedded note") })
            try {
                VaultPdfDocument.open(context, uri).use { vault ->
                    snapshot = vault.journal(null, false) { codec.write(doc, it) }
                }
            } finally {
                VaultPdfOwners.release(doc)
            }
            val selected = requireNotNull(snapshot)
            target.writeBytes(Vault.fromKey(key).use { it.lock(original + "\n% external\n".toByteArray()) })
            try {
                VaultPdfReader.restore(context, selected, VaultSession.ticket()) { input, pdf, images ->
                    codec.read(input, pdf, images)
                }.also(VaultPdfOwners::release)
                fail("A changed provider must reject the snapshot")
            } catch (_: IllegalStateException) {
            }
            target.writeBytes(sealed)
            settings.save(prepared)
            LiveSettings.set(prepared)
            ActivityScenario.launch(EditorActivity::class.java).use {
                val names = listOf(target.name, target.nameWithoutExtension)
                compose.waitUntil(15_000) { names.any { compose.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() } }
                val name = names.first { compose.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }
                target.writeBytes(Vault.fromKey(key).use { it.lock(original + "\n% external\n".toByteArray()) })
                compose.onNodeWithText(name).performTouchInput { longClick(durationMillis = 800) }
                click(R.string.vault_pdf_recover)
                compose.waitUntil(15_000) {
                    compose.onAllNodesWithText(label(R.string.vault_pdf_editor_restore)).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText(label(R.string.vault_pdf_editor_restore)).assertIsNotEnabled()
                target.writeBytes(sealed)
                click(R.string.vault_pdf_recover_refresh)
                click(R.string.vault_pdf_editor_restore)
                click(R.string.vault_pdf_recover_confirm)
                compose.waitUntil(30_000) {
                    VaultPdfEditorJournal.list(context, root).snapshots.none { it.id == selected.id }
                }
                val result = Vault.fromKey(key).use { it.unlock(target.readBytes()) }
                assertFalse(original.contentEquals(result))
                val file = File.createTempFile("journal-result", ".pdf", context.cacheDir)
                try {
                    file.writeBytes(result)
                    file.inputStream().use { input ->
                        assertTrue(com.xnotes.format.XnotesPdf.inspect(input.channel) is com.xnotes.format.XnotesPdf.Inspection.Ours)
                    }
                } finally {
                    result.fill(0)
                    file.delete()
                }
            }
        } finally {
            runCatching {
                VaultPdfEditorJournal.list(context, root).snapshots.filter { it.source.uri == uri }.forEach {
                    VaultPdfEditorJournal.discard(context, it, VaultSession.ticket())
                }
            }
            VaultSession.lock()
            settings.save(old)
            LiveSettings.set(old)
            folder.deleteRecursively()
            key.fill(0)
        }
    }
}
