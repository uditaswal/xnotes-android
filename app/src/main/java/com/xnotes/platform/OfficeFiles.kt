package com.xnotes.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.xnotes.core.crypt.Vault
import com.xnotes.core.ooxml.DocxImageSource
import com.xnotes.core.ooxml.OfficeCsv
import com.xnotes.core.ooxml.OfficeDocx
import com.xnotes.core.ooxml.OfficeXlsx
import com.xnotes.core.sheet.SheetBook
import com.xnotes.core.sheet.SheetJson
import com.xnotes.core.util.copyOver
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream

internal enum class OfficeFormat(val extension: String, val mime: String) {
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    CSV("csv", "text/csv"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    SHEET("xsheet", "application/octet-stream"),
    MARKDOWN("md", "text/markdown"),
    PDF("pdf", "application/pdf");

    companion object {
        val imports = arrayOf(XLSX.mime, CSV.mime, "text/comma-separated-values", DOCX.mime, SHEET.mime)
        fun fromName(name: String) = entries.firstOrNull { name.endsWith(".${it.extension}", ignoreCase = true) }
    }
}

internal class OfficeVaultLocked : IllegalStateException()

/** SAF reads and staged writes for workbook notes and Office interchange. Call off the UI thread. */
internal class OfficeFiles(private val context: Context) {
    private val resolver get() = context.contentResolver

    fun name(uri: Uri): String? = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }

    fun readSheet(uri: Uri): Pair<SheetBook, Boolean> =
        readWithProtection(uri) { input, sealed -> SheetJson.read(text(input)) to sealed }

    fun saveSheet(uri: Uri, book: SheetBook, sealed: Boolean) = VaultFiles.withFolderPolicy {
        val vault = if (sealed || VaultFiles.isLocked(context, uri.toString())) {
            VaultSession.get(VaultFiles.treeOf(uri)) ?: throw OfficeVaultLocked()
        } else null
        staged(uri, preserveOriginal = true) { out -> writePlainOrSealed(out, vault) { it.write(SheetJson.write(book).toByteArray()) } }
        NoteSearchIndexer.saved(context, uri.toString())
    }

    fun import(uri: Uri, tree: String, parent: String): Uri {
        val filename = name(uri).orEmpty().ifBlank { uri.lastPathSegment.orEmpty().substringAfterLast('/') }
        val format = OfficeFormat.fromName(filename) ?: OfficeFormat.entries.firstOrNull { it.mime == resolver.getType(uri) &&
            it != OfficeFormat.SHEET && it != OfficeFormat.MARKDOWN && it != OfficeFormat.PDF }
            ?: error("Unrecognized Office file")
        val title = filename.substringBeforeLast('.').ifBlank { "Untitled" }
        return when (format) {
            OfficeFormat.XLSX, OfficeFormat.CSV, OfficeFormat.SHEET -> {
                val book = read(uri) { input ->
                    when (format) {
                        OfficeFormat.XLSX -> OfficeXlsx.read(input)
                        // Excel writes ANSI or UTF-16 CSV as often as UTF-8: decode by what the bytes say.
                        OfficeFormat.CSV -> OfficeCsv.read(com.xnotes.core.util.TextDecoding.decode(input.readBytes()).reader())
                        else -> SheetJson.read(text(input))
                    }
                }
                createSheet(tree, parent, title, book)
            }
            OfficeFormat.DOCX -> OfficeImport(context, this).word(uri, tree, parent, title, filename)
            OfficeFormat.MARKDOWN, OfficeFormat.PDF -> error("Not an Office import")
        }
    }

    fun createSheet(tree: String, parent: String, name: String, book: SheetBook = SheetBook()): Uri =
        create(tree, parent, name, OfficeFormat.SHEET) { it.write(SheetJson.write(book).toByteArray()) }

    fun exportSheet(uri: Uri, book: SheetBook, index: Int, format: OfficeFormat) = staged(uri) { out ->
        when (format) {
            OfficeFormat.XLSX -> OfficeXlsx.write(book, out)
            OfficeFormat.CSV -> OfficeCsv.write(book, index, out.writer(Charsets.UTF_8))
            else -> error("Not a spreadsheet export")
        }
    }

    fun exportSheetPdf(destination: Uri, book: SheetBook) = staged(destination) { SheetPdf.write(book, it) }

    fun createSheetPdf(tree: String, parent: String, name: String, book: SheetBook): Uri =
        create(tree, parent, name, OfficeFormat.PDF) { SheetPdf.write(book, it) }

    fun exportWord(source: Uri, destination: Uri) {
        val markdown = read(source, ::text)
        staged(destination) { OfficeDocx.write(markdown, it) }
    }

    /** Writes [markdown], the text of an open note, as a Word file; [images] finds the pictures it links. */
    fun exportWordText(markdown: String, destination: Uri, images: DocxImageSource) =
        staged(destination) { OfficeDocx.write(markdown, it, images) }

    /** Replaces the text of the note at [uri], sealed again when it is locked. */
    fun saveText(uri: Uri, text: String, protect: Boolean = false) = VaultFiles.withFolderPolicy {
        val vault = if (protect || VaultFiles.isLocked(context, uri.toString())) VaultSession.get(VaultFiles.treeOf(uri)) ?: throw OfficeVaultLocked() else null
        staged(uri, preserveOriginal = true) { out -> writePlainOrSealed(out, vault) { it.write(text.toByteArray()) } }
        NoteSearchIndexer.saved(context, uri.toString())
    }

    /** Creates a file under [parent] in [tree] named [raw] (made unique) and fills it; its uri. */
    internal fun create(tree: String, parent: String, raw: String, format: OfficeFormat, write: (OutputStream) -> Unit): Uri = VaultFiles.withFolderPolicy {
        val treeUri = Uri.parse(tree)
        val ext = ".${format.extension}"
        val base = raw.trim().let { if (it.endsWith(ext, true)) it.dropLast(ext.length) else it }
            .map { if (it in "/\\\u0000") '_' else it }.joinToString("").trim('.').trim().take(120).ifBlank { "Untitled" }
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parent)
        val column = DocumentsContract.Document.COLUMN_DISPLAY_NAME
        val taken = mutableSetOf<String>()
        resolver.query(children, arrayOf(column), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) cursor.getString(0)?.let { taken.add(it.lowercase()) }
        }
        var name = base + ext
        var index = 1
        while (name.lowercase() in taken) name = "${base}_${index++}$ext"
        if (format == OfficeFormat.PDF && !VaultFiles.allowsPlainPdf(context, tree, parent)) throw OfficeVaultLocked()
        val vault = if (format != OfficeFormat.PDF && VaultFiles.folderOrAncestorLocked(context, tree, parent)) VaultSession.get(tree) ?: throw OfficeVaultLocked() else null
        val directory = DocumentsContract.buildDocumentUriUsingTree(treeUri, parent)
        val uri = checkNotNull(DocumentsContract.createDocument(resolver, directory, format.mime, name))
        try {
            checkNotNull(resolver.openOutputStream(uri, "wt")).use { writePlainOrSealed(it, vault, write) }
            NoteSearchIndexer.saved(context, uri.toString())
            uri
        } catch (failure: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            throw failure
        }
    }

    private fun staged(uri: Uri, preserveOriginal: Boolean = false, write: (OutputStream) -> Unit) {
        val temp = File.createTempFile("office-", ".tmp", context.cacheDir)
        try {
            temp.outputStream().use(write)
            if (!preserveOriginal) {
                check(copyOver(temp, 64 * 1024) { resolver.openOutputStream(uri, "wt") })
                return
            }
            // SAF truncates on open. Keep the original bytes, including encryption, until close succeeds.
            val original = File.createTempFile("office-original-", ".tmp", context.cacheDir)
            try {
                checkNotNull(resolver.openInputStream(uri)).use { input ->
                    original.outputStream().use { input.copyTo(it) }
                }
                fun isSealed(file: File): Boolean = file.length() >= 7 && file.inputStream().use { input ->
                    val header = ByteArray(7)
                    java.io.DataInputStream(input).readFully(header)
                    Vault.isLocked(header)
                }
                check(!isSealed(original) || isSealed(temp))
                var opened = false
                try {
                    check(copyOver(temp, 64 * 1024) {
                        resolver.openOutputStream(uri, "wt")?.also { opened = true }
                    })
                } catch (failure: Exception) {
                    if (opened) runCatching { copyOver(original, 64 * 1024) { resolver.openOutputStream(uri, "wt") } }
                    throw failure
                }
            } finally {
                original.delete()
            }
        } finally {
            temp.delete()
        }
    }

    private fun writePlainOrSealed(out: OutputStream, vault: Vault?, write: (OutputStream) -> Unit) {
        if (vault == null) write(out) else vault.lockingStream(out).use(write)
    }

    internal fun <T> read(uri: Uri, read: (InputStream) -> T): T =
        readWithProtection(uri) { input, _ -> read(input) }

    private fun <T> readWithProtection(uri: Uri, read: (InputStream, Boolean) -> T): T =
        checkNotNull(resolver.openInputStream(uri)).buffered().use { input ->
            input.mark(8)
            val head = ByteArray(7)
            var size = 0
            while (size < head.size) {
                val count = input.read(head, size, head.size - size)
                if (count < 0) break
                size += count
            }
            input.reset()
            if (size != head.size || !Vault.isLocked(head)) read(input, false)
            else (VaultSession.get(VaultFiles.treeOf(uri)) ?: throw OfficeVaultLocked()).unlockingStream(input).use { read(it, true) }
        }

    private fun text(input: InputStream): String {
        val data = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val length = input.read(buffer)
            if (length < 0) break
            require(data.size() + length <= 48 * 1024 * 1024) { "Office note is too large" }
            data.write(buffer, 0, length)
        }
        return data.toString("UTF-8").removePrefix("\uFEFF")
    }
}
