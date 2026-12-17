package com.xnotes.core.pdfform

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormSuggestionsTest {
    private val profile = FormProfile(
        name = "Udit Aswal",
        address = "12 Rajpur Road, Dehradun",
        enrolment = "UK/1234/2020",
        email = "udit@example.com",
        phone = "9876543210",
    )
    private val today = LocalDate.of(2026, 3, 7)

    private fun field(name: String, kind: FormFieldKind = FormFieldKind.TEXT, tooltip: String? = null, maxLen: Int? = null, dateFormat: String? = null) =
        FormFieldInfo(
            name = name, kind = kind, value = emptyList(), display = "", options = emptyList(),
            readOnly = false, required = false, multiline = false, password = false, comb = false,
            maxLen = maxLen, editable = false, multiSelect = false, quadding = 0, fontSize = 0.0,
            tooltip = tooltip, dateFormat = dateFormat, widgets = emptyList(),
        )

    private fun suggest(f: FormFieldInfo) = FormSuggestions.of(f, profile, today)

    @Test fun aNameFieldOffersTheName() {
        assertEquals(listOf("Udit Aswal"), suggest(field("FullName")))
        assertEquals(listOf("Udit Aswal"), suggest(field("applicant_name")))
        assertEquals(listOf("Udit Aswal"), suggest(field("Text1", tooltip = "Your name")))
    }

    @Test fun aRelativesOrAFirmsNameIsNotTheUsers() {
        assertTrue(suggest(field("father_name")).isEmpty())
        assertTrue(suggest(field("Name of the firm")).isEmpty())
    }

    @Test fun addressEnrolmentEmailAndPhone() {
        assertEquals(listOf("12 Rajpur Road, Dehradun"), suggest(field("Address")))
        assertEquals(listOf("UK/1234/2020"), suggest(field("Enrolment No")))
        assertEquals(listOf("UK/1234/2020"), suggest(field("bar_registration")))
        assertEquals(listOf("udit@example.com"), suggest(field("Email address")))
        assertEquals(listOf("9876543210"), suggest(field("Mobile")))
    }

    @Test fun aDateFieldOffersTodayInItsOwnFormat() {
        assertEquals(listOf("07/03/2026"), suggest(field("Date1", FormFieldKind.DATE, dateFormat = "dd/mm/yyyy")))
        assertEquals(listOf("7 Mar 26"), suggest(field("Date1", FormFieldKind.DATE, dateFormat = "d mmm yy")))
        assertEquals(listOf("07/03/2026"), suggest(field("date")))
    }

    @Test fun aBirthDateIsNotToday() {
        assertTrue(suggest(field("date_of_birth")).isEmpty())
    }

    @Test fun aValueTooLongForTheFieldIsNotOffered() {
        assertTrue(suggest(field("name", maxLen = 4)).isEmpty())
    }

    @Test fun passwordFieldsNeverOfferSavedDetails() {
        val field = FormFieldInfo(
            name = "FullName", kind = FormFieldKind.TEXT, value = emptyList(), display = "", options = emptyList(),
            readOnly = false, required = false, multiline = false, password = true, comb = false,
            maxLen = null, editable = false, multiSelect = false, quadding = 0, fontSize = 0.0,
            tooltip = null, dateFormat = null, widgets = emptyList(),
        )
        assertTrue(suggest(field).isEmpty())
    }

    @Test fun choiceAndCheckFieldsGetNothing() {
        assertTrue(suggest(field("name", FormFieldKind.CHECKBOX)).isEmpty())
        assertTrue(suggest(field("name", FormFieldKind.COMBO)).isEmpty())
    }

    @Test fun anEmptyProfileOffersOnlyTheDate() {
        assertTrue(FormSuggestions.of(field("name"), FormProfile(), today).isEmpty())
        assertTrue(FormProfile().isEmpty)
    }

    @Test fun datesFormatLikeAcrobat() {
        assertEquals("2026-03-07", FormSuggestions.formatDate("yyyy-mm-dd", today))
        assertEquals("March 7, 2026", FormSuggestions.formatDate("mmmm d, yyyy", today))
        assertEquals("3/7/26", FormSuggestions.formatDate("m/d/yy", today))
    }
}
