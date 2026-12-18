package com.xnotes.platform

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.xnotes.format.FileWindow
import com.xnotes.format.VaultDecodeLimits
import com.xnotes.format.VaultDecodeZip
import com.xnotes.format.XnotesPdf
import java.io.InputStream
import java.nio.channels.Channels
import java.security.MessageDigest

/** Finds OCR keys used by an existing PDF, including a note's embedded PDF source. */
internal object VaultPdfOcrPrivacy {
    fun hashes(context: Context, uri: String, current: () -> Boolean): Set<String> {
        val descriptor = checkNotNull(context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")) {
            "The PDF could not be inspected for cached text."
        }
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
            val channel = input.channel
            val size = channel.size()
            check(size > 0) { "The PDF could not be inspected for cached text." }
            val hashes = mutableSetOf<String>()
            Channels.newInputStream(FileWindow(channel, 0, size)).use { hashes.add(hash(it, current)) }
            when (val inspection = XnotesPdf.inspect(channel)) {
                is XnotesPdf.Inspection.Ours -> {
                    val window = checkNotNull(XnotesPdf.embedded(channel, inspection)) { "The embedded note is unreadable." }
                    val limits = VaultDecodeLimits(current)
                    VaultDecodeZip(Channels.newInputStream(window), limits).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            if (entry.name == "assets/source.pdf") hashes.add(hash(zip, current))
                            zip.closeEntry()
                        }
                    }
                }
                XnotesPdf.Inspection.Plain -> Unit
                else -> error("Resolve the PDF's conflicting or unreadable note before sealing.")
            }
            check(current()) { "The vault session has ended." }
            hashes
        }
    }

    private fun hash(input: InputStream, current: () -> Boolean): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        try {
            while (true) {
                check(current()) { "The vault session has ended." }
                val n = input.read(buffer)
                if (n < 0) break
                check(n > 0) { "The PDF stream stopped." }
                digest.update(buffer, 0, n)
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        } finally {
            buffer.fill(0)
        }
    }
}
