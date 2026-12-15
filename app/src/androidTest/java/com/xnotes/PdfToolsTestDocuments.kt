package com.xnotes

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import java.io.File

/** Small SAF destination for the split UI test. Only the instrumentation APK exports it. */
class PdfToolsTestDocuments : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val folder = arg?.takeIf { method == "test:listParts" || method == "test:cleanup" }
        if (folder != null) {
            val directory = outputDirectory(folder)
            return Bundle().apply {
                if (method == "test:listParts") putStringArray("names", directory.list().orEmpty())
                else directory.deleteRecursively()
            }
        }
        if (extras == null) return null
        @Suppress("DEPRECATION")
        val uri = extras.getParcelable<Uri>("uri") ?: return null
        return when (method) {
            "android:createDocument" -> {
                val folder = DocumentsContract.getDocumentId(uri)
                val name = extras.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME) ?: return null
                val file = output(folder, name)
                file.parentFile?.mkdirs()
                check(file.createNewFile())
                Bundle().apply {
                    putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(uri, "$folder/$name"))
                }
            }
            "android:deleteDocument" -> Bundle().takeIf { file(uri).delete() }
            else -> super.call(method, arg, extras)
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        // Share from a separate UID, just like an external app. Only serve these fixed fixtures.
        val fixture = when (uri.path) {
            "/fixtures/incoming.pdf" -> "text3.pdf"
            "/fixtures/shared.png" -> "shared.png"
            else -> return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))
        }
        require(mode == "r")
        val app = requireNotNull(context)
        val copy = File.createTempFile("fixture-", ".tmp", app.cacheDir)
        try {
            app.assets.open("fixtures/$fixture").use { input -> copy.outputStream().use { input.copyTo(it) } }
            return ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
        } finally {
            copy.delete()
        }
    }

    private fun file(uri: Uri): File {
        val id = DocumentsContract.getDocumentId(uri)
        return output(id.substringBefore('/'), id.substringAfter('/'))
    }

    private fun output(folder: String, name: String): File {
        require(name.matches(Regex("[A-Za-z0-9 ._-]+-p[0-9]+-[0-9]+\\.pdf")))
        return File(outputDirectory(folder), name)
    }

    private fun outputDirectory(folder: String): File {
        require(folder.matches(Regex("split-[0-9a-f-]{36}")))
        return File(requireNotNull(context).cacheDir, folder)
    }

    override fun getType(uri: Uri) = if (uri.path == "/fixtures/shared.png") "image/png" else "application/pdf"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}
