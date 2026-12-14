package com.xnotes.core.ooxml

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficeDocxTest {
    @Test fun sampleDocxBecomesMarkdownWithHeadingBoldAndTable() {
        val markdown = OfficeDocx.read(ByteArrayInputStream(OfficeFixtures.sampleDocx()))
        assertTrue(markdown, markdown.startsWith("# Engagement letter"))
        assertTrue(markdown, markdown.contains("**Bold** and plain text\\."))
        assertTrue(markdown, markdown.contains("| Item | Fee |"))
        assertTrue(markdown, markdown.contains("| Filing | 500 |"))
    }

    @Test fun picturesComeBackWithLinksIntoAttachments() {
        val content = OfficeDocx.readDocument(ByteArrayInputStream(OfficeFixtures.docxWithImage()))
        assertEquals(1, content.images.size)
        assertEquals("image-1.png", content.images[0].name)
        assertTrue(content.images[0].bytes.contentEquals(OfficeFixtures.png))
        assertTrue(content.markdown, content.markdown.contains("![](attachments/image-1.png)"))
        assertTrue(content.markdown, content.markdown.contains("# Exhibit"))
        assertTrue(content.markdown, content.markdown.contains("| Item | Fee |"))
    }

    @Test fun plainReadLeavesPicturesOut() {
        val markdown = OfficeDocx.read(ByteArrayInputStream(OfficeFixtures.docxWithImage()))
        assertTrue(markdown, !markdown.contains("attachments/"))
    }

    @Test fun writtenWordFileReadsBackAsTheSameText() {
        val source = "# Terms\n\nPay **now** or *later*.\n\n- one\n- two\n\n| A | B |\n| --- | --- |\n| 1 | 2 |\n"
        val out = ByteArrayOutputStream()
        OfficeDocx.write(source, out)
        val back = OfficeDocx.read(ByteArrayInputStream(out.toByteArray()))
        assertTrue(back, back.startsWith("# Terms"))
        assertTrue(back, back.contains("Pay **now** or *later*"))
        assertTrue(back, back.contains("- one"))
        assertTrue(back, back.contains("| A | B |"))
        assertTrue(back, back.contains("| 1 | 2 |"))
    }

    @Test fun exportEmbedsLinkedPicturesAndImportFindsThemAgain() {
        val source = "Before\n\n![logo](attachments/logo-1.png)\n\nAfter\n"
        val asked = mutableListOf<String>()
        val out = ByteArrayOutputStream()
        OfficeDocx.write(source, out, DocxImageSource { destination ->
            asked += destination
            DocxPicture(OfficeFixtures.png, "png", 1, 1)
        })
        assertEquals(listOf("attachments/logo-1.png"), asked)
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) names += (zip.nextEntry ?: break).name
        }
        assertTrue(names.toString(), "word/media/image1.png" in names)

        val back = OfficeDocx.readDocument(ByteArrayInputStream(out.toByteArray()))
        assertEquals(1, back.images.size)
        assertTrue(back.markdown, back.markdown.contains("![](attachments/image-1.png)"))
        assertTrue(back.markdown, back.markdown.contains("Before") && back.markdown.contains("After"))
    }

    @Test fun anUnreadablePictureLeavesItsAltTextInstead() {
        val out = ByteArrayOutputStream()
        OfficeDocx.write("![missing](attachments/gone.png)\n", out)
        val back = OfficeDocx.read(ByteArrayInputStream(out.toByteArray()))
        assertTrue(back, back.contains("missing"))
    }
}
