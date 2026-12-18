package com.xnotes.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.calendar.DailyHours
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Edits the hourly bounds without changing any note until Save is pressed. */
@Composable
internal fun DailyHoursDialog(
    title: String,
    initial: DailyHours,
    onDismiss: () -> Unit,
    onSave: (DailyHours) -> Unit,
    onClear: (() -> Unit)? = null,
) {
    var wake by remember(initial) { mutableIntStateOf(initial.wake) }
    var sleep by remember(initial) { mutableIntStateOf(initial.sleep) }
    SheetDialog(
        title = title,
        text = stringResource(R.string.daily_hours_explanation),
        onDismiss = onDismiss,
        foot = {
            if (onClear != null) SheetButton(stringResource(R.string.daily_hours_inherit), Modifier.fillMaxWidth(), onClick = onClear)
            ConfirmButtons(stringResource(R.string.save), onDismiss, enabled = wake != sleep) {
                onSave(DailyHours(wake, sleep))
            }
        },
    ) {
        HourChoice(stringResource(R.string.daily_wake), wake, "wake") { wake = it }
        HourChoice(stringResource(R.string.daily_sleep), sleep, "sleep") { sleep = it }
        if (wake == sleep) Text(stringResource(R.string.daily_hours_different), color = LocalPalette.current.danger.toComposeColor())
    }
}

@Composable
private fun HourChoice(label: String, hour: Int, field: String, change: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val palette = LocalPalette.current
    Column {
        Text(label, color = palette.textDim.toComposeColor(), fontSize = 13.sp)
        androidx.compose.foundation.layout.Box {
            SheetButton(DailyHours.hourLabel(hour), Modifier.fillMaxWidth().testTag("daily-hour-$field")) { expanded = true }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                for (h in 0..23) ChoiceMenuItem(h == hour, onClick = { change(h); expanded = false }) { fg ->
                    Text(DailyHours.hourLabel(h), Modifier.testTag("daily-hour-option-$h"), color = fg)
                }
            }
        }
    }
}

private class HoursTarget(
    val title: String,
    val initial: DailyHours,
    val save: (DailyHours) -> Unit,
    val clear: (() -> Unit)? = null,
)

/** Default, weekday and date overrides apply when a new daily note is created. */
@Composable
internal fun DailyHoursPreferences(settings: DailySettings) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    var revision by remember { mutableIntStateOf(0) }
    var target by remember { mutableStateOf<HoursTarget?>(null) }
    var day by remember { mutableStateOf(DayOfWeek.MONDAY) }
    var daysMenu by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val plan = remember(settings, revision) { settings.hoursPlan() }
    fun refresh() { revision++; target = null }
    fun dayLabel(d: DayOfWeek) = d.getDisplayName(TextStyle.FULL, Locale.getDefault())
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.daily_hours_title), color = palette.accent.toComposeColor(), fontSize = 13.sp)
        SheetButton(
            stringResource(R.string.daily_hours_default, plan.default.label()),
            Modifier.fillMaxWidth().testTag("daily-hours-default"),
        ) {
            target = HoursTarget(context.getString(R.string.daily_hours_default, plan.default.label()), plan.default, {
                settings.setDefaultHours(it); refresh()
            })
        }
        SheetButton(stringResource(if (expanded) R.string.daily_hours_hide_options else R.string.daily_hours_options), Modifier.fillMaxWidth()) {
            expanded = !expanded
        }
        if (expanded) {
            Text(stringResource(R.string.daily_hours_weekday), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
            androidx.compose.foundation.layout.Box {
                SheetButton(dayLabel(day), Modifier.fillMaxWidth()) { daysMenu = true }
                DropdownMenu(daysMenu, onDismissRequest = { daysMenu = false }) {
                    for (d in DayOfWeek.values()) ChoiceMenuItem(d == day, onClick = { day = d; daysMenu = false }) { fg ->
                        Text(dayLabel(d), color = fg)
                    }
                }
            }
            val hours = plan.weekdays[day]
            SheetButton(stringResource(R.string.daily_hours_edit, (hours ?: plan.default).label()), Modifier.fillMaxWidth()) {
                val selected = day
                target = HoursTarget(dayLabel(selected), hours ?: plan.default, {
                    settings.setWeekdayHours(selected, it); refresh()
                }, if (hours == null) null else { { settings.setWeekdayHours(selected, null); refresh() } })
            }
            SheetButton(stringResource(R.string.daily_hours_date), Modifier.fillMaxWidth()) {
                val today = LocalDate.now()
                DatePickerDialog(context, { _, year, month, date ->
                    val selected = LocalDate.of(year, month + 1, date)
                    target = HoursTarget(selected.toString(), plan.forDate(selected), {
                        settings.setDateHours(selected, it); refresh()
                    }, if (selected !in plan.dates) null else { { settings.setDateHours(selected, null); refresh() } })
                }, today.year, today.monthValue - 1, today.dayOfMonth).show()
            }
            for ((date, hoursForDate) in plan.dates.toSortedMap()) {
                SheetButton("$date · ${hoursForDate.label()}", Modifier.fillMaxWidth()) {
                    target = HoursTarget(date.toString(), hoursForDate, {
                        settings.setDateHours(date, it); refresh()
                    }, { settings.setDateHours(date, null); refresh() })
                }
            }
        }
    }
    val current = target
    if (current != null) DailyHoursDialog(current.title, current.initial, { target = null }, current.save, current.clear)
}

/** Edits the schedule in this note through the normal undo history. */
@Composable
internal fun DailyNoteHours(editor: Editor) {
    val doc = editor.state.document
    val hours = com.xnotes.core.calendar.DailyHoursFlow.current(doc.flow) ?: return
    var editing by remember(doc) { mutableStateOf(false) }
    ToolbarIcon(com.xnotes.ui.icons.XnotesIcons.clock, stringResource(R.string.daily_hours_title), enabled = !editor.readOnly) {
        editor.flowText.endSession()
        editing = true
    }
    if (editing) DailyHoursDialog(
        stringResource(R.string.daily_hours_title), hours, { editing = false }, { next ->
            if (editor.state.document === doc && !editor.readOnly) {
                editor.flowText.flushBurst()
                val command = com.xnotes.core.calendar.DailyHoursFlow.change(doc.flow, next)
                editor.flowText.commitEdit(command, null)
            }
            editing = false
        },
    )
}
