package com.xnotes.ui

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfFileStageTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun replacesOnlyAfterTheWriteCompletes() {
        val pdf = folder.newFile("note.pdf").apply { writeText("original") }
        assertTrue(stagePdfFile(pdf) { out ->
            out.write("replacement".toByteArray())
            assertEquals("original", pdf.readText())
        })
        assertEquals("replacement", pdf.readText())
        assertFalse(File(pdf.parentFile, "note.pdf.edit").exists())
    }

    @Test fun writeFailureKeepsTheOriginalAndRemovesTheStage() {
        val pdf = folder.newFile("note.pdf").apply { writeText("original") }
        assertFalse(stagePdfFile(pdf) { out ->
            out.write("partial".toByteArray())
            throw IOException("write failed")
        })
        assertEquals("original", pdf.readText())
        assertFalse(File(pdf.parentFile, "note.pdf.edit").exists())
    }

    @Test fun closedDescriptorFailsTheSyncWithoutPublishing() {
        val pdf = folder.newFile("note.pdf").apply { writeText("original") }
        assertFalse(stagePdfFile(pdf) { out ->
            out.write("replacement".toByteArray())
            out.close()
        })
        assertEquals("original", pdf.readText())
        assertFalse(File(pdf.parentFile, "note.pdf.edit").exists())
    }
}
