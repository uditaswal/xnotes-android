package com.xnotes.platform

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.core.ooxml.DocxImageSource
import com.xnotes.core.ooxml.DocxPicture
import com.xnotes.core.ooxml.ImportKind
import com.xnotes.core.ooxml.ImportedNote
import com.xnotes.core.ooxml.OfficeDocx
import java.io.ByteArrayOutputStream
import java.io.File

/** A note the import made: where it is and what it was made from. */
internal class ImportedFile(val uri: Uri, val kind: ImportKind)

/**
 * Turns Word files, workbooks, tables, Markdown and pictures into notes in a folder. A Word file
 * becomes a typed note whose pictures sit in `attachments/`; a workbook becomes a spreadsheet note.
 * PDFs take the explorer's own import. Call off the UI thread.
 */
internal class OfficeImport(private val context: Context, private val files: OfficeFiles = OfficeFiles(context)) {
    private val resolver get() = context.contentResolver
    private val notes by lazy { MarkdownNoteStore(context, File(context.cacheDir, "office-import").apply { mkdirs() }) }

    fun displayName(uri: Uri): String = files.name(uri).orEmpty().ifBlank { uri.lastPathSegment.orEmpty().substringAfterLast('/') }

    fun kindOf(uri: Uri): ImportKind = ImportKind.of(displayName(uri), runCatching { resolver.getType(uri) }.getOrNull())

    /** Imports [source] under [parent] of [tree]; throws [OfficeVaultLocked] for a locked folder, other errors as they come. */
    fun import(source: Uri, tree: String, parent: String): ImportedFile {
        val name = displayName(source)
        val title = name.substringBeforeLast('.').ifBlank { "Untitled" }
        return when (val kind = kindOf(source)) {
            ImportKind.WORD -> ImportedFile(word(source, tree, parent, title, name), kind)
            ImportKind.SHEET -> ImportedFile(files.import(source, tree, parent), kind)
            ImportKind.MARKDOWN -> ImportedFile(markdown(source, tree, parent, title), kind)
            ImportKind.IMAGE -> ImportedFile(image(source, tree, parent, title), kind)
            ImportKind.PDF, ImportKind.UNSUPPORTED -> error("Not an Office import")
        }
    }

    /** A Word file as a typed note with its pictures beside it, marked as imported from Word. */
    fun word(source: Uri, tree: String, parent: String, title: String, sourceName: String): Uri {
        val content = files.read(source) { OfficeDocx.readDocument(it) }
        val note = files.create(tree, parent, title, OfficeFormat.MARKDOWN) {
            it.write(ImportedNote.markdown(ImportedNote.WORD, sourceName, content.markdown).toByteArray())
        }
        if (content.images.isEmpty()) return note
        val attached = mutableListOf<String>()
        try {
            var text = ImportedNote.markdown(ImportedNote.WORD, sourceName, content.markdown)
            for (image in content.images) {
                val path = checkNotNull(notes.attach(note.toString(), image.name, mimeOf(image.name)) { it.write(image.bytes) }) {
                    "Could not store a picture"
                }
                attached += path
                text = text.replace("](attachments/${image.name})", "]($path)")
            }
            files.saveText(note, text)
        } catch (failure: Throwable) {
            attached.forEach { notes.discardAttachment(note.toString(), it) }
            runCatching { DocumentsContract.deleteDocument(resolver, note) }
            throw failure
        }
        return note
    }

    /** A Markdown file copied as a typed note, text unchanged. */
    private fun markdown(source: Uri, tree: String, parent: String, title: String): Uri {
        val text = files.read(source) { input ->
            val data = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(data.size() + count <= 8 * 1024 * 1024) { "Markdown file is too large" }
                data.write(buffer, 0, count)
            }
            data.toByteArray()
        }
        return files.create(tree, parent, title, OfficeFormat.MARKDOWN) { it.write(text) }
    }

    /** A picture placed in a new typed note, linked from `attachments/`. */
    private fun image(source: Uri, tree: String, parent: String, title: String): Uri {
        val bytes = files.read(source) { input ->
            val data = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(data.size() + count <= 24 * 1024 * 1024) { "Picture is too large" }
                data.write(buffer, 0, count)
            }
            data.toByteArray()
        }
        val mime = resolver.getType(source)?.takeIf { it.startsWith("image/") } ?: mimeOf(displayName(source))
        val extension = displayName(source).substringAfterLast('.', "").ifBlank { "png" }
        val note = files.create(tree, parent, title, OfficeFormat.MARKDOWN) { it.write("![]()\n".toByteArray()) }
        try {
            val path = checkNotNull(notes.attach(note.toString(), "image.$extension", mime) { it.write(bytes) }) { "Could not store the picture" }
            files.saveText(note, "# $title\n\n![]($path)\n")
        } catch (failure: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, note) }
            throw failure
        }
        return note
    }

    /** Pictures a note links, found beside it, for writing the note as a Word file. */
    fun pictures(noteUri: String) = DocxImageSource { destination ->
        runCatching {
            val file = notes.relativeUri(noteUri, destination) ?: return@runCatching null
            val bytes = resolver.openInputStream(file)?.use { input ->
                val data = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (data.size() + count > 16 * 1024 * 1024) return@runCatching null
                    data.write(buffer, 0, count)
                }
                data.toByteArray()
            } ?: return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val type = when (bounds.outMimeType) {
                "image/jpeg" -> "jpeg"
                "image/gif" -> "gif"
                "image/png" -> "png"
                else -> return@runCatching null // Word cannot show other types without a conversion
            }
            DocxPicture(bytes, type, bounds.outWidth.coerceAtLeast(0), bounds.outHeight.coerceAtLeast(0))
        }.getOrNull()
    }

    private fun mimeOf(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        else -> "image/png"
    }
}
