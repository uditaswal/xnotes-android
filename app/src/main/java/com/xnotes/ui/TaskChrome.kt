package com.xnotes.ui

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.tasks.TaskEntry
import com.xnotes.core.tasks.TaskFlow
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.Paragraph
import com.xnotes.core.tools.Tool
import com.xnotes.platform.TaskReminder
import com.xnotes.platform.TaskReminders
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import kotlin.math.roundToInt

internal fun taskDateLabel(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))

/** Inline actions beside the visible task paragraphs in text mode. */
@Composable
internal fun TaskChrome(editor: Editor) {
    val flow = editor.taskDocumentFlow
    val version = editor.contentVersion
    editor.flowSelTick
    editor.tableChromeTick
    val paragraph = editor.taskDateParagraph
    if (paragraph != null) {
        val live = flow.paragraphs.any { it === paragraph }
        if (live && !editor.readOnly) androidx.compose.runtime.key(paragraph) { TaskDateDialog(editor, paragraph) }
        else androidx.compose.runtime.SideEffect { editor.taskDateParagraph = null }
    }
    if (editor.tool != Tool.TEXT || editor.readOnly || editor.boxBar || editor.editingField != null) return
    val rows = remember(flow, version) { TaskEntry.from(TaskFlow.markdown(flow)).associateBy { it.line } }
    if (rows.isEmpty()) return
    val selected = if (editor.flowText.active) editor.flowText.selection.end.para else -1
    val viewport = editor.viewportSize()
    val density = LocalDensity.current
    val gap = with(density) { 6.dp.toPx() }
    val halfChip = with(density) { 12.dp.toPx() }
    val dateWidth = with(density) { 96.dp.toPx() }
    val progressWidth = with(density) { 42.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
        for (index in editor.visibleTaskLines()) {
            val task = rows[index] ?: continue
            val para = flow.paragraphs.getOrNull(index) ?: continue
            val hasProgress = task.progress.total > 0
            val showDate = task.due != null || index == selected
            if (!hasProgress && !showDate) continue
            val token = if (task.due != null) TaskFlow.dueSpan(para) else null
            val start = token?.let { editor.taskLineAnchor(index, it.first) }
            val end = token?.let { editor.taskLineAnchor(index, it.last + 1) }
            val dateLabel = task.due?.let(::taskDateLabel) ?: stringResource(R.string.task_due_date)
            val description = task.due?.let { stringResource(R.string.task_due_date_value, dateLabel) }
            val inToken = index == selected && token != null && editor.flowText.selection.end.offset in token
            val onDate = start != null && end != null && start.top == end.top && start.left >= 0 &&
                end.left <= viewport.x && start.top >= 0 && start.bottom <= viewport.y && end.left - start.left >= progressWidth
            if (onDate && !inToken && start != null && end != null) {
                val top = ((start.top + start.bottom) / 2 - halfChip).roundToInt()
                val maxWidth = with(density) { (end.left - start.left).toFloat().toDp() }
                Box(Modifier.offset { IntOffset(start.left.roundToInt(), top) }.widthIn(max = maxWidth)) {
                    TaskPill(dateLabel, description, minWidth = maxWidth) { editor.taskDateParagraph = para }
                }
            }
            val anchor = editor.taskLineAnchor(index, para.length) ?: continue
            val x = (anchor.right + gap).roundToInt()
            val y = ((anchor.top + anchor.bottom) / 2 - halfChip).roundToInt()
            if (x < 0 || y < 0 || y + 2 * halfChip > viewport.y) continue
            val dateFits = showDate && !onDate && x + dateWidth < viewport.x
            val progressFits = hasProgress && x + (if (dateFits) dateWidth else 0f) + progressWidth < viewport.x
            if (!dateFits && !progressFits) continue
            Row(
                Modifier.offset { IntOffset(x, y) },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dateFits) TaskPill(dateLabel, description) {
                    editor.taskDateParagraph = para
                }
                if (progressFits) TaskPill(
                    stringResource(R.string.task_progress, task.progress.done, task.progress.total),
                    description = stringResource(R.string.task_progress_description, task.progress.done, task.progress.total),
                )
            }
        }
    }
}

@Composable
private fun TaskPill(
    label: String,
    description: String? = null,
    minWidth: Dp = 0.dp,
    onClick: (() -> Unit)? = null,
) {
    val palette = LocalPalette.current
    Text(
        label,
        Modifier.widthIn(min = minWidth).clip(RoundedCornerShape(12.dp)).background(palette.panel.toComposeColor())
            .then(if (description == null) Modifier else Modifier.semantics { contentDescription = description })
            .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = if (onClick == null) palette.textDim.toComposeColor() else palette.accent.toComposeColor(),
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskDateDialog(editor: Editor, para: Paragraph) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val flow = editor.taskDocumentFlow
    val name = editor.shownName.orEmpty()
    val uri = editor.shownUri?.takeIf {
        editor.autosaves(it) && (name.endsWith(".md", true) || name.endsWith(".xnote", true))
    }
    val reminders = remember(context) { TaskReminders(context.applicationContext) }
    val id = TaskFlow.taskId(para)
    val saved by produceState<Pair<Boolean, TaskReminder?>>(false to null, uri, id) {
        val found = if (uri == null || id == null) null else withContext(Dispatchers.IO) { reminders.find(uri, id) }
        value = true to found
    }
    val (ready, existing) = saved
    var feedback by remember { mutableStateOf<Int?>(null) }
    var reminderEdited by remember(para) { mutableStateOf(false) }
    var time by remember(para) { mutableStateOf<LocalTime?>(null) }
    val currentTime = if (reminderEdited) time else existing?.time
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = TaskFlow.due(para)?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
    )
    val date = picker.selectedDateMillis?.let { Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate() }

    fun close() {
        editor.taskDateParagraph = null
        editor.flowReshowIme()
    }

    fun apply(due: LocalDate?, schedule: Boolean) {
        val index = flow.paragraphs.indexOfFirst { it === para }
        if (index < 0 || editor.taskDocumentFlow !== flow || editor.readOnly || editor.flowText.surface.flow !== flow) {
            close()
            return
        }
        val alarmTime = currentTime?.takeIf { schedule && due != null && uri != null && !para.checked }
        val newId = if (alarmTime != null && id == null) UUID.randomUUID().toString() else null
        val alarmId = id ?: newId
        val target = if (uri != null && due != null && alarmTime != null && alarmId != null)
            TaskReminder(uri, name, alarmId, due, alarmTime) else null
        val old = existing
        if (target != null && target != old && target.atMillis() <= System.currentTimeMillis()) {
            feedback = R.string.task_reminder_past
            return
        }
        editor.flowText.flushBurst()
        val edit = TaskFlow.setDetails(flow, index, due, newId)
        val caret = editor.flowText.selection.end.takeIf { editor.flowText.active && it.para == index }
            ?.let { FlowPos(index, it.offset.coerceAtMost(para.length)) }
        editor.flowText.commitEdit(edit, caret)
        if (target != old) {
            editor.flushAutosave()
            // Use the editor scope for the write so closing this dialog cannot cancel it.
            editor.updateTaskReminder(reminders, old, target)
        }
        close()
    }

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted || !reminders.allowed()) {
            feedback = R.string.task_reminder_permission
        } else apply(date, schedule = true)
    }

    DatePickerDialog(
        onDismissRequest = ::close,
        colors = DatePickerDefaults.colors(containerColor = palette.panel.toComposeColor()),
        confirmButton = {
            TextButton(enabled = date != null && ready, onClick = {
                if (currentTime == null || reminders.allowed()) apply(date, schedule = true)
                else if (Build.VERSION.SDK_INT >= 33 &&
                    androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else feedback = R.string.task_reminder_permission
            }) { Text(stringResource(R.string.task_save_date)) }
        },
        dismissButton = {
            Row {
                if (TaskFlow.due(para) != null) TextButton(enabled = ready, onClick = { apply(null, schedule = false) }) {
                    Text(stringResource(R.string.task_clear_date))
                }
                TextButton(onClick = ::close) { Text(stringResource(R.string.task_cancel)) }
            }
        },
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            DatePicker(
                state = picker,
                colors = DatePickerDefaults.colors(
                    containerColor = palette.panel.toComposeColor(),
                    selectedDayContainerColor = palette.accent.toComposeColor(),
                    selectedDayContentColor = palette.panel.toComposeColor(),
                ),
            )
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (uri != null && !para.checked) {
                    TextButton(enabled = date != null && ready, onClick = {
                        val initial = currentTime ?: LocalTime.of(9, 0)
                        TimePickerDialog(context, { _, hour, minute ->
                            feedback = null
                        time = LocalTime.of(hour, minute)
                            reminderEdited = true
                        }, initial.hour, initial.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
                    }) {
                        val timeLabel = currentTime?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                        Text(if (timeLabel == null) stringResource(R.string.task_reminder)
                        else stringResource(R.string.task_reminder_time, timeLabel))
                    }
                    if (currentTime != null) TextButton(onClick = { reminderEdited = true; time = null }) {
                        Text(stringResource(R.string.task_remove_reminder))
                    }
                }
            }
            feedback?.let {
                Text(stringResource(it), Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    color = palette.text.toComposeColor(), style = MaterialTheme.typography.bodySmall)
            }
            if (para.indent < Paragraph.MAX_INDENT) TextButton(
                modifier = Modifier.padding(horizontal = 12.dp),
                onClick = {
                    val index = flow.paragraphs.indexOfFirst { it === para }
                    if (editor.taskDocumentFlow === flow && editor.flowText.surface.flow === flow && !editor.readOnly) {
                        editor.flowText.flushBurst()
                        TaskFlow.addChild(flow, index)?.let { (command, caret) ->
                            if (!editor.flowText.active) editor.flowText.startSession(FlowRange.caret(FlowPos(index, 0)))
                            editor.flowText.commitEdit(command, caret)
                        }
                    }
                    close()
                },
            ) { Text(stringResource(R.string.task_add_subtask)) }
        }
    }
}
