package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.canvas.TYPED_NOTE_GUTTER_DP
import com.xnotes.core.calendar.DailyNames
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Today button and the day arrows ask for a day here; [DailyNotesHost], composed once above
 * Home and every note, opens or makes that day's note. Requests are handled one after another, so
 * tapping Today twice finds the note the first tap made.
 */
internal object DailyNotes {
    private class Request(val date: LocalDate, val id: Long)

    private var latest by mutableStateOf<Request?>(null)
    private var counter by mutableLongStateOf(0L)

    /** Open the daily note of [date], making it when it does not exist. */
    fun open(date: LocalDate) {
        counter += 1
        latest = Request(date, counter)
    }

    fun today() = open(LocalDate.now())

    internal fun pending(): Pair<LocalDate, Long>? = latest?.let { it.date to it.id }

    internal fun claim(id: Long): Boolean {
        if (latest?.id != id) return false
        latest = null
        return true
    }
}

/** Draws nothing; watches [DailyNotes] and opens the note it is asked for through [onOpen]. */
@Composable
internal fun DailyNotesHost(editor: Editor, onOpen: (String) -> Unit) {
    LaunchedEffect(editor) {
        snapshotFlow { DailyNotes.pending() }.collect { request ->
            if (request == null || !DailyNotes.claim(request.second)) return@collect
            val root = editor.browseRoot
            if (root == null) {
                editor.say(editor.string(R.string.daily_no_folder))
                return@collect
            }
            val uri = withContext(Dispatchers.IO) { runCatching { DailyStore.openOrCreate(editor, root, request.first) }.getOrNull() }
            if (editor.browseRoot != root) return@collect
            if (uri == null) editor.say(editor.string(R.string.daily_failed)) else onOpen(uri)
        }
    }
}

/**
 * The strip under a daily note's title: the day, and arrows to the day before and after. Drawn only
 * for a note named like `2026-12-14.md`.
 */
@Composable
internal fun DailyDayBar(editor: Editor) {
    val name = editor.shownTitle
    val date = remember(name) { DailyNames.dateOf("$name.md") } ?: return
    val palette = LocalPalette.current
    val dim = palette.textDim.toComposeColor()
    val label = remember(date) { date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = TYPED_NOTE_GUTTER_DP.dp, vertical = 2.dp).testTag("daily-day-bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DayArrow(XnotesIcons.prev, stringResource(R.string.daily_previous_day), "daily-previous") { DailyNotes.open(date.minusDays(1)) }
        Text(label, Modifier.weight(1f), color = dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (date != LocalDate.now()) {
            Text(
                stringResource(R.string.daily_today),
                Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { DailyNotes.today() }
                    .padding(horizontal = 10.dp, vertical = 8.dp).testTag("daily-today-chip"),
                color = palette.accent.toComposeColor(), fontSize = 13.sp,
            )
        }
        if (editor.openIsMarkdown) DailyNoteHours(editor)
        DayArrow(XnotesIcons.next, stringResource(R.string.daily_next_day), "daily-next") { DailyNotes.open(date.plusDays(1)) }
    }
}

@Composable
private fun DayArrow(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, tag: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Icon(
        icon, description,
        Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(palette.panel.toComposeColor())
            .clickable(role = Role.Button, onClick = onClick).padding(9.dp).testTag(tag),
        tint = palette.text.toComposeColor(),
    )
}
