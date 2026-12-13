package com.xnotes.core.tasks

import java.time.LocalDate

data class TaskNote(val uri: String, val name: String, val modified: Long, val size: Long = 0)

/** Supplies note metadata and plain Markdown to an on-demand scan. */
interface TaskSource {
    fun notes(): Sequence<TaskNote>
    fun read(note: TaskNote): String?
}

data class TaskEntry(
    val line: Int,
    val ordinal: Int,
    val title: String,
    val checked: Boolean,
    val due: LocalDate?,
    val progress: TaskProgress,
    val id: String?,
) {
    fun section(today: LocalDate): TaskSection = TaskSection.of(checked, due, today)

    companion object {
        fun from(markdown: String): List<TaskEntry> = TaskParser.parse(markdown).mapIndexed { ordinal, task ->
            TaskEntry(task.line, ordinal, task.text, task.checked, task.due, task.progress, task.id)
        }
    }
}
