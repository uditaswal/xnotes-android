package com.xnotes.format

import com.xnotes.core.legal.PageNumberFormat
import com.xnotes.core.legal.PdfBatchKind
import com.xnotes.core.legal.PdfMarkSource
import com.xnotes.core.legal.PdfMarkTag
import com.xnotes.core.legal.StampAnchor
import com.xnotes.core.model.Rgba
import org.json.JSONObject

/** The optional mark metadata in a document. Unknown or damaged tags remain ordinary items. */
internal object PdfMarkCodec {
    fun encode(tag: PdfMarkTag): String {
        val s = tag.source
        val slots = JSONObject()
        s.slots.forEach { (anchor, text) -> slots.put(anchor.name, text) }
        return JSONObject().put("version", 1).put("id", tag.id).put("page", tag.page)
            .put("pages", tag.pages).put("sequence", tag.sequence).put("anchor", tag.anchor.name)
            .put("source", JSONObject().put("kind", s.kind.name).put("text", s.text)
                .put("slots", slots).put("format", s.format.name).put("anchor", s.anchor.name)
                .put("first", s.first).put("digits", s.digits).put("size", s.sizePt)
                .put("colour", Rgba.toHex(s.colour)).put("underline", s.underline)
                .put("diagonal", s.diagonal).put("opacity", s.opacity)
                .put("date", s.date).put("file", s.fileName)).toString()
    }

    fun decode(text: String?): PdfMarkTag? = runCatching {
        val o = JSONObject(requireNotNull(text))
        require(o.getInt("version") == 1)
        val s = o.getJSONObject("source")
        val slots = s.getJSONObject("slots")
        val source = PdfMarkSource(
            kind = PdfBatchKind.valueOf(s.getString("kind")), text = s.optString("text"),
            slots = StampAnchor.entries.filter { slots.has(it.name) }.associateWith { slots.getString(it.name) },
            format = PageNumberFormat.valueOf(s.getString("format")), anchor = StampAnchor.valueOf(s.getString("anchor")),
            first = s.getLong("first").coerceAtLeast(0), digits = s.getInt("digits").coerceIn(1, 18),
            sizePt = s.getDouble("size").takeIf { it.isFinite() && it in 1.0..1000.0 } ?: error("Invalid size"),
            colour = Rgba.fromHex(s.getString("colour")) ?: error("Invalid colour"),
            underline = s.optBoolean("underline"), diagonal = s.optBoolean("diagonal"),
            opacity = s.optDouble("opacity", 1.0).coerceIn(0.05, 1.0),
            date = s.optString("date"), fileName = s.optString("file"),
        )
        PdfMarkTag(
            o.getString("id").also { require(it.isNotBlank()) }, source,
            o.getInt("page").also { require(it > 0) }, o.getInt("pages").also { require(it > 0) },
            o.getInt("sequence").also { require(it >= 0) }, StampAnchor.valueOf(o.getString("anchor")),
        )
    }.getOrNull()
}
