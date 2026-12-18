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
import com.xnotes.core.crypt.VaultPdfDraft
import com.xnotes.core.crypt.VaultPdfDraftSource
import com.xnotes.core.crypt.VaultPdfDraftStore
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.VaultPdfDrafts
import com.xnotes.platform.VaultPdfTransactions
import com.xnotes.platform.VaultSession
import com.xnotes.settings.ExplorerView
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import java.io.File
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultPdfRecoveryDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun recoverDraftFromExplorerAndRejectAnExternalChange() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val old = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "pdf-recovery-${UUID.randomUUID()}").apply { mkdir() }
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val root = tree.toString()
        val key = ByteArray(32) { it.toByte() }
        val original = TestDocs.fixture("text3.pdf").readBytes()
        val updated = original + "\n% recovered\n".toByteArray()
        val originalSealed = Vault.fromKey(key).use { it.lock(original) }
        val target = File(folder, "Recovery.pdf").apply { writeBytes(originalSealed) }
        val uri = DocumentsContract.buildDocumentUriUsingTree(
            tree, "${DocumentsContract.getTreeDocumentId(tree)}/${target.name}",
        ).toString()
        val prepared = old.copy(
            browseRoot = root, startOnHome = true, lastFolder = null, explorerView = ExplorerView(),
            recentDocs = emptyList(), folderViews = emptyMap(),
            prefs = old.prefs.copy(homeOpensTo = "top", tapPreviews = false),
        )
        fun label(id: Int) = context.getString(id)
        fun await(id: Int) = compose.waitUntil(15_000) {
            compose.onAllNodesWithText(label(id)).fetchSemanticsNodes().isNotEmpty()
        }
        fun click(id: Int) {
            await(id)
            compose.onNodeWithText(label(id)).performClick()
        }
        var savedDraft: VaultPdfDraft? = null
        VaultSession.lock()
        settings.save(prepared)
        LiveSettings.set(prepared)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use {
                fun shownName(): String? = listOf(target.name, target.nameWithoutExtension).firstOrNull {
                    compose.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty()
                }
                compose.waitUntil(15_000) { shownName() != null }
                assertTrue(VaultSession.unlocked(root, Vault.fromKey(key), VaultSession.ticket()))
                val base = Vault.fromKey(key).use { vault ->
                    VaultPdfTransactions.fingerprint(context, uri, vault, com.xnotes.core.crypt.VaultDocumentFormat.SEALED)
                }
                val draft = VaultPdfDrafts.save(
                    context, VaultPdfDraftSource(root, uri, com.xnotes.platform.PdfExports.keyOf(uri), base), null,
                    input = { updated.inputStream() },
                )
                savedDraft = draft
                val external = Vault.fromKey(key).use { it.lock(original + "\n% external\n".toByteArray()) }
                target.writeBytes(external)
                compose.onNodeWithText(requireNotNull(shownName())).performTouchInput { longClick(durationMillis = 800) }
                click(R.string.vault_pdf_recover)
                await(R.string.vault_pdf_recover_conflict)
                compose.onNodeWithText(label(R.string.vault_pdf_recover_apply)).assertIsNotEnabled()
                target.writeBytes(originalSealed)
                click(R.string.vault_pdf_recover_refresh)
                click(R.string.vault_pdf_recover_apply)
                click(R.string.vault_pdf_recover_confirm)
                await(R.string.vault_pdf_recover_done)
                assertArrayEquals(updated, Vault.fromKey(key).use { vault -> vault.unlock(target.readBytes()) })
                assertTrue(VaultPdfDrafts.list(context, root).drafts.none { it.id == draft.id })
                click(R.string.cancel)
            }
        } finally {
            savedDraft?.let { draft ->
                Vault.fromKey(key).use { vault ->
                    runCatching {
                        VaultPdfDraftStore(File(context.noBackupFilesDir, "vault-pdf-drafts")).discard(draft, vault) { true }
                    }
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
