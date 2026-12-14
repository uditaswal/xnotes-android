package com.xnotes.core.pdfform

import com.xnotes.core.geometry.Pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormNavigationTest {
    private fun widget(page: Int, rect: DoubleArray, tab: Long, index: Int = 0, on: Boolean = false, readOnly: Boolean = false) =
        FormWidgetInfo(index, page, rect, onState = null, on = on, tab = tab, readOnly = readOnly)

    private fun field(
        name: String,
        kind: FormFieldKind = FormFieldKind.TEXT,
        widgets: List<FormWidgetInfo>,
        readOnly: Boolean = false,
        tooltip: String? = null,
    ) = FormFieldInfo(
        name = name, kind = kind, value = emptyList(), display = "", options = emptyList(),
        readOnly = readOnly, required = false, multiline = false, password = false, comb = false,
        maxLen = null, editable = false, multiSelect = false, quadding = 0, fontSize = 0.0,
        tooltip = tooltip, dateFormat = null, widgets = widgets,
    )

    private val name = field("name", widgets = listOf(widget(0, doubleArrayOf(20.0, 350.0, 280.0, 372.0), tab = 0)))
    private val agree = field("agree", FormFieldKind.CHECKBOX, listOf(widget(0, doubleArrayOf(20.0, 310.0, 36.0, 326.0), tab = 1)))
    private val city = field("city", widgets = listOf(widget(1, doubleArrayOf(20.0, 180.0, 280.0, 200.0), tab = 3)))
    private val country = field("country", FormFieldKind.COMBO, listOf(widget(0, doubleArrayOf(20.0, 220.0, 200.0, 240.0), tab = 2)))
    private val locked = field("locked", widgets = listOf(widget(0, doubleArrayOf(0.0, 0.0, 10.0, 10.0), tab = 4)), readOnly = true)
    private val button = field("print", FormFieldKind.BUTTON, listOf(widget(0, doubleArrayOf(100.0, 0.0, 150.0, 20.0), tab = 5)))

    private val all = listOf(city, button, agree, locked, name, country)

    @Test fun stopsFollowTheTabOrderAndSkipWhatCannotBeFilled() {
        assertEquals(listOf("name", "agree", "country", "city"), FormNavigation.stops(all).map { it.field.name })
    }

    @Test fun nextAndPreviousSkipCheckBoxesWhichATapTurns() {
        assertEquals(listOf("name", "country", "city"), FormNavigation.keyboardStops(all).map { it.field.name })
    }

    @Test fun stepsForwardAndBackAndStopsAtTheEnds() {
        val stops = FormNavigation.stops(all)
        assertEquals("agree", FormNavigation.step(stops, "name", forward = true)?.field?.name)
        assertEquals("country", FormNavigation.step(stops, "city", forward = false)?.field?.name)
        assertNull(FormNavigation.step(stops, "city", forward = true))
        assertNull(FormNavigation.step(stops, "name", forward = false))
    }

    @Test fun anUnknownFieldStepsToTheFirst() {
        assertEquals("name", FormNavigation.step(FormNavigation.stops(all), "gone", forward = true)?.field?.name)
    }

    @Test fun aTapFindsTheFieldUnderItOnItsPageOnly() {
        assertEquals("name", FormNavigation.hit(all, 0, Pt(100.0, 360.0), 0.0)?.field?.name)
        assertNull(FormNavigation.hit(all, 1, Pt(100.0, 360.0), 0.0))
        assertEquals("city", FormNavigation.hit(all, 1, Pt(100.0, 190.0), 0.0)?.field?.name)
    }

    @Test fun aTapJustBesideAFieldStillTakesItWithinTheSlop() {
        assertNull(FormNavigation.hit(all, 0, Pt(100.0, 374.0), 0.0))
        assertEquals("name", FormNavigation.hit(all, 0, Pt(100.0, 374.0), 3.0)?.field?.name)
    }

    @Test fun theSmallestWidgetUnderATapWins() {
        val big = field("box", widgets = listOf(widget(0, doubleArrayOf(0.0, 0.0, 300.0, 400.0), tab = 9)))
        assertEquals("agree", FormNavigation.hit(all + big, 0, Pt(28.0, 318.0), 0.0)?.field?.name)
    }

    @Test fun readOnlyFieldsAndButtonsTakeNoTap() {
        assertNull(FormNavigation.hit(all, 0, Pt(5.0, 5.0), 0.0))
        assertNull(FormNavigation.hit(all, 0, Pt(120.0, 10.0), 0.0))
    }

    @Test fun aTickedCheckBoxTurnsOffAndAnEmptyOneOn() {
        val on = widget(0, doubleArrayOf(0.0, 0.0, 10.0, 10.0), tab = 0, on = true)
        val off = widget(0, doubleArrayOf(0.0, 0.0, 10.0, 10.0), tab = 0, on = false)
        assertTrue(FormNavigation.turnsOff(field("c", FormFieldKind.CHECKBOX, listOf(on)), on))
        assertFalse(FormNavigation.turnsOff(field("c", FormFieldKind.CHECKBOX, listOf(off)), off))
        assertFalse(FormNavigation.turnsOff(field("r", FormFieldKind.RADIO, listOf(on)), on))
    }

    @Test fun kindsReadFromTheEngine() {
        assertEquals(FormFieldKind.DATE, FormFieldKind.of("date"))
        assertEquals(FormFieldKind.COMBO, FormFieldKind.of("combo"))
        assertEquals(FormFieldKind.BUTTON, FormFieldKind.of("something new"))
        assertTrue(FormFieldKind.DATE.typed)
        assertFalse(FormFieldKind.CHECKBOX.typed)
    }

    @Test fun theLabelIsTheTooltipElseTheLastPartOfTheName() {
        assertEquals("Your name", field("person.name", widgets = emptyList(), tooltip = "Your name").label)
        assertEquals("name", field("person.name", widgets = emptyList()).label)
    }
}
