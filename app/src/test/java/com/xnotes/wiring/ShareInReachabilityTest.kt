package com.xnotes.wiring

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T18: sharing from another app reaches the sheet, and the sheet reaches the store. */
class ShareInReachabilityTest {
    private fun manifest(): String {
        val rel = "src/main/AndroidManifest.xml"
        return listOf(File(rel), File("app/$rel")).first { it.exists() }.readText()
    }

    private fun receiver(): String {
        val text = manifest()
        val start = text.indexOf("android:name=\".ShareReceiverActivity\"")
        assertTrue("ShareReceiverActivity is not declared", start >= 0)
        return text.substring(start, text.indexOf("</activity>", start))
    }

    @Test fun manifestOffersTheSheetForTextPicturesAndPdfs() {
        val block = receiver()
        assertTrue(block.contains("android:exported=\"true\""))
        assertTrue(block.contains("android.intent.action.SEND\""))
        assertTrue(block.contains("android.intent.action.SEND_MULTIPLE"))
        for (type in listOf("text/plain", "image/*", "application/pdf")) assertTrue(type, block.contains("android:mimeType=\"$type\""))
        assertTrue(block.contains("android.intent.category.DEFAULT"))
    }

    @Test fun editorNoLongerTakesSharedPdfsSoTheChooserHasOneEntry() {
        val text = manifest()
        val editor = text.substring(text.indexOf("android:name=\".EditorActivity\""), text.indexOf("</activity>", text.indexOf("android:name=\".EditorActivity\"")))
        val pdfSend = Regex("SEND\"[^>]*/>\\s*<category[^>]*/>\\s*<data android:mimeType=\"application/pdf\"")
        assertFalse(pdfSend.containsMatchIn(editor))
    }

    @Test fun theActivityShowsTheSheetAndSavesThroughTheStore() {
        assertTrue(Reachability.mentions("ShareReceiverActivity.kt", "ShareTargetSheet("))
        assertTrue(Reachability.mentions("ShareReceiverActivity.kt", "store.save("))
        assertTrue(Reachability.mentions("ShareReceiverActivity.kt", "SharedPayload.from("))
        Reachability.assertAllUsed("ShareTarget.kt", "ShareTargetSheet")
        Reachability.assertAllUsed("InboxStore.kt", "InboxStore", "SharedPayload", "InboxLocked")
        Reachability.assertAllUsed("InboxImagePdf.kt", "InboxImagePdf")
        Reachability.assertAllUsed("InboxEntry.kt", "InboxEntry")
    }

    @Test fun theSheetOffersEveryDestinationTheBriefNames() {
        assertTrue(Reachability.mentions("ShareTarget.kt", "InboxTarget.Inbox"))
        assertTrue(Reachability.mentions("ShareTarget.kt", "choices?.folders"))
        assertTrue(Reachability.mentions("ShareTarget.kt", "choices?.notes"))
        assertTrue(Reachability.mentions("ShareTarget.kt", "R.string.share_in_open_now"))
        assertTrue(Reachability.mentions("ShareTarget.kt", "R.string.share_in_just_save"))
    }

    @Test fun phoneSmokeScriptCanSendAShare() {
        val rel = "tools/adb-guard.sh"
        val script = listOf(File(rel), File("../$rel")).first { it.exists() }.readText()
        assertTrue(script.contains("share-text)"))
    }
}
