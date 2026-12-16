package com.xnotes.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextDecodingTest {

    @Test
    fun `plain UTF-8 stays as it is`() {
        assertEquals("Café;1", TextDecoding.decode("Café;1".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun `a UTF-8 byte-order mark is dropped`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "a,b".toByteArray(Charsets.UTF_8)
        assertEquals("a,b", TextDecoding.decode(bytes))
    }

    @Test
    fun `UTF-16 with a byte-order mark is read`() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Ünï".toByteArray(Charsets.UTF_16LE)
        assertEquals("Ünï", TextDecoding.decode(bytes))
    }

    @Test
    fun `Windows-1252 bytes are not turned into replacement characters`() {
        val bytes = "Café €5".toByteArray(charset("windows-1252"))
        assertNull(TextDecoding.strictUtf8(bytes))
        assertEquals("Café €5", TextDecoding.decode(bytes))
    }
}
