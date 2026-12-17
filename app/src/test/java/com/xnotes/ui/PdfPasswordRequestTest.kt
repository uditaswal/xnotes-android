package com.xnotes.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPasswordRequestTest {
    @Test fun submissionKeepsThePromptInVerifyingState() {
        val answer = CompletableDeferred<PdfPasswordEntry?>()
        val request = PdfPasswordRequest(false, false, answer) {}
        val entry = PdfPasswordEntry("secret", false)
        assertFalse(request.verifying)
        request.submit(entry)
        assertTrue(request.verifying)
        assertSame(entry, runBlocking { answer.await() })
    }
}
