package com.xnotes.core.crypt

import java.io.FilterInputStream
import java.io.InputStream
import java.security.MessageDigest

/**
 * Changes the envelope around the exact PDF bytes. Both the raw provider
 * revision and the decrypted PDF are checked before a transaction can write.
 */
internal class VaultPdfConversion(private val transactions: VaultDocumentTransaction) {
    private data class Source(val raw: DocumentFingerprint, val pdf: DocumentFingerprint)

    fun convert(
        document: VaultTransactionDocument,
        vault: Vault,
        from: VaultDocumentFormat,
        to: VaultDocumentFormat,
        expectedPdf: DocumentFingerprint? = null,
        authorized: () -> Boolean,
    ): DocumentFingerprint {
        fun checkAccess() = check(authorized()) { "The vault session has ended." }
        checkAccess()
        val guarded = object : VaultTransactionDocument {
            override val uri = document.uri
            override val identity = document.identity
            override fun read(): InputStream = checked(document.read(), authorized)
            override fun replace(): java.io.OutputStream {
                checkAccess()
                val output = document.replace()
                return object : java.io.FilterOutputStream(output) {
                    override fun write(b: Int) {
                        checkAccess()
                        out.write(b)
                    }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        checkAccess()
                        out.write(b, off, len)
                    }
                }
            }
        }
        val source = inspect(guarded, vault, from)
        check(expectedPdf == null || source.pdf == expectedPdf) { "The PDF changed after validation." }
        if (from == to) {
            checkAccess()
            return source.raw
        }
        return transactions.replace(guarded, vault, source.raw, from, to, authorized) {
            val raw = guarded.read()
            val plain = if (from == VaultDocumentFormat.SEALED) vault.unlockingStream(raw) else raw
            verified(plain, source.pdf, authorized)
        }
    }

    private fun inspect(document: VaultTransactionDocument, vault: Vault, format: VaultDocumentFormat): Source {
        val rawDigest = Digest()
        val pdfDigest = Digest()
        val header = ByteArray(1024)
        var headerSize = 0
        try {
            document.read().use { input ->
                val raw = object : FilterInputStream(input) {
                    override fun read(): Int = `in`.read().also { if (it >= 0) rawDigest.add(it) }
                    override fun read(b: ByteArray, off: Int, len: Int): Int =
                        `in`.read(b, off, len).also { if (it > 0) rawDigest.add(b, off, it) }
                }
                val plain = if (format == VaultDocumentFormat.SEALED) vault.unlockingStream(raw) else raw
                plain.use {
                    val buffer = ByteArray(64 * 1024)
                    try {
                        while (true) {
                            val n = it.read(buffer)
                            if (n < 0) break
                            check(n > 0) { "The PDF stream stopped." }
                            val take = minOf(n, header.size - headerSize)
                            if (take > 0) {
                                System.arraycopy(buffer, 0, header, headerSize, take)
                                headerSize += take
                            }
                            pdfDigest.add(buffer, 0, n)
                        }
                    } finally {
                        buffer.fill(0)
                    }
                }
            }
            // PDF headers may have a short prefix before the version marker.
            val magic = "%PDF-".toByteArray()
            check((0..headerSize - magic.size).any { start ->
                magic.indices.all { header[start + it] == magic[it] }
            }) { "The document is not a PDF." }
            return Source(rawDigest.finish(), pdfDigest.finish())
        } finally {
            header.fill(0)
        }
    }

    /** Verifies a freshly opened plaintext stream through EOF before staging can finish. */
    private fun verified(input: InputStream, expected: DocumentFingerprint, authorized: () -> Boolean): InputStream =
        object : FilterInputStream(checked(input, authorized)) {
            private val digest = Digest()
            private var done = false
            override fun read(): Int {
                val n = `in`.read()
                if (n < 0) finish() else digest.add(n)
                return n
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = `in`.read(b, off, len)
                if (n < 0) finish() else if (n > 0) digest.add(b, off, n)
                return n
            }
            private fun finish() {
                if (!done) {
                    done = true
                    check(digest.finish() == expected) { "The PDF changed while converting." }
                }
            }
        }

    private fun checked(input: InputStream, authorized: () -> Boolean): InputStream =
        object : FilterInputStream(input) {
            override fun read(): Int {
                check(authorized()) { "The vault session has ended." }
                return `in`.read()
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                check(authorized()) { "The vault session has ended." }
                return `in`.read(b, off, len)
            }
        }

    private class Digest {
        private val digest = MessageDigest.getInstance("SHA-256")
        private var length = 0L
        fun add(b: Int) {
            digest.update(b.toByte())
            length++
        }
        fun add(b: ByteArray, off: Int, len: Int) {
            digest.update(b, off, len)
            length = Math.addExact(length, len.toLong())
        }
        fun finish() = DocumentFingerprint(length, digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
    }
}
