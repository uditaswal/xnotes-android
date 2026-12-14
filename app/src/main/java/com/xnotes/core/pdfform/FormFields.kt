package com.xnotes.core.pdfform

import com.xnotes.core.geometry.Pt

/** What a PDF form field takes. */
enum class FormFieldKind {
    TEXT, DATE, CHECKBOX, RADIO, COMBO, LIST, BUTTON, SIGNATURE;

    /** Typed into: a text field opens the keyboard. */
    val typed: Boolean get() = this == TEXT || this == DATE

    companion object {
        /** The engine's name for a kind; anything unknown is a button, which the editor leaves alone. */
        fun of(name: String): FormFieldKind = when (name) {
            "text" -> TEXT
            "date" -> DATE
            "checkbox" -> CHECKBOX
            "radio" -> RADIO
            "combo" -> COMBO
            "list" -> LIST
            "signature" -> SIGNATURE
            else -> BUTTON
        }
    }
}

/** One place a field shows: [rect] is `[x0, y0, x1, y1]` in PDF user space on 0-based [page]. */
class FormWidgetInfo(
    val index: Int,
    val page: Int,
    val rect: DoubleArray,
    /** Check boxes and radio buttons: the state that turns this one on. */
    val onState: String?,
    val on: Boolean,
    /** Its place in the document's tab order. */
    val tab: Long,
    val readOnly: Boolean,
) {
    fun contains(at: Pt, slop: Double): Boolean =
        at.x >= rect[0] - slop && at.x <= rect[2] + slop && at.y >= rect[1] - slop && at.y <= rect[3] + slop

    val area: Double get() = (rect[2] - rect[0]) * (rect[3] - rect[1])
}

/** A field of a PDF form, as the engine lists it. */
class FormFieldInfo(
    val name: String,
    val kind: FormFieldKind,
    /** Text: the text. Check box and radio: the on state. Choice: the selected export values. */
    val value: List<String>,
    /** The value as one line, choices by their shown text. */
    val display: String,
    /** Choice options, export value to shown text. */
    val options: List<Pair<String, String>>,
    val readOnly: Boolean,
    val required: Boolean,
    val multiline: Boolean,
    val password: Boolean,
    val comb: Boolean,
    val maxLen: Int?,
    /** A combo box that also takes typed text. */
    val editable: Boolean,
    val multiSelect: Boolean,
    /** 0 left, 1 centred, 2 right. */
    val quadding: Int,
    /** The text size its appearance asks for; 0 fits the text to the box. */
    val fontSize: Double,
    val tooltip: String?,
    /** Date fields: their format, such as `dd/mm/yyyy`. */
    val dateFormat: String?,
    val widgets: List<FormWidgetInfo>,
) {
    /** Takes a value from the editor: not read-only, and not a button or a signature, which it does not fill. */
    val fillable: Boolean
        get() = !readOnly && kind != FormFieldKind.BUTTON && kind != FormFieldKind.SIGNATURE && widgets.any { !it.readOnly }

    /** The text the field holds now, for the editor to open with. */
    val text: String get() = value.firstOrNull().orEmpty()

    /** The name a person reads: the tooltip when the form gives one, else the field's own name. */
    val label: String get() = tooltip?.takeIf { it.isNotBlank() } ?: name.substringAfterLast('.')

    /** Its first widget in tab order that takes input. */
    val firstWidget: FormWidgetInfo? get() = widgets.filter { !it.readOnly }.minByOrNull { it.tab }
}

/** A field and the widget of it that was tapped or stepped to. */
data class FormStop(val field: FormFieldInfo, val widget: FormWidgetInfo)

/** Finding a field under a tap and stepping through the form in its tab order. Pure, so it is tested on the JVM. */
object FormNavigation {
    /** The fields the editor steps through, each at its first widget, in the PDF's tab order. */
    fun stops(fields: List<FormFieldInfo>): List<FormStop> =
        fields.filter { it.fillable }
            .mapNotNull { f -> f.firstWidget?.let { FormStop(f, it) } }
            .sortedWith(compareBy<FormStop> { it.widget.tab }.thenBy { it.widget.page })

    /**
     * The stops Next and Previous step through: those typed into or picked from a list. A check
     * box or radio button turns at a tap, so stepping onto one would change it.
     */
    fun keyboardStops(fields: List<FormFieldInfo>): List<FormStop> =
        stops(fields).filter { it.field.kind != FormFieldKind.CHECKBOX && it.field.kind != FormFieldKind.RADIO }

    /**
     * The field and widget on 0-based [page] a tap at user point [at] means: of the widgets grown
     * by [slop] points that hold it, the smallest, so a check box inside a larger box still takes
     * its own tap. Null when no fillable field is there.
     */
    fun hit(fields: List<FormFieldInfo>, page: Int, at: Pt, slop: Double): FormStop? {
        var best: FormStop? = null
        for (f in fields) {
            if (!f.fillable) continue
            for (w in f.widgets) {
                if (w.page != page || w.readOnly || !w.contains(at, slop)) continue
                if (best == null || w.area < best.widget.area) best = FormStop(f, w)
            }
        }
        return best
    }

    /** The stop after (or, not [forward], before) field [name]; null at either end. */
    fun step(stops: List<FormStop>, name: String, forward: Boolean): FormStop? {
        val i = stops.indexOfFirst { it.field.name == name }
        if (i < 0) return stops.firstOrNull()
        return stops.getOrNull(if (forward) i + 1 else i - 1)
    }

    /** Whether tapping a check box or radio widget turns it off rather than on. */
    fun turnsOff(field: FormFieldInfo, widget: FormWidgetInfo): Boolean =
        field.kind == FormFieldKind.CHECKBOX && widget.on
}
