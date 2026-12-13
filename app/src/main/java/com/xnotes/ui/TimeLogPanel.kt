package com.xnotes.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.timelog.TimeEntry
import com.xnotes.core.timelog.TimeLog
import com.xnotes.platform.TimeLogStore
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay

/** A running timer per matter, the day's entries, and the sheet as Markdown for pasting into a note. */
@Composable
internal fun TimeLogPanel(editor: Editor) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val store = remember { TimeLogStore(context) }
    var log by remember { mutableStateOf(store.load()) }
    var entries by remember { mutableStateOf(log.entries) }
    var matter by remember { mutableStateOf("") }
    var what by remember { mutableStateOf("") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val running = entries.firstOrNull { it.end == null }

    LaunchedEffect(running?.id) {
        while (running != null) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    fun commit() {
        store.save(log)
        entries = log.entries.toList()
    }

    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DialogField(matter, { matter = it }, placeholder = stringResource(R.string.time_log_matter))
        DialogField(what, { what = it }, placeholder = stringResource(R.string.time_log_what))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (running == null) {
                TextButton(onClick = {
                    if (matter.isNotBlank()) { log.start(matter.trim(), what.trim(), System.currentTimeMillis()); commit() }
                }) { Text(stringResource(R.string.time_log_start)) }
            } else {
                TextButton(onClick = { log.stop(System.currentTimeMillis()); commit() }) { Text(stringResource(R.string.time_log_stop)) }
                Text(clock(running.durationMs(now)), color = palette.accent.toComposeColor(), style = MaterialTheme.typography.titleSmall)
            }
            TextButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("time sheet", log.toMarkdown(System.currentTimeMillis())))
                editor.say(context.getString(R.string.time_log_copied))
            }) { Text(stringResource(R.string.time_log_copy)) }
        }
        if (entries.isEmpty()) {
            Text(stringResource(R.string.time_log_empty), style = MaterialTheme.typography.bodySmall, color = palette.textDim.toComposeColor())
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(entries.asReversed(), key = { it.id }) { e -> EntryRow(e, log, now) }
        }
    }
}

@Composable
private fun EntryRow(e: TimeEntry, log: TimeLog, now: Long) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(e.matter, style = MaterialTheme.typography.titleSmall, color = palette.text.toComposeColor())
        val hours = "%.1f".format(log.billedHours(e.durationMs(now)))
        Text(
            listOf(e.description, stringResource(R.string.time_log_hours, hours)).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = palette.textDim.toComposeColor(),
        )
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
}
