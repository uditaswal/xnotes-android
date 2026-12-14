package com.xnotes.core.ooxml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficeKindsTest {
    @Test fun theNameDecidesBeforeTheMediaType() {
        assertEquals(ImportKind.WORD, ImportKind.of("Contract.DOCX", "application/octet-stream"))
        assertEquals(ImportKind.SHEET, ImportKind.of("fees.xlsx", null))
        assertEquals(ImportKind.SHEET, ImportKind.of("rows.csv", "text/plain"))
        assertEquals(ImportKind.PDF, ImportKind.of("a.pdf", null))
        assertEquals(ImportKind.MARKDOWN, ImportKind.of("notes.md", "text/plain"))
        assertEquals(ImportKind.IMAGE, ImportKind.of("scan.jpeg", null))
    }

    @Test fun theMediaTypeAnswersWhenTheNameHasNoExtension() {
        assertEquals(ImportKind.WORD, ImportKind.of("download", ImportKind.WORD_MIME))
        assertEquals(ImportKind.SHEET, ImportKind.of(null, "text/csv; charset=utf-8"))
        assertEquals(ImportKind.IMAGE, ImportKind.of(null, "image/webp"))
        assertEquals(ImportKind.UNSUPPORTED, ImportKind.of("archive.zip", "application/zip"))
    }

    @Test fun onlyWordAndSheetsCountAsOfficeFilesForOpenWith() {
        assertTrue(ImportKind.isOffice("a.docx", null))
        assertTrue(ImportKind.isOffice("a.csv", null))
        assertFalse(ImportKind.isOffice("a.pdf", "application/pdf"))
        assertFalse(ImportKind.isOffice("a.md", "text/markdown"))
    }

    @Test fun anImportedNoteRemembersWhereItCameFrom() {
        val text = ImportedNote.markdown(ImportedNote.WORD, "Engagement \"final\".docx", "# Title\n\nBody\n\n")
        assertEquals("word", ImportedNote.originOf(text))
        assertTrue(ImportedNote.sourceNameOf(text)!!.startsWith("Engagement"))
        assertTrue(text, text.endsWith("# Title\n\nBody\n"))
        assertNull(ImportedNote.originOf("# Just a note\n"))
    }
}
