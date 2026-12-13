package com.xnotes.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.tasks.TaskEntry
import com.xnotes.core.tasks.TaskFlow
import com.xnotes.core.tasks.TaskNote
import com.xnotes.core.tasks.TaskSection
import com.xnotes.core.text.TextFlow
import com.xnotes.core.text.WikiNote
import com.xnotes.platform.TaskCache
import com.xnotes.platform.TaskFolderSource
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

private data class NoteTasks(val note: TaskNote, val tasks: List<TaskEntry>)

@Composable
internal fun TasksPanel(editor: Editor) {
    val context = LocalContext.current
    val root = editor.browseRoot
    val uri = editor.shownUri
    val name = editor.shownName ?: editor.shownTitle
    val palette = LocalPalette.current
    var refresh by remember(root) { mutableIntStateOf(0) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = ZonedDateTime.now()
            today = now.toLocalDate()
            val midnight = today.plusDays(1).atStartOfDay(now.zone)
            delay(Duration.between(now, midnight).toMillis().coerceIn(1L, 60_000L))
        }
    }
    val notes by produceState<List<NoteTasks>?>(null, root, refresh) {
        value = null
        value = if (root == null) emptyList() else withContext(Dispatchers.IO) {
            val source = TaskFolderSource(context.contentResolver, Uri.parse(root))
            val cache = TaskCache(context)
            buildList {
                for (note in source.notes()) {
                    currentCoroutineContext().ensureActive()
                    val tasks = cache.entries(source, note)
                    if (tasks.isNotEmpty()) add(NoteTasks(note, tasks))
                }
            }
        }
    }
    val liveFlow = editor.taskDocumentFlow
    val version = editor.contentVersion
    val live = remember(liveFlow, version, uri, name) {
        uri?.let { NoteTasks(TaskNote(it, name, 0), TaskEntry.from(TaskFlow.markdown(liveFlow))) }
    }
    val grouped = remember(notes, live, today) {
        val all = notes.orEmpty().filterNot { live != null && editor.isSameDocument(it.note.uri, live.note.uri) } + listOfNotNull(live)
        val sorted = all.sortedWith(compareBy<NoteTasks, String>(String.CASE_INSENSITIVE_ORDER) { it.note.name })
        TaskSection.entries.associateWith { section ->
            sorted.mapNotNull { group ->
                val tasks = group.tasks.filter { it.section(today) == section }
                    .sortedWith(compareBy<TaskEntry> { it.due }.thenBy { it.line })
                group.copy(tasks = tasks).takeIf { tasks.isNotEmpty() }
            }
        }
    }
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tasks_title), Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall, color = palette.text.toComposeColor())
            if (root != null) TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.task_refresh)) }
        }
        if (notes == null && root != null) {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = palette.accent.toComposeColor())
            }
        }
        if (grouped.values.all { it.isEmpty() }) {
            if (notes != null || root == null) EmptyHint(stringResource(
                if (root == null) R.string.task_choose_folder else R.string.task_empty,
            ))
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((section, groups) in grouped) {
                if (groups.isEmpty()) continue
                item(section.name) {
                    Text(stringResource(section.label()), Modifier.fillMaxWidth()
                        .background(palette.selectionBackground.toComposeColor().copy(alpha = 0.25f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium, color = palette.accent.toComposeColor())
                }
                for (group in groups) {
                    item("note-${section.name}-${group.note.uri}") {
                        Text(group.note.name, Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp),
                            style = MaterialTheme.typography.labelSmall, color = palette.textDim.toComposeColor(),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    items(group.tasks, key = { "${section.name}-${group.note.uri}-${it.line}" }) { task ->
                        Row(
                            Modifier.fillMaxWidth().clickable { editor.openTask(group.note, task) }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(if (task.checked) XnotesIcons.check else XnotesIcons.checkboxItem, null,
                                tint = palette.accent.toComposeColor(), modifier = Modifier.size(16.dp).padding(top = 1.dp))
                            Column {
                                Text(task.title.ifBlank { stringResource(R.string.task_singular) }, maxLines = 3,
                                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                                    color = palette.text.toComposeColor())
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    task.due?.let {
                                        Text(taskDateLabel(it), style = MaterialTheme.typography.labelSmall,
                                            color = palette.textDim.toComposeColor())
                                    }
                                    if (task.progress.total > 0) Text(
                                        stringResource(R.string.task_progress, task.progress.done, task.progress.total),
                                        style = MaterialTheme.typography.labelSmall, color = palette.textDim.toComposeColor(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun TaskSection.label(): Int = when (this) {
    TaskSection.TODAY -> R.string.task_today
    TaskSection.UPCOMING -> R.string.task_upcoming
    TaskSection.OVERDUE -> R.string.task_overdue
    TaskSection.NO_DATE -> R.string.task_no_date
    TaskSection.DONE -> R.string.task_done
}

internal fun taskParagraphFor(flow: TextFlow, note: TaskNote, target: TaskEntry): Int? {
    val tasks = TaskEntry.from(TaskFlow.markdown(flow))
    val match = target.id?.let { id -> tasks.firstOrNull { it.id == id } }
    val exact = tasks.filter { it.title == target.title && it.due == target.due }
        .minByOrNull { kotlin.math.abs(it.ordinal - target.ordinal) }
    return (match ?: exact ?: if (note.name.endsWith(".md", true)) tasks.getOrNull(target.ordinal) else null)?.line
}

internal suspend fun taskWikiNote(resolver: android.content.ContentResolver, root: String, name: String): WikiNote? =
    withContext(Dispatchers.IO) {
        val notes = TaskFolderSource(resolver, Uri.parse(root)).notes()
        var match: TaskNote? = null
        for (note in notes) {
            currentCoroutineContext().ensureActive()
            if (!note.name.equals(name, true) && !note.name.substringBeforeLast('.').equals(name, true)) continue
            if (match != null) return@withContext null
            match = note
        }
        match?.let { WikiNote(name, it.uri) }
    }
