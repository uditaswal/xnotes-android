package com.xnotes.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.xnotes.core.util.NameTemplate
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest

/** Writes separate PDFs from the note's displayed page ranges. */
internal object PdfPageOps {
    enum class Result { SAVED, CANCELLED, FAILED, INCOMPLETE_CLEANUP }

    /** Hash the source PDF without reading the entire file into memory. */
    fun contentHash(pdf: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        pdf.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Export the visible pages as a separate PDF that requires a password to open. */
    fun saveProtectedCopy(
        context: Context,
        destination: Uri,
        password: String,
        cancelled: () -> Boolean,
        render: (OutputStream) -> Unit,
    ): Boolean {
        val saved = runCatching {
            check(!cancelled())
            val plain = File.createTempFile("pdf-protect-", ".pdf", context.cacheDir)
            try {
                plain.outputStream().use { render(CancellableOutputStream(it, cancelled)) }
                check(plain.length() > 0 && !cancelled())
                val memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(context.cacheDir)
                PDDocument.load(plain, memory).use { pdf ->
                    pdf.protect(StandardProtectionPolicy(password, password, AccessPermission()).apply {
                        encryptionKeyLength = 256
                    })
                    check(!cancelled())
                    val output = checkNotNull(context.contentResolver.openOutputStream(destination, "wt"))
                    output.use { pdf.save(CancellableOutputStream(it, cancelled)) }
                }
            } finally {
                plain.delete()
            }
        }.isSuccess
        if (!saved) runCatching { DocumentsContract.deleteDocument(context.contentResolver, destination) }
        return saved
    }


    /**
     * Render each part into scratch before creating its destination. If the split stops partway,
     * remove the documents created by this invocation. Run on the IO dispatcher.
     */
    fun split(
        context: Context,
        tree: Uri,
        title: String,
        ranges: List<IntRange>,
        cancelled: () -> Boolean,
        onPart: (Int) -> Unit,
        render: (IntRange, OutputStream) -> Unit,
    ): Result {
        val resolver = context.contentResolver
        val created = mutableListOf<Uri>()
        val success = runCatching {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val stem = NameTemplate.sanitize(title).take(100)
            val temp = File.createTempFile("pdf-split-", ".pdf", context.cacheDir)
            try {
                for ((index, range) in ranges.withIndex()) {
                    check(!cancelled())
                    onPart(index + 1)
                    temp.outputStream().use { render(range, CancellableOutputStream(it, cancelled)) }
                    check(temp.length() > 0 && !cancelled())
                    val name = "$stem-p${range.first + 1}-${range.last + 1}.pdf"
                    val output = checkNotNull(DocumentsContract.createDocument(resolver, parent, "application/pdf", name))
                    created.add(output)
                    checkNotNull(resolver.openOutputStream(output)).use { stream ->
                        temp.inputStream().use { it.copyTo(CancellableOutputStream(stream, cancelled), 64 * 1024) }
                    }
                }
                check(!cancelled())
            } finally {
                temp.delete()
            }
        }.isSuccess
        if (success) return Result.SAVED
        var removed = true
        for (uri in created.asReversed()) {
            if (!runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)) removed = false
        }
        return when {
            !removed -> Result.INCOMPLETE_CLEANUP
            cancelled() -> Result.CANCELLED
            else -> Result.FAILED
        }
    }
}
