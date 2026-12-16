package com.xnotes.platform

import com.xnotes.core.pdf.PdfPasswordRules
import java.io.File
import java.io.IOException
import java.security.SecureRandom

/** The credentials and viewer permissions to write into a PDF. */
internal class PdfProtection(
    val password: String,
    val permissions: Int = -1,
    val owner: String? = null,
)

internal object PdfPassword {
    val available: Boolean get() = PdfKitNative.loaded
    private val random = SecureRandom()

    fun validate(password: String, owner: String? = null): Boolean {
        if (!available || !PdfPasswordRules.canProtect(password) ||
            (owner != null && !PdfPasswordRules.canProtect(owner))
        ) return false
        val user = PdfPasswordNative.preparedPassword(password) ?: return false
        val admin = owner?.let(PdfPasswordNative::preparedPassword)
        return try {
            user.isNotEmpty() && 0.toByte() !in user &&
                (owner == null || (admin != null && admin.isNotEmpty() && !user.contentEquals(admin)))
        } finally {
            user.fill(0)
            admin?.fill(0)
        }
    }

    /** PDFium uses the exact password bytes for AES-256. Retry the PDF-standard prepared spelling. */
    fun checkOpen(file: File, password: String): PdfOpenError? {
        val rawError = PdfiumDocument.open(file, password).use { pdf ->
            if (pdf.pageCount > 0) return null
            pdf.error ?: PdfOpenError.UNKNOWN
        }
        if (rawError != PdfOpenError.PASSWORD || password.all { it in ' '..'~' }) return rawError
        // Reading [available] loads the Rust library; without it the native call would throw.
        if (!available) return rawError
        val prepared = PdfPasswordNative.preparedPassword(password) ?: return rawError
        if (prepared.isEmpty() || 0.toByte() in prepared) {
            prepared.fill(0)
            return rawError
        }
        return PdfiumDocument.openWithPasswordBytes(file, prepared).use { pdf ->
            if (pdf.pageCount > 0) null else pdf.error ?: rawError
        }
    }

    /** Encrypt a finished PDF in scratch before the caller hands it to a document provider. */
    fun protect(file: File, protection: PdfProtection) {
        check(available)
        val output = File.createTempFile("protected-", ".pdf", file.parentFile)
        val seed = ByteArray(32).also(random::nextBytes)
        try {
            val owner = protection.owner ?: ByteArray(32).also(random::nextBytes)
                .joinToString("") { "%02x".format(it) }
            if (!PdfPasswordNative.encrypt(file.path, output.path, protection.password, owner, protection.permissions, seed)) {
                throw IOException("Could not protect the PDF")
            }
            if (!output.renameTo(file)) throw IOException("Could not replace the PDF in scratch")
        } finally {
            seed.fill(0)
            output.delete()
        }
    }

    /** Rewrite an authenticated PDF for in-app editing and return its original permission bits. */
    fun unlock(input: File, output: File, password: String): PdfProtection {
        check(available)
        val permissions = IntArray(1)
        if (!PdfPasswordNative.decrypt(input.path, output.path, password, permissions)) {
            throw IOException("Could not read the protected PDF")
        }
        return PdfProtection(password, permissions.single())
    }
}
