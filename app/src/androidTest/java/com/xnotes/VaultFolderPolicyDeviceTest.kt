package com.xnotes

import android.provider.DocumentsContract
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.crypt.Vault
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultSession
import com.xnotes.settings.ExplorerView
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import java.io.File
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultFolderPolicyDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun externalPdfAddressesStillRespectResolvableFolderLocks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "external-policy-${UUID.randomUUID()}").apply { mkdir() }
        val pdf = TestDocs.fixture("text3.pdf").copyTo(File(folder, "Report.pdf"))
        val id = "${DocumentsContract.getTreeDocumentId(root)}/${folder.name}/${pdf.name}"
        val treeDocument = DocumentsContract.buildDocumentUriUsingTree(root, id)
        val externalDocument = DocumentsContract.buildDocumentUri(requireNotNull(root.authority), id)
        val fileDocument = android.net.Uri.fromFile(pdf)
        val marker = File(folder, VaultFiles.FOLDER_MARKER)
        try {
            for (uri in listOf(treeDocument, externalDocument, fileDocument)) {
                assertTrue("unlocked $uri", VaultFiles.plainPdfAllowed(context, uri.toString()))
            }
            marker.writeText("locked")
            for (uri in listOf(treeDocument, externalDocument, fileDocument)) {
                assertFalse("locked $uri", VaultFiles.plainPdfAllowed(context, uri.toString()))
            }
            assertTrue(marker.delete())
            val shared = File(context.cacheDir, "share/external-${UUID.randomUUID()}.pdf").also { it.parentFile?.mkdirs() }
            try {
                pdf.copyTo(shared)
                val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shared)
                assertTrue(VaultFiles.plainPdfAllowed(context, uri.toString()))
            } finally {
                shared.delete()
            }
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun lockingFolderWithNestedPdfKeepsItUnmarked() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val library = File(AppStorageDocumentsProvider.rootDir(context), "folder-policy-${UUID.randomUUID()}").apply { mkdir() }
        val folder = File(library, "Private").apply { mkdir() }
        val nested = File(folder, "Nested").apply { mkdir() }
        val pdf = TestDocs.fixture("text3.pdf").copyTo(File(nested, "Report.pdf"))
        val original = pdf.readBytes()
        val rootId = "${DocumentsContract.getTreeDocumentId(appTree)}/${library.name}"
        val tree = DocumentsContract.buildTreeDocumentUri(requireNotNull(appTree.authority), rootId).toString()
        val folderId = "$rootId/${folder.name}"
        val prepared = previous.copy(
            browseRoot = tree, startOnHome = true, lastFolder = null,
            explorerView = ExplorerView(), recentDocs = emptyList(), folderViews = emptyMap(),
            prefs = previous.prefs.copy(homeOpensTo = "top", tapPreviews = false),
        )
        fun awaitLabel(id: Int) {
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText(context.getString(id)).fetchSemanticsNodes().isNotEmpty()
            }
        }
        try {
            VaultSession.lock()
            assertTrue(VaultSession.unlocked(tree, Vault.fromKey(ByteArray(32)), VaultSession.ticket()))
            settings.save(prepared)
            LiveSettings.set(prepared)
            androidx.test.core.app.ActivityScenario.launch(EditorActivity::class.java).use {
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText(folder.name).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText(folder.name).performTouchInput { longClick(durationMillis = 800) }
                awaitLabel(R.string.vault_lock_entry)
                compose.onNodeWithText(context.getString(R.string.vault_lock_entry)).performClick()
                awaitLabel(R.string.vault_folder_plain_pdf)
                assertFalse(VaultFiles.folderIsLocked(context, tree, folderId))
                assertTrue(original.contentEquals(pdf.readBytes()))
            }
        } finally {
            VaultSession.lock()
            settings.save(previous)
            LiveSettings.set(previous)
            library.deleteRecursively()
        }
    }
}
