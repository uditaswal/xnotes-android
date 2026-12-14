package com.xnotes.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPasswordRulesTest {
    @Test fun passwordLimitsUseUtf8Bytes() {
        assertTrue(PdfPasswordRules.canProtect("a".repeat(127)))
        assertTrue(PdfPasswordRules.canProtect("é".repeat(63) + "a"))
        assertFalse(PdfPasswordRules.canProtect("é".repeat(64)))
        assertTrue(PdfPasswordRules.canOpen("é".repeat(64)))
        assertFalse(PdfPasswordRules.canOpen(""))
        assertFalse(PdfPasswordRules.canOpen("abc\u0000def"))
    }

    @Test fun printAndCopyCanBeRestrictedIndependently() {
        assertEquals(-1, PdfPasswordRules.permissions(print = true, copy = true))
        assertEquals(-1 and 0x804.inv(), PdfPasswordRules.permissions(print = false, copy = true))
        assertEquals(-1 and 0x010.inv(), PdfPasswordRules.permissions(print = true, copy = false))
        assertEquals(-1 and 0x814.inv(), PdfPasswordRules.permissions(print = false, copy = false))
    }
}
