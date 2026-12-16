package com.xnotes.ui

import android.graphics.Bitmap
import android.graphics.Color
import com.xnotes.core.model.Rgba
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class SignatureColorTest {
    @Test fun tintKeepsDimensionsAndAlpha() {
        val source = Bitmap.createBitmap(3, 2, Bitmap.Config.ARGB_8888)
        source.setPixel(1, 0, Color.argb(128, 0, 0, 0))
        val bytes = ByteArrayOutputStream().use { out ->
            source.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        source.recycle()
        val result = requireNotNull(tintSignature(bytes, Rgba(0, 0, 255)))
        val tinted = requireNotNull(android.graphics.BitmapFactory.decodeByteArray(result, 0, result.size))
        assertEquals(3, tinted.width)
        assertEquals(2, tinted.height)
        assertEquals(0, Color.alpha(tinted.getPixel(0, 0)))
        assertEquals(128, Color.alpha(tinted.getPixel(1, 0)))
        assertEquals(255, Color.blue(tinted.getPixel(1, 0)))
        tinted.recycle()
    }
}
