package com.xnotes.ui

import com.xnotes.R
import com.xnotes.core.history.Command
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Every change to a note's PDF file on disk, in one place.
 *
 * Text edits, form values and the full-screen editor each write the PDF, and each write is an undo
 * step. Undo and redo run here on one thread, in the order history asks for them, under one lock
 * that every commit also holds. So two quick undos of steps from different tools cannot swap
 * order, and an undo still runs after the overlay that made its step has gone.
 *
 * Cutting a revision off and putting it back are file copies, never the whole PDF in memory, so a
 * large bundle can be undone too. A step that finds the file changed another way leaves it alone
 * and says so.
 */
internal object PdfFileWrites {
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "pdf-writes").apply { isDaemon = true } }
    private val dispatcher = thread.asCoroutineDispatcher()

    /** Held around every check-then-replace of a note's PDF. */
    val lock = Any()

    /** Queues [op] (true when it changed the PDF) behind every earlier step; then rereads the PDF, or tells the user it could not apply. Main thread. */
    fun step(editor: Editor, file: File, after: () -> Unit, op: () -> Boolean) {
        editor.autosaveScope.launch {
            val done = withContext(dispatcher) { runCatching { synchronized(lock) { op() } }.getOrDefault(false) }
            if (editor.state.document.pdfFile != file) return@launch
            if (done) editor.pdfReplaced() else editor.message = editor.appContext.getString(R.string.pdf_undo_not_applied)
            after()
        }
    }

    /** Puts [bytes] in place of [file] through a staged copy beside it. Call under [lock]. */
    fun replace(file: File, bytes: ByteArray): Boolean = stage(file) { it.writeBytes(bytes) }

    /** Cuts [file] back to its first [length] bytes, if it is [expected] bytes long now. Call under [lock]. */
    fun cut(file: File, length: Long, expected: Long): Boolean {
        if (file.length() != expected || length > expected || length <= 0) return false
        return stage(file) { staged -> copyPrefix(file, staged, length) }
    }

    /** Appends [revision] to [file], if it is [expected] bytes long now. Call under [lock]. */
    fun append(file: File, revision: ByteArray, expected: Long): Boolean {
        if (file.length() != expected) return false
        return stage(file) { staged ->
            copyPrefix(file, staged, expected)
            FileOutputStream(staged, true).use { it.write(revision) }
        }
    }

    /** Puts [from]'s bytes in place of [file], if it is [expected] bytes long now. Call under [lock]. */
    fun restore(file: File, from: File, expected: Long): Boolean {
        if (file.length() != expected || !from.isFile) return false
        return stage(file) { staged -> copyPrefix(from, staged, from.length()) }
    }

    /** Whether [bytes] begin with [file]'s bytes, checked at its start and its end. */
    fun startsTheSame(file: File, bytes: ByteArray): Boolean = RandomAccessFile(file, "r").use { f ->
        val length = f.length()
        if (bytes.size < length) return@use false
        val window = minOf(length, CHECK_WINDOW.toLong()).toInt()
        val buf = ByteArray(window)
        f.seek(0)
        f.readFully(buf)
        if (!(0 until window).all { buf[it] == bytes[it] }) return@use false
        val from = length - window
        f.seek(from)
        f.readFully(buf)
        (0 until window).all { buf[it] == bytes[(from + it).toInt()] }
    }

    /**
     * The undo step of a PDF about to be written whole as [bytes]: copies of both versions, kept in
     * the editor's private scratch (not the cache, since a protected PDF is plain here), which is
     * emptied at the next start. Call under [lock], before the write.
     */
    fun rewriteStep(editor: Editor, file: File, bytes: ByteArray, swap: (File, () -> Boolean) -> Unit): PdfRewriteStep {
        val dir = editor.pdfStepDir
        val was = File.createTempFile("pdf-before-", ".pdf", dir)
        try {
            file.copyTo(was, overwrite = true)
            val now = File.createTempFile("pdf-after-", ".pdf", dir)
            try {
                now.writeBytes(bytes)
                return PdfRewriteStep(file, was, now, swap)
            } catch (e: IOException) {
                now.delete()
                throw e
            }
        } catch (e: IOException) {
            was.delete()
            throw e
        }
    }

    private inline fun stage(file: File, fill: (File) -> Unit): Boolean {
        val staged = File(file.parentFile, file.name + ".edit")
        val ok = try {
            fill(staged)
            staged.renameTo(file)
        } catch (e: IOException) {
            false
        }
        if (!ok) staged.delete()
        return ok
    }

    private fun copyPrefix(from: File, to: File, length: Long) {
        FileInputStream(from).channel.use { src ->
            FileOutputStream(to).channel.use { dst -> transfer(src, dst, length) }
        }
    }

    private fun transfer(src: FileChannel, dst: FileChannel, length: Long) {
        var at = 0L
        while (at < length) {
            val n = src.transferTo(at, length - at, dst)
            if (n <= 0) throw IOException("short copy")
            at += n
        }
    }

    /** How much of the start and the end of the PDF is compared before a write is stored as an appended revision. */
    const val CHECK_WINDOW = 64 * 1024
}

/** A change that wrote the whole PDF, undone and redone from copies of both versions through [swap]. */
internal class PdfRewriteStep(
    private val file: File,
    private val was: File,
    private val now: File,
    private val swap: (File, () -> Boolean) -> Unit,
) : Command {
    private var applied = true

    override fun undo() {
        if (!applied) return
        applied = false
        swap(file) { restoreBefore(now.length()) }
    }

    /** Restore a provisional rewrite before it becomes an undo step. Call under the PDF write lock. */
    fun restoreBefore(expected: Long): Boolean = PdfFileWrites.restore(file, was, expected)

    /** The edit was never handed to history, so neither version needs to be retained. */
    fun discard() {
        was.delete()
        now.delete()
    }

    override fun redo() {
        if (applied) return
        applied = true
        swap(file) { PdfFileWrites.restore(file, now, was.length()) }
    }
}
