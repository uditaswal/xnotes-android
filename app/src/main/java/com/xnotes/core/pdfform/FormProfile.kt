package com.xnotes.core.pdfform

import java.time.LocalDate
import java.util.Locale

/**
 * The details a person writes on form after form, kept once so a field can take them in a tap:
 * their name, address, enrolment number (an advocate's bar registration), email and phone.
 */
data class FormProfile(
    val name: String = "",
    val address: String = "",
    val enrolment: String = "",
    val email: String = "",
    val phone: String = "",
) {
    val isEmpty: Boolean get() = listOf(name, address, enrolment, email, phone).all { it.isBlank() }
}

/** Which saved detail a field asks for, read from its name and tooltip. Pure, so it is tested on the JVM. */
object FormSuggestions {
    /**
     * One-tap values for [field]: the profile's detail its label asks for, and today's date for a
     * date field, in the field's own format. Empty when nothing fits, and for anything but a text
     * or date field.
     */
    fun of(field: FormFieldInfo, profile: FormProfile, today: LocalDate = LocalDate.now()): List<String> {
        if (field.password || !field.kind.typed) return emptyList()
        val words = normalise(field.name + " " + field.tooltip.orEmpty())
        val out = ArrayList<String>()
        fun offer(v: String) {
            val t = v.trim()
            if (t.isNotEmpty() && t !in out && fits(field, t)) out += t
        }
        val dateLike = (field.kind == FormFieldKind.DATE || DATE.any { it in words }) && " birth " !in words
        if (dateLike) offer(formatDate(field.dateFormat ?: "dd/mm/yyyy", today))
        if (ENROLMENT.any { it in words }) offer(profile.enrolment)
        if (EMAIL.any { it in words }) offer(profile.email)
        if (PHONE.any { it in words }) offer(profile.phone)
        if (ADDRESS.any { it in words } && EMAIL.none { it in words }) offer(profile.address)
        if (" name " in words && RELATIVE.none { it in words } && ORGANISATION.none { it in words }) offer(profile.name)
        return out
    }

    /** Lowercase words with single spaces and a space at each end, so a keyword matches whole words. */
    internal fun normalise(text: String): String {
        // Split camel case (`FullName`) and separators (`full_name`, `name.first`) into words.
        val spaced = text.replace(Regex("([a-z])([A-Z])"), "$1 $2")
        return " " + spaced.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.joinToString(" ") + " "
    }

    /** Whether [value] fits [field]'s character limit. */
    private fun fits(field: FormFieldInfo, value: String): Boolean = field.maxLen?.let { value.length <= it } ?: true

    /**
     * [date] in an Acrobat date format (`AFDate_FormatEx`): `d`, `dd`, `m`, `mm`, `mmm`, `mmmm`,
     * `yy` and `yyyy`, anything else written as it is.
     */
    fun formatDate(format: String, date: LocalDate): String {
        val out = StringBuilder()
        var i = 0
        while (i < format.length) {
            val c = format[i]
            var run = 1
            while (i + run < format.length && format[i + run] == c) run++
            out.append(
                when (c) {
                    'd' -> if (run >= 2) two(date.dayOfMonth) else date.dayOfMonth.toString()
                    'm' -> when {
                        run >= 4 -> MONTHS[date.monthValue - 1]
                        run == 3 -> MONTHS[date.monthValue - 1].take(3)
                        run == 2 -> two(date.monthValue)
                        else -> date.monthValue.toString()
                    }
                    'y' -> if (run >= 4) date.year.toString() else two(date.year % 100)
                    else -> c.toString().repeat(run)
                },
            )
            i += run
        }
        return out.toString()
    }

    private fun two(n: Int): String = String.format(Locale.ROOT, "%02d", n)

    private val MONTHS = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    private val DATE = listOf(" date ", " dated ")
    private val ENROLMENT = listOf(" enrolment ", " enrollment ", " enrol ", " enroll ", " bar ", " registration ", " reg ", " advocate code ")
    private val EMAIL = listOf(" email ", " e mail ", " mail ")
    private val PHONE = listOf(" phone ", " mobile ", " tel ", " telephone ", " contact number ", " contact no ")
    private val ADDRESS = listOf(" address ", " addr ")
    private val RELATIVE = listOf(" father ", " mother ", " spouse ", " husband ", " wife ", " son ", " daughter ", " guardian ")
    private val ORGANISATION = listOf(" firm ", " company ", " court ", " bank ", " file ", " organisation ", " organization ")
}
