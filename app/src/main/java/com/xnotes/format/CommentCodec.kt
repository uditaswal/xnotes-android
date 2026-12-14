package com.xnotes.format

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CommentContent
import com.xnotes.core.model.CommentMessage
import com.xnotes.core.model.CommentThread
import java.util.UUID

/** Manifest fields for comment threads, shared by notes and PDF-backed notes. */
internal object CommentCodec {
    fun write(j: JsonWrite, item: CommentThread) {
        j.beginObject()
        j.name("kind").value(CommentThread.KIND)
        if (item.locked) j.name("locked").value(true)
        j.name("comment").beginObject()
        j.name("id").value(item.id)
        j.name("x").value(item.anchor.x)
        j.name("y").value(item.anchor.y)
        item.target?.let { t ->
            j.name("tx").value(t.x); j.name("ty").value(t.y); j.name("tw").value(t.w); j.name("th").value(t.h)
        }
        if (item.quote.isNotEmpty()) j.name("quote").value(item.quote)
        j.name("resolved").value(item.content.resolved)
        j.name("messages").beginArray()
        for (m in item.content.messages) {
            j.beginObject()
            j.name("id").value(m.id)
            j.name("author").value(m.author)
            j.name("created").value(m.created.toString())
            j.name("text").value(m.text)
            j.endObject()
        }
        j.endArray()
        j.endObject()
        j.endObject()
    }

    fun read(p: JsonPull): CommentThread? {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return null
        }
        var id = ""
        var x = Double.NaN
        var y = Double.NaN
        val t = DoubleArray(4) { Double.NaN }
        var quote = ""
        var resolved = false
        val messages = ArrayList<CommentMessage>()
        p.beginObject()
        while (p.hasNext()) {
            val name = p.nextName()
            when (p.peek()) {
                JsonPull.Token.STRING -> when (name) {
                    "id" -> id = p.nextString()
                    "quote" -> quote = p.nextString().take(CommentThread.MAX_TEXT)
                    else -> p.skipValue()
                }
                JsonPull.Token.NUMBER -> when (name) {
                    "x" -> x = p.nextDouble()
                    "y" -> y = p.nextDouble()
                    "tx" -> t[0] = p.nextDouble()
                    "ty" -> t[1] = p.nextDouble()
                    "tw" -> t[2] = p.nextDouble()
                    "th" -> t[3] = p.nextDouble()
                    else -> p.skipValue()
                }
                JsonPull.Token.BOOLEAN -> if (name == "resolved") resolved = p.nextBoolean() else p.skipValue()
                JsonPull.Token.BEGIN_ARRAY -> if (name == "messages") readMessages(p, messages) else p.skipValue()
                else -> p.skipValue()
            }
        }
        p.endObject()
        if (!x.isFinite() || !y.isFinite()) return null
        val target = if (t.all { it.isFinite() }) Rect(t[0], t[1], t[2], t[3]) else null
        return CommentThread(
            Pt(x, y), target, quote, id.ifBlank { UUID.randomUUID().toString() },
            CommentContent(messages, resolved),
        )
    }

    private fun readMessages(p: JsonPull, into: MutableList<CommentMessage>) {
        p.beginArray()
        while (p.hasNext()) {
            if (p.peek() != JsonPull.Token.BEGIN_OBJECT) { p.skipValue(); continue }
            var id = ""
            var author = ""
            var created = 0L
            var text = ""
            p.beginObject()
            while (p.hasNext()) {
                val name = p.nextName()
                if (p.peek() != JsonPull.Token.STRING) { p.skipValue(); continue }
                when (name) {
                    "id" -> id = p.nextString()
                    "author" -> author = p.nextString()
                    "created" -> created = p.nextString().toLongOrNull() ?: 0L
                    "text" -> text = p.nextString().take(CommentThread.MAX_TEXT)
                    else -> p.skipValue()
                }
            }
            p.endObject()
            if (into.size < CommentThread.MAX_MESSAGES) {
                into.add(CommentMessage(author, created, text, id.ifBlank { UUID.randomUUID().toString() }))
            }
        }
        p.endArray()
    }
}
