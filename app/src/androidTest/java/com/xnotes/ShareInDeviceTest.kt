package com.xnotes

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T18: a text share (what `adb-guard.sh share-text` sends, and what any app's Share sheet sends)
 * opens the small sheet, and Save puts a timestamped entry in `Inbox.md`; a second share appends
 * without repeating the header.
 */
@RunWith(AndroidJUnit4::class)
class ShareInDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun label(resource: Int) = context.getString(resource)

    private fun inFolder(body: (File) -> Unit) {
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "share-${UUID.randomUUID()}").apply { mkdir() }
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        try {
            body(folder)
        } finally {
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

    private fun shareText(text: String): Intent = Intent(context, ShareReceiverActivity::class.java)
        .setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun saveShare(intent: Intent) {
        ActivityScenario.launch<ShareReceiverActivity>(intent).use { activity ->
            compose.waitUntil(15_000) { compose.onAllNodesWithText(label(R.string.share_in_title)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(label(R.string.share_in_inbox)).assertExists()
            compose.onNodeWithText(label(R.string.save)).performClick()
            compose.waitUntil(15_000) { activity.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        }
    }

    @Test fun sharedTextIsAppendedToTheInboxWithOneHeader() {
        inFolder { folder ->
            val inbox = File(folder, "Inbox.md")
            saveShare(shareText("https://example.com/read-me"))
            compose.waitUntil(15_000) { inbox.exists() && inbox.readText().contains("https://example.com/read-me") }
            saveShare(shareText("A second thought"))
            compose.waitUntil(15_000) { inbox.readText().contains("A second thought") }
            val text = inbox.readText()
            assertTrue(text, text.startsWith("# Inbox\n"))
            assertEquals(text, 1, Regex("(?m)^# Inbox$").findAll(text).count())
            assertEquals(text, 2, Regex("(?m)^### \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}$").findAll(text).count())
        }
    }

    @Test fun justSaveCopiesOnlyThePdfToTheNotesFolder() {
        inFolder { folder ->
            val source = File(context.cacheDir, "share/incoming.pdf").also { it.parentFile?.mkdirs() }
            TestDocs.fixture("text3.pdf").copyTo(source, overwrite = true)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", source)
            val intent = Intent(context, ShareReceiverActivity::class.java)
                .setAction(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ActivityScenario.launch<ShareReceiverActivity>(intent).use { activity ->
                compose.waitUntil(15_000) {
                    compose.onAllNodesWithText(label(R.string.share_in_notes_folder)).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText(label(R.string.share_in_just_save)).performClick()
                compose.waitUntil(15_000) { activity.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
                assertTrue(File(folder, "incoming.pdf").readBytes().contentEquals(source.readBytes()))
                assertTrue(!File(folder, "Inbox.md").exists())
            }
        }
    }

    @Test fun sharedPictureIsSavedToAttachmentsAndEmbedded() {
        inFolder { folder ->
            // The app's file provider only serves its cache `share/` folder, so stage the fixture there.
            val picture = File(context.cacheDir, "share/shared.png").also { it.parentFile?.mkdirs() }
            TestDocs.fixture("shared.png").copyTo(picture, overwrite = true)
            val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", picture)
            val intent = Intent(context, ShareReceiverActivity::class.java)
                .setAction(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            saveShare(intent)
            val inbox = File(folder, "Inbox.md")
            compose.waitUntil(15_000) { inbox.exists() && inbox.readText().contains("![](attachments/") }
            assertTrue(File(folder, "attachments").listFiles().orEmpty().any { it.extension == "png" })
        }
    }
}
