package com.xnotes.format

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CommentContent
import com.xnotes.core.model.CommentMessage
import com.xnotes.core.model.CommentThread
import java.io.StringReader
import java.io.StringWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommentCodecTest {
    private fun sample() = CommentThread(
        Pt(700.0, 120.5), Rect(40.0, 100.0, 200.0, 18.0), "the lessee", "c-1",
        CommentContent(listOf(CommentMessage("Udit", 10L, "Define this", "m1"), CommentMessage("Ravi", 20L, "Done", "m2")), resolved = true),
    )

    @Test fun threadRoundTripsThroughItsOwnCodec() {
        val w = StringWriter()
        CommentCodec.write(JsonWrite(w), sample())
        val p = JsonPull(StringReader(w.toString()))
        p.beginObject()
        assertEquals("kind", p.nextName())
        assertEquals(CommentThread.KIND, p.nextString())
        assertEquals("comment", p.nextName())
        val back = CommentCodec.read(p)!!
        assertEquals("c-1", back.id)
        assertEquals(Pt(700.0, 120.5), back.anchor)
        assertEquals(Rect(40.0, 100.0, 200.0, 18.0), back.target)
        assertEquals("the lessee", back.quote)
        assertEquals(sample().content, back.content)
    }

    @Test fun badAnchorIsDropped() {
        assertNull(CommentCodec.read(JsonPull(StringReader("""{"id":"a","quote":"x"}"""))))
    }
}
