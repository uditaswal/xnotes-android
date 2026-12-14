package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.calendar.CalendarEntry
import com.xnotes.core.calendar.CalendarKind
import com.xnotes.core.calendar.CalendarMonth
import com.xnotes.core.calendar.DateGather
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.launch

/** Whether the calendar is showing; the tool tray's Calendar cell sets it. */
internal object DailyCalendar {
    var open by mutableStateOf(false)
    fun show() { open = true }
}

/** The calendar sheet, composed once above Home and the editor; draws nothing while it is closed. */
@Composable
internal fun CalendarHost(editor: Editor, onOpen: (String) -> Unit) {
    if (DailyCalendar.open) CalendarSheet(editor, onOpen) { DailyCalendar.open = false }
}

private enum class CalendarView { MONTH, AGENDA }

@Composable
private fun CalendarSheet(editor: Editor, onOpen: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalPalette.current
    val root = editor.browseRoot
    val entries by produceState<List<CalendarEntry>?>(null, root) {
        value = if (root == null) emptyList() else runCatching { CalendarScan.scan(editor, root) }.getOrDefault(emptyList())
    }
    val today = remember { LocalDate.now() }
    var view by remember { mutableStateOf(CalendarView.MONTH) }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var selected by remember { mutableStateOf(today) }
    var remind by remember { mutableStateOf(false) }
    val loaded = entries
    val byDay = remember(loaded) { loaded?.let { DateGather.byDay(it) }.orEmpty() }
    val upcoming = remember(loaded) { loaded?.let { DateGather.upcoming(it, today) }.orEmpty() }

    fun openEntry(entry: CalendarEntry) { onClose(); onOpen(entry.noteUri) }
    fun export(items: List<CalendarEntry>) {
        scope.launch {
            if (!exportCalendar(context, items, remind)) editor.say(editor.string(R.string.calendar_export_failed))
        }
    }

    SheetDialog(
        title = stringResource(R.string.calendar_title),
        onDismiss = onClose,
        width = 420.dp,
        action = {
            ViewChip(R.string.calendar_month, view == CalendarView.MONTH, "calendar-view-month") { view = CalendarView.MONTH }
            ViewChip(R.string.calendar_agenda, view == CalendarView.AGENDA, "calendar-view-agenda") { view = CalendarView.AGENDA }
        },
        foot = {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Checkbox) { remind = !remind }
                    .padding(horizontal = 6.dp, vertical = 6.dp).testTag("calendar-remind"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(20.dp).clip(RoundedCornerShape(6.dp))
                        .background(if (remind) palette.accent.toComposeColor() else Color.Transparent)
                        .border(1.dp, if (remind) palette.accent.toComposeColor() else palette.border.toComposeColor(), RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (remind) Icon(XnotesIcons.check, null, Modifier.size(14.dp), tint = palette.onAccent.toComposeColor())
                }
                Text(stringResource(R.string.calendar_remind), color = palette.text.toComposeColor(), fontSize = 14.sp)
            }
            SheetButton(
                stringResource(R.string.calendar_export_all), Modifier.fillMaxWidth().testTag("calendar-export-all"),
                enabled = upcoming.isNotEmpty(),
            ) { export(upcoming) }
        },
    ) {
        when {
            root == null -> Hint(stringResource(R.string.daily_no_folder))
            loaded == null -> Hint(stringResource(R.string.calendar_loading))
            view == CalendarView.MONTH -> MonthView(
                month = month, today = today, selected = selected, byDay = byDay,
                onMonth = { month = it },
                onSelect = { selected = it; month = YearMonth.from(it) },
                onOpen = ::openEntry, onExport = { export(listOf(it)) },
                onOpenDaily = { onClose(); DailyNotes.open(selected) },
            )
            else -> AgendaView(upcoming, today, ::openEntry) { export(listOf(it)) }
        }
    }
}

@Composable
private fun ViewChip(label: Int, on: Boolean, tag: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Text(
        stringResource(label),
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (on) palette.selectionBackground.toComposeColor() else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp).testTag(tag),
        color = if (on) palette.selectionForeground.toComposeColor() else palette.textDim.toComposeColor(),
        fontSize = 13.sp,
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, Modifier.padding(horizontal = 10.dp, vertical = 12.dp), color = LocalPalette.current.textDim.toComposeColor(), fontSize = 14.sp)
}

@Composable
private fun MonthView(
    month: YearMonth,
    today: LocalDate,
    selected: LocalDate,
    byDay: Map<LocalDate, List<CalendarEntry>>,
    onMonth: (YearMonth) -> Unit,
    onSelect: (LocalDate) -> Unit,
    onOpen: (CalendarEntry) -> Unit,
    onExport: (CalendarEntry) -> Unit,
    onOpenDaily: () -> Unit,
) {
    val palette = LocalPalette.current
    val firstDay = remember { WeekFields.of(Locale.getDefault()).firstDayOfWeek }
    val weeks = remember(month) { CalendarMonth.weeks(month, firstDay) }
    val title = remember(month) { month.format(DateTimeFormatter.ofPattern("LLLL yyyy")) }
    Column(Modifier.fillMaxWidth().testTag("calendar-month"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MonthArrow(XnotesIcons.prev, stringResource(R.string.calendar_previous_month), "calendar-previous") { onMonth(month.minusMonths(1)) }
            Text(
                title, Modifier.weight(1f), textAlign = TextAlign.Center, color = palette.text.toComposeColor(),
                fontSize = 15.sp, fontWeight = FontWeight.Medium,
            )
            MonthArrow(XnotesIcons.next, stringResource(R.string.calendar_next_month), "calendar-next") { onMonth(month.plusMonths(1)) }
        }
        Row(Modifier.fillMaxWidth()) {
            for (d in CalendarMonth.weekdays(firstDay)) {
                Text(
                    d.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f), textAlign = TextAlign.Center,
                    color = palette.textDim.toComposeColor(), fontSize = 11.sp,
                )
            }
        }
        for (week in weeks) {
            Row(Modifier.fillMaxWidth()) {
                for (date in week) {
                    DayCell(
                        date, Modifier.weight(1f), inMonth = YearMonth.from(date) == month, isToday = date == today,
                        isSelected = date == selected, entries = byDay[date].orEmpty(),
                    ) { onSelect(date) }
                }
            }
        }
        val day = byDay[selected].orEmpty()
        Text(
            selected.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
            Modifier.padding(start = 10.dp, top = 10.dp, bottom = 2.dp),
            color = palette.textDim.toComposeColor(), fontSize = 12.sp,
        )
        Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()).testTag("calendar-day-list")) {
            if (day.none { it.kind == CalendarKind.DAILY }) {
                EntryRow(
                    XnotesIcons.plus, stringResource(R.string.calendar_make_daily), null, null, "calendar-make-daily",
                    onClick = onOpenDaily, onExport = null,
                )
            }
            for (entry in day) {
                EntryRow(
                    kindIcon(entry.kind), entry.title, entry.noteName.takeIf { entry.kind != CalendarKind.DAILY },
                    entry.time?.toString(), "calendar-entry", done = entry.done, onClick = { onOpen(entry) },
                    onExport = if (entry.kind == CalendarKind.DAILY) null else ({ onExport(entry) }),
                )
            }
            if (day.isEmpty()) Hint(stringResource(R.string.calendar_nothing))
        }
    }
}

@Composable
private fun AgendaView(
    upcoming: List<CalendarEntry>,
    today: LocalDate,
    onOpen: (CalendarEntry) -> Unit,
    onExport: (CalendarEntry) -> Unit,
) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()).testTag("calendar-agenda")) {
        if (upcoming.isEmpty()) Hint(stringResource(R.string.calendar_none_upcoming))
        var last: LocalDate? = null
        for (entry in upcoming) {
            if (entry.date != last) {
                last = entry.date
                val label = if (entry.date == today) stringResource(R.string.daily_today)
                else entry.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
                Text(
                    label, Modifier.padding(start = 10.dp, top = 10.dp, bottom = 2.dp),
                    color = palette.textDim.toComposeColor(), fontSize = 12.sp,
                )
            }
            EntryRow(
                kindIcon(entry.kind), entry.title, entry.noteName, entry.time?.toString(), "calendar-entry",
                done = entry.done, onClick = { onOpen(entry) }, onExport = { onExport(entry) },
            )
        }
    }
}

@Composable
private fun MonthArrow(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, tag: String, onClick: () -> Unit) {
    Icon(
        icon, description,
        Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(9.dp).testTag(tag),
        tint = LocalPalette.current.text.toComposeColor(),
    )
}

@Composable
private fun DayCell(
    date: LocalDate,
    modifier: Modifier,
    inMonth: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    entries: List<CalendarEntry>,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    val ink = when {
        isSelected -> palette.selectionForeground
        inMonth -> palette.text
        else -> palette.disabled
    }.toComposeColor()
    Column(
        modifier.padding(1.dp).heightIn(min = 48.dp)
            .clip(shape)
            .background(if (isSelected) palette.selectionBackground.toComposeColor() else Color.Transparent)
            .then(if (isToday && !isSelected) Modifier.border(1.dp, palette.accent.toComposeColor(), shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick).testTag("calendar-day-$date"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(date.dayOfMonth.toString(), color = ink, fontSize = 14.sp, fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal)
        Row(Modifier.height(8.dp).padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (kind in CalendarKind.entries) {
                if (entries.any { it.kind == kind }) {
                    val dot = when (kind) {
                        CalendarKind.DAILY -> palette.accent
                        CalendarKind.TASK -> palette.text
                        CalendarKind.PROPERTY -> palette.textDim
                    }.toComposeColor()
                    Box(Modifier.size(5.dp).background(dot, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun EntryRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    note: String?,
    time: String?,
    tag: String,
    done: Boolean = false,
    onClick: () -> Unit,
    onExport: (() -> Unit)?,
) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(start = 10.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = palette.textDim.toComposeColor())
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                listOfNotNull(time, title).joinToString("  "), color = palette.text.toComposeColor(), fontSize = 15.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (done) TextDecoration.LineThrough else null,
            )
            if (note != null) Text(note, color = palette.textDim.toComposeColor(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onExport != null) {
            Icon(
                XnotesIcons.share, stringResource(R.string.calendar_add),
                Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onExport).padding(12.dp).testTag("calendar-add"),
                tint = palette.textDim.toComposeColor(),
            )
        }
    }
}

private fun kindIcon(kind: CalendarKind) = when (kind) {
    CalendarKind.DAILY -> XnotesIcons.markdownFile
    CalendarKind.TASK -> XnotesIcons.checkboxItem
    CalendarKind.PROPERTY -> XnotesIcons.calendar
}
