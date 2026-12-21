package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** Today and the calendar are only done when a tap path from Home, the tool tray and Preferences reaches them. */
class DailyCalendarReachabilityTest {
    @Test fun homeSidebarAndRailHaveATodayButton() {
        assertTrue(Reachability.mentions("Backstage.kt", "Command(XnotesIcons.calendar, stringResource(R.string.daily_today), selected = false) { DailyNotes.today() }"))
        assertTrue(Reachability.mentions("Backstage.kt", "RailItem(XnotesIcons.calendar, stringResource(R.string.daily_today), selected = false) { DailyNotes.today() }"))
    }

    @Test fun homeSidebarAndRailOpenTheCalendarWithoutTheTray() {
        assertTrue(Reachability.mentions("Backstage.kt", "Command(XnotesIcons.calendarMonth, stringResource(R.string.calendar_title), selected = DailyCalendar.open) { DailyCalendar.show() }"))
        assertTrue(Reachability.mentions("Backstage.kt", "RailItem(XnotesIcons.calendarMonth, stringResource(R.string.calendar_title), selected = DailyCalendar.open) { DailyCalendar.show() }"))
    }

    @Test fun theQuickSwitcherAlwaysOffersTheCalendar() {
        assertTrue(Reachability.mentions("com/xnotes/ui/QuickSwitcher.kt", "            add(QuickItem(ACTION_CALENDAR, showCalendar, QuickItem.Kind.ACTION))"))
        assertTrue(Reachability.mentions("com/xnotes/ui/QuickSwitcher.kt", "item.id == ACTION_CALENDAR -> DailyCalendar.show()"))
    }

    @Test fun theHostsAreComposedOnceAboveHomeAndTheEditor() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.DailyNotesHost(editor, ::openTreeFile)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.CalendarHost(editor, ::openTreeFile)"))
        Reachability.assertAllUsed("DailyNotes.kt", "DailyNotesHost", "DailyDayBar")
        Reachability.assertAllUsed("CalendarScreen.kt", "CalendarHost")
    }

    @Test fun theDayArrowsSitInTheTypedNoteHeader() {
        assertTrue(Reachability.mentions("TypedNotePane.kt", "DailyDayBar(editor)"))
    }

    @Test fun theDailyNoteHeaderOffersHourEditing() {
        assertTrue(Reachability.mentions("DailyNotes.kt", "if (editor.openIsMarkdown) DailyNoteHours(editor)"))
        assertTrue(Reachability.mentions("DailyHoursControls.kt", "com.xnotes.core.calendar.DailyHoursFlow.change(doc.flow, next)"))
    }

    @Test fun theToolTrayCanHoldACalendarCellThatOpensIt() {
        assertTrue(Reachability.mentions("Tray.kt", "CALENDAR(\"calendar\")"))
        assertTrue(Reachability.mentions("TrayBar.kt", "TrayItem.CALENDAR -> DailyCalendar.show()"))
        assertTrue(Reachability.mentions("TrayBar.kt", "TrayItem.unpinned(tray.items)"))
        assertTrue(Reachability.mentions("TrayBar.kt", "TrayItem.CALENDAR -> XnotesIcons.calendar"))
        assertTrue(Reachability.mentions("TrayBar.kt", "TrayItem.CALENDAR -> R.string.calendar_title"))
    }

    @Test fun preferencesShowTheFolderAndTemplateChoice() {
        assertTrue(Reachability.mentions("ForkPreferenceGroups.kt", "DailyPreferences()"))
        Reachability.assertAllUsed("DailyPreferences.kt", "DailyPreferences")
    }

    @Test fun theCalendarReadsNotesAndExports() {
        Reachability.assertAllUsed("CalendarScan.kt", "CalendarScan")
        Reachability.assertAllUsed("CalendarExport.kt", "exportCalendar")
        Reachability.assertAllUsed("DailyStore.kt", "DailyStore", "DailySettings")
    }

    @Test fun theCoreLogicIsUsedByTheUi() {
        Reachability.assertAllUsed("DateGather.kt", "DateGather")
        Reachability.assertAllUsed("IcsWriter.kt", "IcsWriter")
        Reachability.assertAllUsed("CalendarMonth.kt", "CalendarMonth")
        Reachability.assertAllUsed("DailyNames.kt", "DailyNames")
    }
}
