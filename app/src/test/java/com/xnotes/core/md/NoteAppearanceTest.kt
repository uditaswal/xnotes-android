package com.xnotes.core.md

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteAppearanceTest {
    private fun note(vararg lines: String) = MarkdownSource("---\nxnotes:\n" + lines.joinToString("") { "  $it\n" } + "---\nBody\n")

    @Test fun readsIconAndCoverFromTheXnotesSection() {
        val a = NoteAppearance.of(note("icon: \"📚\"", "cover: \"attachments/sea.jpg\""))
        assertEquals("📚", a.icon)
        assertEquals("attachments/sea.jpg", a.coverImage)
        assertNull(a.coverColour)
    }

    @Test fun aNoteWithoutFrontmatterIsPlain() {
        assertEquals(NoteAppearance(), NoteAppearance.of(MarkdownSource("Just text")))
        assertEquals(NoteAppearance(), NoteAppearance.of(null))
    }

    @Test fun aColourCoverIsParsed() {
        val a = NoteAppearance.of(note("cover: \"#336699\""))
        assertEquals(0x33, a.coverColour?.r)
        assertNull(a.coverImage)
    }

    @Test fun unsafeCoversAreRefused() {
        assertNull(NoteAppearance.cleanCover("/sdcard/a.png"))
        assertNull(NoteAppearance.cleanCover("../a.png"))
        assertNull(NoteAppearance.cleanCover("attachments/../../a.png"))
        assertNull(NoteAppearance.cleanCover("attachments\\a.png"))
        assertNull(NoteAppearance.cleanCover("attachments/a.txt"))
        assertNull(NoteAppearance.cleanCover("null"))
    }

    @Test fun iconsMustBeShortAndOnOneLine() {
        assertEquals("🙂", NoteAppearance.cleanIcon(" 🙂 "))
        assertNull(NoteAppearance.cleanIcon(""))
        assertNull(NoteAppearance.cleanIcon("null"))
        assertNull(NoteAppearance.cleanIcon("a\nb"))
        assertNull(NoteAppearance.cleanIcon("x".repeat(40)))
    }

    @Test fun valuesRoundTripThroughTheFrontmatterWriter() {
        val source = MarkdownSource("# Title\n\nBody\n")
        val changed = MarkdownSource(
            source.update(mapOf("icon" to NoteAppearance.iconValue("🌿"), "cover" to NoteAppearance.coverValue("#aabbcc")))!!,
        )
        assertEquals(NoteAppearance("🌿", "#aabbcc"), NoteAppearance.of(changed))
        assertEquals("# Title\n\nBody\n", changed.body)
    }

    @Test fun clearingWritesNull() {
        assertEquals("null", NoteAppearance.iconValue(null))
        assertEquals("null", NoteAppearance.coverValue("../x.png"))
    }
}
