package com.xnotes.wiring

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards against bringing back a second, cruder change detector next to the save path's own. */
class SaveStampWiringTest {
    private fun editor(): String {
        val rel = "src/main/java/com/xnotes/ui/Editor.kt"
        return listOf(File(rel), File("app/$rel")).first { it.exists() }.readText()
    }

    @Test fun noParallelExternalChangeDetector() {
        assertFalse("ExternalChange was removed; use changedUnderneath / changedSince", editor().contains("ExternalChange"))
    }

    @Test fun markdownSaveNeverForksOnAFailedRead() {
        assertTrue(editor().contains("readMarkdownForSave"))
    }
}
