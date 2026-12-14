package com.xnotes.platform

import com.xnotes.core.pdfform.FormFieldKind
import com.xnotes.core.pdfform.FormFieldInfo
import com.xnotes.core.pdfform.FormWidgetInfo
import org.json.JSONArray
import org.json.JSONObject

/** Where a printed blank seems to ask for an answer. [kind] is "text", "checkbox" or "comb"; [rect] is `[x0, y0, x1, y1]` in user space. */
data class PdfFormBlank(val kind: String, val rect: DoubleArray, val name: String, val cells: Int) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind)
        put("rect", JSONArray(rect.toList()))
        put("name", name)
        put("cells", cells)
    }
}

/** A value to put in a field, as the engine takes it. */
sealed interface PdfFormValue {
    fun toJson(): String

    data class Text(val text: String) : PdfFormValue {
        override fun toJson(): String = JSONObject().put("text", text).toString()
    }

    data class Check(val on: Boolean) : PdfFormValue {
        override fun toJson(): String = JSONObject().put("check", on).toString()
    }

    /** Turns on widget [index] of a check box or radio group. */
    data class Widget(val index: Int) : PdfFormValue {
        override fun toJson(): String = JSONObject().put("widget", index).toString()
    }

    /** Combo and list boxes: the export values to select. */
    data class Choice(val values: List<String>) : PdfFormValue {
        override fun toJson(): String = JSONObject().put("choice", JSONArray(values)).toString()
    }
}

/**
 * One PDF open for filling in the Rust engine: it lists the form's fields, writes values with
 * fresh appearance streams, clears and flattens the form, and finds the blanks of a printed form to
 * make fillable. The document changes in memory until [saveRebased] returns its bytes.
 *
 * Calls block, so keep them off the main thread. They are serialised per session.
 */
class PdfForms private constructor(private var handle: Long, val pageCount: Int) : AutoCloseable {
    private val lock = Any()

    /** The fields that show on a page, in tab order. */
    fun fields(): List<FormFieldInfo> = parseFields(call { PdfFormsNative.nativeFields(it) } as JSONArray)

    /** Puts [value] in field [name]; answers every field as it now is. Throws [PdfKitException] with the reason when the field refuses it. */
    fun setValue(name: String, value: PdfFormValue): List<FormFieldInfo> =
        parseFields(call { PdfFormsNative.nativeSetValue(it, name, value.toJson()) } as JSONArray)

    /** Clear form: every field back to its default. Returns how many changed. */
    fun reset(): Int = call { PdfFormsNative.nativeReset(it) } as Int

    /** Burns the values into the pages and removes the fields. Returns how many were merged. */
    fun flatten(): Int = call { PdfFormsNative.nativeFlatten(it) } as Int

    /** The blanks of printed page [page] (0-based) that have no field yet. */
    fun detect(page: Int): List<PdfFormBlank> = (call { PdfFormsNative.nativeDetect(it, page) } as JSONArray).let { arr ->
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PdfFormBlank(o.getString("kind"), o.getJSONArray("rect").doubles(), o.getString("name"), o.optInt("cells", 0))
        }
    }

    /** Make fillable: a real field at each of [blanks] on [page]. Returns their names. */
    fun addFields(page: Int, blanks: List<PdfFormBlank>): List<String> {
        val json = JSONArray().apply { blanks.forEach { put(it.toJson()) } }.toString()
        val arr = call { PdfFormsNative.nativeAddFields(it, page, json) } as JSONArray
        return (0 until arr.length()).map { arr.getString(it) }
    }

    /** The PDF with every change applied, which the session then reads as its new original. */
    fun saveRebased(): ByteArray = synchronized(lock) { PdfFormsNative.nativeSaveRebased(live()) } ?: throw PdfKitException("The PDF could not be saved.")

    override fun close() {
        synchronized(lock) {
            if (handle != 0L) PdfFormsNative.nativeClose(handle)
            handle = 0L
        }
    }

    private fun live(): Long = handle.also { if (it == 0L) throw PdfKitException("The document is closed.") }

    private fun call(block: (Long) -> String): Any? = synchronized(lock) { unwrap(block(live())) }

    companion object {
        /** Whether the engine's library is in this build. */
        val available: Boolean get() = PdfFormsNative.loaded

        /** Opens [bytes] for filling; throws [PdfKitException] when they are not a PDF the engine reads. */
        fun open(bytes: ByteArray): PdfForms {
            if (!PdfFormsNative.loaded) throw PdfKitException("PDF forms are not available in this build.")
            val out = LongArray(1)
            val pages = unwrap(PdfFormsNative.nativeOpen(bytes, out)) as Int
            return PdfForms(out[0], pages)
        }

        private fun unwrap(json: String): Any? {
            val answer = JSONObject(json)
            if (answer.has("error")) throw PdfKitException(answer.getString("error"))
            return answer.opt("ok").takeIf { it != JSONObject.NULL }
        }

        /** The engine's field listing as the core model. */
        internal fun parseFields(arr: JSONArray): List<FormFieldInfo> = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            FormFieldInfo(
                name = o.getString("name"),
                kind = FormFieldKind.of(o.getString("kind")),
                value = o.getJSONArray("value").strings(),
                display = o.optString("display", ""),
                options = o.getJSONArray("options").let { opts ->
                    (0 until opts.length()).map { j -> opts.getJSONArray(j).let { it.getString(0) to it.getString(1) } }
                },
                readOnly = o.optBoolean("readOnly"),
                required = o.optBoolean("required"),
                multiline = o.optBoolean("multiline"),
                password = o.optBoolean("password"),
                comb = o.optBoolean("comb"),
                maxLen = if (o.isNull("maxLen")) null else o.optInt("maxLen"),
                editable = o.optBoolean("editable"),
                multiSelect = o.optBoolean("multiSelect"),
                quadding = o.optInt("quadding", 0),
                fontSize = o.optDouble("fontSize", 0.0),
                tooltip = if (o.isNull("tooltip")) null else o.optString("tooltip"),
                dateFormat = if (o.isNull("dateFormat")) null else o.optString("dateFormat"),
                widgets = o.getJSONArray("widgets").let { ws ->
                    (0 until ws.length()).map { j ->
                        val w = ws.getJSONObject(j)
                        FormWidgetInfo(
                            index = w.getInt("index"),
                            page = w.getInt("page"),
                            rect = w.getJSONArray("rect").doubles(),
                            onState = if (w.isNull("onState")) null else w.optString("onState"),
                            on = w.optBoolean("on"),
                            tab = w.optLong("tab", Long.MAX_VALUE),
                            readOnly = w.optBoolean("readOnly"),
                        )
                    }
                },
            )
        }
    }
}

private fun JSONArray.doubles(): DoubleArray = DoubleArray(length()) { getDouble(it) }

private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
