package com.xnotes.platform

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.AtomicFile
import com.xnotes.core.tasks.TaskEntry
import com.xnotes.core.tasks.TaskFlow
import com.xnotes.core.tasks.TaskNote
import com.xnotes.core.tasks.TaskProgress
import com.xnotes.core.tasks.TaskSource
import com.xnotes.core.text.TextFlow
import com.xnotes.format.FlowXml
import com.xnotes.format.ZipTail
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.ZipInputStream

/** Lists the granted tree on demand and reads only Markdown or a bundle's flow entry. */
internal class TaskFolderSource(private val resolver: ContentResolver, private val root: Uri) : TaskSource {
    override fun notes(): Sequence<TaskNote> = sequence {
        val dirs = ArrayDeque<String>()
        val visited = HashSet<String>()
        dirs.add(DocumentsContract.getTreeDocumentId(root))
        while (dirs.isNotEmpty()) {
            val parent = dirs.removeLast()
            if (!visited.add(parent)) continue
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(root, parent)
            val notes = runCatching {
                resolver.query(children, columns, null, null, null)?.use { rows ->
                    buildList {
                        while (rows.moveToNext()) {
                            val id = rows.getString(0) ?: continue
                            val name = rows.getString(1) ?: continue
                            if (name.startsWith('.')) continue
                            if (rows.getString(2) == Document.MIME_TYPE_DIR) {
                                dirs.addLast(id)
                            } else if (name.endsWith(".md", true) || name.endsWith(".xnote", true)) {
                                val uri = DocumentsContract.buildDocumentUriUsingTree(root, id)
                                add(TaskNote(uri.toString(), name, rows.getLong(3), rows.getLong(4)))
                            }
                        }
                    }
                }.orEmpty()
            }.getOrDefault(emptyList())
            yieldAll(notes)
        }
    }

    override fun read(note: TaskNote): String? = readTaskMarkdown(resolver, note.uri, note.name, note.size)

    private companion object {
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_SIZE,
        )
    }
}

private const val MAX_NOTE_BYTES = 2 * 1024 * 1024
private const val MAX_ARCHIVE_BYTES = 32L * 1024 * 1024

internal fun readTaskMarkdown(resolver: ContentResolver, source: String, name: String, size: Long = 0): String? =
    runCatching {
        val uri = Uri.parse(source)
        when {
            name.endsWith(".md", true) && size <= MAX_NOTE_BYTES ->
                resolver.openInputStream(uri)?.use { readTaskBytes(it)?.toString(Charsets.UTF_8)?.removePrefix("\uFEFF") }
            name.endsWith(".xnote", true) && size <= MAX_ARCHIVE_BYTES -> {
                val bytes = readTaskFlow(resolver, uri)
                when {
                    bytes == null -> null
                    bytes.isEmpty() -> ""
                    else -> TaskFlow.markdown(TextFlow().also { FlowXml.readInto(it, bytes) })
                }
            }
            else -> null
        }
    }.getOrNull()

private fun readTaskFlow(resolver: ContentResolver, uri: Uri): ByteArray? {
    val seekable = runCatching {
        resolver.openFileDescriptor(uri, "r")?.let { ParcelFileDescriptor.AutoCloseInputStream(it) }?.use { input ->
            val channel = input.channel
            val size = channel.size()
            if (size == 0L) return@use null // a provider can supply a pipe instead of a seekable file
            if (size > MAX_ARCHIVE_BYTES) return null
            ZipTail.readEntry(channel, FlowXml.ENTRY_NAME) { readTaskBytes(it) }
                ?: ZipTail.read(channel)?.takeUnless { zip -> zip.entries.any { it.name == FlowXml.ENTRY_NAME } }
                    ?.let { byteArrayOf() }
        }
    }.getOrNull()
    if (seekable != null) return seekable
    // Keep the sequential fallback cheap. Do not inflate the rest of a large attachment to find the flow.
    return resolver.openInputStream(uri)?.use { input ->
        ZipInputStream(input).use { zip ->
            var remaining = 4 * MAX_NOTE_BYTES
            val buffer = ByteArray(8192)
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == FlowXml.ENTRY_NAME) return readTaskBytes(zip)
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    remaining -= count
                    if (remaining < 0) return null
                }
                entry = zip.nextEntry
            }
            byteArrayOf()
        }
    }
}

private fun readTaskBytes(input: InputStream): ByteArray? {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return output.toByteArray()
        if (output.size() + count > MAX_NOTE_BYTES) return null
        output.write(buffer, 0, count)
    }
}

/** Keeps an app-private, bounded cache of task rows, keyed by URI, modified time and size. */
internal class TaskCache(context: Context) {
    private val folder = File(context.cacheDir, "task-index-v1")

    fun entries(source: TaskSource, note: TaskNote): List<TaskEntry> {
        if (note.modified <= 0) return source.read(note)?.let(TaskEntry::from).orEmpty()
        val file = File(folder, taskDigest("${note.uri}\n${note.modified}\n${note.size}"))
        synchronized(lock) {
            read(file)?.let { rows ->
                file.setLastModified(System.currentTimeMillis())
                return rows
            }
        }
        val markdown = source.read(note) ?: return emptyList()
        val tasks = TaskEntry.from(markdown)
        synchronized(lock) {
            runCatching {
                folder.mkdirs()
                store(file, tasks)
                trim()
            }
        }
        return tasks
    }

    private fun read(file: File): List<TaskEntry>? = runCatching {
        val rows = JSONArray(String(AtomicFile(file).readFully(), Charsets.UTF_8))
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            TaskEntry(row.getInt("line"), row.getInt("ordinal"), row.getString("title"), row.getBoolean("done"),
                row.optString("due").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
                TaskProgress(row.getInt("checked"), row.getInt("total")), row.optString("id").ifEmpty { null })
        }
    }.getOrNull()

    private fun store(file: File, tasks: List<TaskEntry>) {
        val rows = JSONArray()
        for (task in tasks) {
            rows.put(JSONObject().put("line", task.line).put("ordinal", task.ordinal).put("title", task.title)
                .put("done", task.checked).put("due", task.due?.toString()).put("checked", task.progress.done)
                .put("total", task.progress.total).put("id", task.id))
        }
        val bytes = rows.toString().toByteArray()
        if (bytes.size <= 256 * 1024) AtomicFile(file).writeTaskData(bytes)
    }

    private fun trim() {
        val files = folder.listFiles().orEmpty().sortedByDescending(File::lastModified)
        var bytes = 0L
        for ((index, file) in files.withIndex()) {
            bytes += file.length()
            if (index >= 256 || bytes > 8L * 1024 * 1024) file.delete()
        }
    }

    private companion object { val lock = Any() }
}

internal fun taskDigest(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

internal fun AtomicFile.writeTaskData(bytes: ByteArray) {
    val output = startWrite()
    try {
        output.write(bytes)
        finishWrite(output)
    } catch (error: Exception) {
        failWrite(output)
        throw error
    }
}
