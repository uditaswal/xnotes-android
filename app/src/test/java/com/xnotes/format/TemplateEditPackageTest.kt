package com.xnotes.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TemplateEditPackageTest {
    @Test fun editingKeepsPicturesAndLeavesTheOriginalAlone() {
        val dir = createTempDir(prefix = "template-edit")
        try {
            val picture = File(dir, "picture").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val original = File(dir, "original")
            val copy = File(dir, "copy")
            val json = """{ "xtemplate": 1, "name": "Original", "items": [] }"""
            val edited = json.replace("Original", "Edited")
            TemplatePackage.write(original, json, listOf("images/a.png" to picture))
            TemplatePackage.replaceJson(original, copy, edited)
            assertEquals(json, TemplatePackage.readJson(original))
            assertEquals(edited, TemplatePackage.readJson(copy))
            val extracted = File(dir, "extracted")
            assertTrue(TemplatePackage.extract(copy, "images/a.png", extracted))
            assertTrue(picture.readBytes().contentEquals(extracted.readBytes()))
            assertThrows(TemplateFormatException::class.java) { TemplatePackage.replaceJson(original, original, edited) }
        } finally {
            dir.deleteRecursively()
        }
    }
}
