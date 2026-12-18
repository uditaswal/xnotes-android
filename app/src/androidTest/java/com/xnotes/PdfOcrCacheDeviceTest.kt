package com.xnotes

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xnotes.platform.PdfOcr
import java.io.File
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfOcrCacheDeviceTest {
    @Test fun forgettingRemovesTheRedactedDocumentsCache() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val key = UUID.randomUUID().toString().replace("-", "").repeat(2)
        val cache = File(PdfOcr.folder(context), "$key.json")
        cache.parentFile!!.mkdirs()
        cache.writeText("[[]]")
        try {
            PdfOcr(context).forget(key)
            assertFalse(cache.exists())
        } finally {
            cache.delete()
        }
    }
}
