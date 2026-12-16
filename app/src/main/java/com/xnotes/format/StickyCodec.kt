package com.xnotes.format

import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.StickyColor
import com.xnotes.core.model.StickyContent
import com.xnotes.core.model.StickyItem
import java.util.UUID

/** Shared manifest fields for sticky items in notes and infinite canvases. */
internal object StickyCodec {
    fun write(j: JsonWrite, item: StickyItem) {
        val anchor = item.anchor
        val content = item.content
        j.beginObject()
        j.name("kind").value(StickyItem.KIND)
        if (item.locked) j.name("locked").value(true)
        j.name("sticky").beginObject()
        j.name("id").value(item.id)
        j.name("x").value(anchor.x)
        j.name("y").value(anchor.y)
        j.name("text").value(content.text)
        if (content.title.isNotEmpty()) j.name("title").value(content.title)
        j.name("color").value(content.color.id)
        j.name("author").value(item.author)
        j.name("created").value(item.created.toString())
        j.endObject()
        j.endObject()
    }

    fun read(p: JsonPull): StickyItem? {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return null
        }
        var id = ""
        var x = Double.NaN
        var y = Double.NaN
        var text = ""
        var title = ""
        var color = StickyColor.YELLOW
        var author = ""
        var created = 0L
        p.beginObject()
        while (p.hasNext()) {
            val name = p.nextName()
            when (p.peek()) {
                JsonPull.Token.STRING -> when (name) {
                    "id" -> id = p.nextString()
                    "text" -> text = p.nextString().take(StickyItem.MAX_TEXT)
                    "title" -> title = p.nextString().take(StickyItem.MAX_TITLE)
                    "color" -> color = StickyColor.fromId(p.nextString())
                    "author" -> author = p.nextString()
                    "created" -> created = p.nextString().toLongOrNull() ?: 0L
                    else -> p.skipValue()
                }
                JsonPull.Token.NUMBER -> when (name) {
                    "x" -> x = p.nextDouble()
                    "y" -> y = p.nextDouble()
                    else -> p.skipValue()
                }
                else -> p.skipValue()
            }
        }
        p.endObject()
        if (!x.isFinite() || !y.isFinite()) return null
        return StickyItem(Pt(x, y), author, created, id.ifBlank { UUID.randomUUID().toString() }, StickyContent(text, color, title))
    }
}
