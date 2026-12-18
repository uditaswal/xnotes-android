package com.xnotes.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TemplateEditPackageTest {
    @Test fun editingPreservesUnknownEntriesAndEmptyDirectories() {
        val dir = createTempDir(prefix = "template-extra")
        try {
            val original = File(dir, "original")
            val copy = File(dir, "copy")
            val json = """{ "xtemplate": 1, "name": "Original", "items": [] }"""
            java.util.zip.ZipOutputStream(original.outputStream()).use { zip ->
                zip.setComment("Package notes")
                for ((name, bytes) in listOf(
                    "template.json" to json.toByteArray(),
                    "extras/" to byteArrayOf(),
                    "extras/empty/" to byteArrayOf(),
                    "extras/custom.bin" to byteArrayOf(0, 1, 2, 3),
                )) {
                    zip.putNextEntry(java.util.zip.ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            TemplatePackage.replaceJson(original, copy, json.replace("Original", "Edited"))
            java.util.zip.ZipFile(copy).use { zip ->
                assertEquals("Package notes", zip.comment)
                assertTrue(zip.getEntry("extras/empty/").isDirectory)
                assertTrue(zip.getInputStream(zip.getEntry("extras/custom.bin")).use { it.readBytes() }
                    .contentEquals(byteArrayOf(0, 1, 2, 3)))
            }
            assertEquals(json, TemplatePackage.readJson(original))
        } finally {
            dir.deleteRecursively()
        }
    }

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
