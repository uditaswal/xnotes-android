package com.xnotes.platform

import android.content.Context
import com.xnotes.core.pdfform.FormProfile

/** The form profile ([FormProfile]) kept in the app's preferences, on this device only. */
internal object PdfFormsProfile {
    fun load(context: Context): FormProfile {
        val p = prefs(context)
        return FormProfile(
            name = p.getString(NAME, "").orEmpty(),
            address = p.getString(ADDRESS, "").orEmpty(),
            enrolment = p.getString(ENROLMENT, "").orEmpty(),
            email = p.getString(EMAIL, "").orEmpty(),
            phone = p.getString(PHONE, "").orEmpty(),
        )
    }

    fun save(context: Context, profile: FormProfile) {
        prefs(context).edit()
            .putString(NAME, profile.name.trim())
            .putString(ADDRESS, profile.address.trim())
            .putString(ENROLMENT, profile.enrolment.trim())
            .putString(EMAIL, profile.email.trim())
            .putString(PHONE, profile.phone.trim())
            .apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("form_profile", Context.MODE_PRIVATE)

    private const val NAME = "name"
    private const val ADDRESS = "address"
    private const val ENROLMENT = "enrolment"
    private const val EMAIL = "email"
    private const val PHONE = "phone"
}
