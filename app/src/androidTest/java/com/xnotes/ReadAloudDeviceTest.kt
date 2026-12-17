package com.xnotes

import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.core.readaloud.SpeechEngine
import com.xnotes.core.readaloud.SpeechVoice
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.Editor
import com.xnotes.ui.ReadAloud
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T26 on the device: the tool tray's Read aloud cell starts reading a typed note, the mini player
 * shows each sentence in turn, and the sentence being read is lit like a search match. The voice
 * is a fake engine that finishes each sentence a moment after it is given it, so no sound is made.
 */
@RunWith(AndroidJUnit4::class)
class ReadAloudDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()

    private class SilentEngine : SpeechEngine {
        override var listener: SpeechEngine.Listener? = null
        val said = ArrayList<String>()
        private val handler = Handler(Looper.getMainLooper())
        private var ready = false
        override fun speak(id: Int, text: String, rate: Float) {
            said += text
            if (!ready) {
                ready = true
                listener?.onReady(listOf(SpeechVoice("silent", "Silent")))
            }
            handler.postDelayed({ listener?.onDone(id) }, 700)
        }
        override fun stop() = handler.removeCallbacksAndMessages(null)
        override fun setVoice(name: String?) = Unit
        override fun release() = handler.removeCallbacksAndMessages(null)
    }

    @Test fun trayReadAloudStartsReadingAndTheSentenceMovesOn() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val previous = settings.load()
        val appTree = AppStorageDocumentsProvider.treeUri(context)
        val folder = File(AppStorageDocumentsProvider.rootDir(context), "read-${UUID.randomUUID()}").apply { mkdir() }
        TestDocs.fixture("read-aloud.md").copyTo(File(folder, "read-aloud.md"))
        val tree = DocumentsContract.buildTreeDocumentUri(
            requireNotNull(appTree.authority), "${DocumentsContract.getTreeDocumentId(appTree)}/${folder.name}",
        )
        val testSettings = previous.copy(browseRoot = tree.toString(), startOnHome = true)
        settings.save(testSettings)
        LiveSettings.set(testSettings)
        val engine = SilentEngine()
        val oldFactory = ReadAloud.engineFactory
        ReadAloud.engineFactory = { engine }
        try {
            ActivityScenario.launch(EditorActivity::class.java).use { scenario ->
                compose.waitUntil(10_000) { compose.onAllNodesWithText("read-aloud").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("read-aloud").performClick()
                // Timer controls stay available while its top-bar cell is unpinned.
                compose.onNodeWithTag("tray-more").performClick()
                compose.onNodeWithText(context.getString(R.string.tray_timer)).performScrollTo().performClick()
                compose.onNodeWithText(context.getString(R.string.tray_start)).performClick()
                compose.onNodeWithTag("tray-more").performClick()
                compose.onNodeWithText(context.getString(R.string.tray_customize)).performScrollTo().performClick()
                compose.onNodeWithText(context.getString(R.string.tray_timer)).performScrollTo().performClick()
                compose.onNodeWithText(context.getString(R.string.back)).performClick()
                compose.onNodeWithText(context.getString(R.string.tray_customize)).performScrollTo().performClick()
                compose.onNodeWithText(context.getString(R.string.tray_timer)).performScrollTo().performClick()
                compose.onNodeWithText(context.getString(R.string.back)).performClick()
                Espresso.pressBack()
                compose.onNodeWithTag("tray-more").performClick()
                compose.onNodeWithText(context.getString(R.string.tray_timer)).performScrollTo().performClick()
                compose.onNodeWithText(context.getString(R.string.tray_pause)).assertExists()
                compose.onNodeWithContentDescription(context.getString(R.string.reset)).performClick()

                // Settle an unpinned timer without waiting several minutes. More reports that it
                // finished and opens its controls so the user can reset it explicitly.
                scenario.onActivity { activity ->
                    val field = EditorActivity::class.java.getDeclaredField("editor").apply { isAccessible = true }
                    val tray = (field.get(activity) as Editor).tray
                    tray.startTimer()
                    tray.tick(tray.timer.span.endsAt)
                }
                compose.onNodeWithTag("tray-more").performClick()
                val finishedTimer = context.getString(R.string.tray_went_off, context.getString(R.string.tray_timer))
                compose.onNodeWithText(finishedTimer).performScrollTo().performClick()
                compose.onNodeWithContentDescription(context.getString(R.string.reset)).performClick()

                compose.onNodeWithTag("tray-more").performClick()
                compose.onNodeWithText(context.getString(R.string.read_aloud)).performScrollTo().performClick()


                compose.waitUntil(15_000) { compose.onAllNodesWithTag("read-aloud-sentence").fetchSemanticsNodes().isNotEmpty() }
                compose.waitUntil(15_000) { engine.said.size >= 2 }
                compose.waitUntil(15_000) { engine.said.any { it.startsWith("Second") } }
                assertTrue("the first sentence should be read: ${engine.said}", engine.said.any { it.startsWith("First sentence here") })
                assertTrue("the second sentence should follow: ${engine.said}", engine.said.any { it.startsWith("Second") })
                assertNotNull("the sentence being read should be lit", ReadAloud.editor?.searchCurrent)

                compose.onNodeWithTag("read-aloud-toggle").performClick()
                val spoken = engine.said.size
                Thread.sleep(1_500)
                assertEquals("paused reading says nothing more", spoken, engine.said.size)

                compose.onNodeWithTag("read-aloud-close").performClick()
                compose.waitUntil(5_000) { compose.onAllNodesWithTag("read-aloud-pill").fetchSemanticsNodes().isEmpty() }
            }
        } finally {
            ReadAloud.stop()
            ReadAloud.engineFactory = oldFactory
            settings.save(previous)
            LiveSettings.set(previous)
            folder.deleteRecursively()
        }
    }

}
