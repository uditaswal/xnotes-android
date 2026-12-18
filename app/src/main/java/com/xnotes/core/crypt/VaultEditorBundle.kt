package com.xnotes.core.crypt

import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Bounds expansion before an authenticated editor bundle is passed to the Xnote reader. */
object VaultEditorBundle {
    private const val MAX_ENTRIES = 16_384
    private const val MAX_COMPRESSED = 512L * 1024 * 1024
    private const val MAX_EXPANDED = 2L * 1024 * 1024 * 1024
    private const val MAX_ASSET = 1024L * 1024 * 1024
    private const val MAX_MANIFEST = 128L * 1024 * 1024
    private const val MAX_TEXT_ENTRY = 32L * 1024 * 1024

    /** Validates entries and the ZIP ending without closing [input]. */
    fun validate(input: InputStream, isCurrent: () -> Boolean): Long {
        val tracked = TailInput(input)
        val names = HashSet<String>()
        var expanded = 0L
        val buffer = ByteArray(64 * 1024)
        try {
            ZipInputStream(tracked).use { zip ->
                while (true) {
                    check(isCurrent()) { "The vault session has ended." }
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    check(names.size < MAX_ENTRIES && name.isNotEmpty() && name.length <= 512 &&
                        !name.startsWith("/") && !name.contains('\\') &&
                        name.split('/').none { it == ".." } && names.add(name)
                    ) { "Invalid editor bundle entry." }
                    val limit = when (name) {
                        "manifest.json" -> MAX_MANIFEST
                        "flow.xml", "markups.xfdf" -> MAX_TEXT_ENTRY
                        else -> MAX_ASSET
                    }
                    var size = 0L
                    val prefix = if (name == "assets/source.pdf") ByteArray(5) else null
                    while (true) {
                        check(isCurrent()) { "The vault session has ended." }
                        val n = zip.read(buffer)
                        if (n < 0) break
                        check(n > 0 && n.toLong() <= limit - size && n.toLong() <= MAX_EXPANDED - expanded) {
                            "The editor bundle exceeds the recovery limit."
                        }
                        if (prefix != null && size < prefix.size) {
                            val take = minOf(n, prefix.size - size.toInt())
                            System.arraycopy(buffer, 0, prefix, size.toInt(), take)
                        }
                        size += n
                        expanded += n
                    }
                    if (prefix != null) check(prefix.contentEquals("%PDF-".toByteArray())) {
                        "The editor bundle has no valid source PDF."
                    }
                    zip.closeEntry()
                }
            }
            // ZipInputStream stops at the central directory. Drain the rest so
            // truncation after the local entries is also detected.
            while (true) {
                check(isCurrent()) { "The vault session has ended." }
                val n = tracked.read(buffer)
                if (n < 0) break
                check(n > 0) { "The editor bundle could not be read." }
            }
            check("manifest.json" in names && "assets/source.pdf" in names) { "Incomplete PDF editor bundle." }
            tracked.checkEnding(names.size)
            check(isCurrent()) { "The vault session has ended." }
            return expanded
        } finally {
            buffer.fill(0)
        }
    }

    /** Keeps the final ZIP comment and end record, including any inflater read-ahead. */
    private class TailInput(input: InputStream) : FilterInputStream(input) {
        private val tail = ByteArray(65_557)
        private var total = 0L

        override fun read(): Int = `in`.read().also {
            if (it >= 0) {
                check(total < MAX_COMPRESSED) { "The editor bundle exceeds the recovery limit." }
                tail[(total % tail.size).toInt()] = it.toByte()
                total++
            }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int = `in`.read(b, off, len).also { n ->
            check(len == 0 || n != 0) { "The editor bundle could not be read." }
            if (n > 0) {
                check(n.toLong() <= MAX_COMPRESSED - total) { "The editor bundle exceeds the recovery limit." }
                var at = off
                var left = n
                while (left > 0) {
                    val index = (total % tail.size).toInt()
                    val take = minOf(left, tail.size - index)
                    System.arraycopy(b, at, tail, index, take)
                    total += take
                    at += take
                    left -= take
                }
            }
        }

        override fun close() = Unit

        fun checkEnding(entries: Int) {
            fun byteAt(at: Long) = tail[(at % tail.size).toInt()].toInt() and 255
            fun shortAt(at: Long) = byteAt(at) or (byteAt(at + 1) shl 8)
            fun intAt(at: Long) = shortAt(at).toLong() or (shortAt(at + 2).toLong() shl 16)
            val first = maxOf(0L, total - tail.size)
            var at = total - 22
            while (at >= first) {
                if (intAt(at) == 0x06054b50L && at + 22 + shortAt(at + 20) == total) {
                    check(shortAt(at + 4) == 0 && shortAt(at + 6) == 0 &&
                        shortAt(at + 8) == entries && shortAt(at + 10) == entries &&
                        intAt(at + 12) + intAt(at + 16) == at
                    ) { "Invalid editor bundle ending." }
                    return
                }
                at--
            }
            error("The editor bundle has no complete ZIP ending.")
        }
    }
}
