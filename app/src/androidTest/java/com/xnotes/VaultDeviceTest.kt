package com.xnotes

import android.provider.DocumentsContract
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.canvas.CanvasView
import com.xnotes.core.crypt.Vault
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.platform.NoteSearchIndex
import com.xnotes.platform.NoteSearchIndexer
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultSession
import com.xnotes.platform.VaultSettings
import com.xnotes.settings.ExplorerView
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import java.io.File
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun lockedNoteSurvivesRelaunchAndRequiresItsPassword() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val priorAutoLock = VaultSettings.autoLock(context)
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "vault-${UUID.randomUUID()}").apply { mkdir() }
        val name = "Vault fixture"
        val note = TestDocs.fixture("note.md").copyTo(File(folder, "$name.md"))
        val noteUri = DocumentsContract.buildDocumentUriUsingTree(
            appTree, "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}/${note.name}",
        ).toString()
        val widget = context.getSharedPreferences("sticky_widget", android.content.Context.MODE_PRIVATE)
        val pinKeys = setOf("pin_uri", "pin_id", "pin_page", "pin_text", "pin_color", "token")
        val previousPin = widget.all.filterKeys { it in pinKeys }
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        ).toString()
        val prepared = previous.copy(
            browseRoot = tree, startOnHome = true, lastFolder = null,
            explorerView = ExplorerView(), recentDocs = emptyList(), folderViews = emptyMap(),
            prefs = previous.prefs.copy(homeOpensTo = "top", tapPreviews = false),
        )
        val indexer = NoteSearchIndexer.get(context)
        val password = "tablet vault password"
        fun label(id: Int) = context.getString(id)
        fun awaitText(id: Int) = compose.waitUntil(10_000) {
            compose.onAllNodesWithText(label(id)).fetchSemanticsNodes().isNotEmpty()
        }
        fun click(id: Int) {
            awaitText(id)
            compose.onNodeWithText(label(id)).performClick()
        }
        fun listedNote() = compose.onNodeWithText(name)
        fun awaitNote() = compose.waitUntil(10_000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        val phraseLine = Regex("^(\\d+)\\. ([a-z]+)$")
        fun labelsLike(pattern: Regex) = compose.onAllNodes(SemanticsMatcher("text matches ${pattern.pattern}") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { pattern.matches(it.text) }
        }, useUnmergedTree = true).fetchSemanticsNodes().flatMap {
            it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text }
        }

        VaultSession.lock()
        VaultSettings.setAutoLock(context, VaultSession.AutoLock.LEAVING_APP)
        settings.save(prepared)
        LiveSettings.set(prepared)
        try {
            ActivityScenario.launch(EditorActivity::class.java).use {
                awaitNote()
                compose.waitUntil(15_000) { indexer.search(tree, "Review draft").any { hit -> hit.name == note.name } }
                compose.waitUntil(10_000) {
                    compose.onAllNodes(hasTestTag("explorer-thumbnail"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                }
                // Seed a launcher snapshot using the same document through its wider tree grant.
                widget.edit().putString("pin_uri", noteUri).putString("pin_id", "fixture")
                    .putString("pin_text", "Private widget text").putString("token", "fixture").apply()
                listedNote().performTouchInput { longClick(durationMillis = 800) }
                click(R.string.vault_lock_entry)
                awaitText(R.string.vault_password_again)
                // These fields follow the setup labels within their dialog.
                val dialogFields = { compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(androidx.compose.ui.test.isDialog()), useUnmergedTree = true) }
                dialogFields()[0].performTextInput(password)
                dialogFields()[1].performTextInput(password)
                click(R.string.vault_continue)
                compose.waitUntil(10_000) {
                    listOf(R.string.vault_skip, R.string.vault_verify).any { id ->
                        compose.onAllNodesWithText(label(id)).fetchSemanticsNodes().isNotEmpty()
                    }
                }
                if (compose.onAllNodesWithText(label(R.string.vault_skip)).fetchSemanticsNodes().isNotEmpty()) click(R.string.vault_skip)
                awaitText(R.string.vault_verify)
                val words = labelsLike(phraseLine).mapNotNull { phraseLine.matchEntire(it) }.associate {
                    it.groupValues[1].toInt() to it.groupValues[2]
                }
                assertTrue(words.size == 24)
                click(R.string.vault_verify)
                awaitText(R.string.vault_verify_title)
                val wordLabel = Regex(Regex.escape(label(R.string.vault_word_number).substringBefore("%")) + "\\d+")
                val indices = labelsLike(wordLabel).map { it.substringAfterLast(' ').toInt() }.sorted()
                assertTrue(indices.size == 3)
                indices.forEachIndexed { field, number -> dialogFields()[field].performTextInput(words.getValue(number)) }
                click(R.string.vault_done)
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithContentDescription(label(R.string.vault_badge_open)).fetchSemanticsNodes().isNotEmpty()
                }
                assertTrue(note.inputStream().use { Vault.isLocked(ByteArray(7).also { header -> it.read(header) }) })
                assertTrue(indexer.search(tree, "Review draft").none { hit -> hit.name == note.name })
                NoteSearchIndex(context).use { database ->
                    assertTrue(database.search(tree, "Review draft").none { hit -> hit.name == note.name })
                }
                assertNull(widget.getString("pin_text", null))
                assertNull(widget.getString("token", null))
                compose.onNodeWithTag("explorer-thumbnail", useUnmergedTree = true).assertDoesNotExist()
                if (compose.onAllNodesWithContentDescription(label(R.string.preferences)).fetchSemanticsNodes().isEmpty()) {
                    compose.onNodeWithContentDescription(label(R.string.show_sidebar)).performClick()
                }
                compose.onNodeWithContentDescription(label(R.string.preferences)).performClick()
                compose.onNodeWithTag("pref-category-notes").performScrollTo().performClick()
                awaitText(R.string.vault_security)
                awaitText(R.string.vault_lock_now)
            }

            // The instrumentation shares the target process. Closing the activity and clearing the
            // volatile key reproduces the state a fresh launch gets after the process is killed.
            VaultSession.lock()
            ActivityScenario.launch(EditorActivity::class.java).use { scenario ->
                awaitNote()
                compose.onNodeWithContentDescription(label(R.string.vault_badge)).assertIsDisplayed()
                listedNote().performClick()
                compose.onNodeWithTag("vault-lock-screen").assertIsDisplayed()
                awaitText(R.string.vault_password)
                fun toggleSecret(id: Int) {
                    compose.onNodeWithContentDescription(label(id)).performClick()
                }
                toggleSecret(R.string.vault_show_secret)
                compose.onNodeWithContentDescription(label(R.string.vault_hide_secret)).assertIsDisplayed()
                toggleSecret(R.string.vault_hide_secret)
                click(R.string.vault_forgot)
                awaitText(R.string.vault_phrase_label)
                toggleSecret(R.string.vault_show_secret)
                compose.onNodeWithContentDescription(label(R.string.vault_hide_secret)).assertIsDisplayed()
                toggleSecret(R.string.vault_hide_secret)
                click(R.string.vault_use_password)
                awaitText(R.string.vault_password)
                val lockField = compose.onNode(
                    hasSetTextAction() and hasAnyAncestor(hasTestTag("vault-lock-screen")), useUnmergedTree = true,
                )
                lockField.performTextInput("wrong password")
                click(R.string.vault_unlock)
                awaitText(R.string.vault_wrong_password)
                lockField.performTextInput(password)
                click(R.string.vault_unlock)
                compose.waitUntil(10_000) {
                    var opened = false
                    scenario.onActivity {
                        val doc = findCanvas(it.window.decorView)?.state?.document
                        opened = doc != null && doc.displayName == note.name && doc.flow.plainText().contains("Review draft")
                    }
                    opened
                }
                compose.onNodeWithTag("vault-lock-screen").assertDoesNotExist()
            }
        } finally {
            widget.edit().apply {
                for (key in pinKeys) remove(key)
                for ((key, value) in previousPin) when (value) {
                    is String -> putString(key, value)
                    is Int -> putInt(key, value)
                }
            }.apply()
            VaultSession.lock()
            VaultSettings.setAutoLock(context, priorAutoLock)
            settings.save(previous)
            LiveSettings.set(previous)
            indexer.selectRoot(previous.browseRoot)
            folder.deleteRecursively()
        }
    }

    @Test fun nativeTransfersRequireCiphertextInMarkedFolders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tree = AppStorageDocumentsProvider.treeUri(context)
        val root = DocumentsContract.getTreeDocumentId(tree)
        val dir = File(AppStorageDocumentsProvider.rootDir(context), "vault-transfer-${UUID.randomUUID()}").apply { mkdir() }
        val lockedDir = File(dir, "Private").apply { mkdir() }
        val destination = "$root/${dir.name}/${lockedDir.name}"
        val note = TestDocs.fixture("note.md").copyTo(File(dir, "Move.md"))
        val noteUri = DocumentsContract.buildDocumentUriUsingTree(tree, "$root/${dir.name}/${note.name}").toString()
        try {
            assertTrue(VaultFiles.setFolderLocked(context, tree.toString(), destination, true))
            assertFalse(VaultFiles.allowsRawTransfer(context, tree.toString(), destination, noteUri, note.name, false))
            Vault.fromKey(ByteArray(32)).use { note.writeBytes(it.lock(note.readBytes())) }
            assertTrue(VaultFiles.allowsRawTransfer(context, tree.toString(), destination, noteUri, note.name, false))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun findCanvas(view: View): CanvasView? {
        if (!view.isShown) return null
        if (view is CanvasView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findCanvas(view.getChildAt(i))?.let { return it }
        }
        return null
    }
}
