package com.xnotes.core.crypt

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The body of a locked note: the content cut into 64 KiB chunks, each sealed on its own, so a note
 * of any size is locked and opened without being held whole in memory.
 *
 * A chunk's nonce is the note's random 8-byte prefix and the chunk's number, so none repeats; its
 * authenticated data says whether it is the last, so a note cut short, or chunks reordered or
 * dropped, are refused rather than opened as a shorter note.
 */
internal object VaultStreams {
    const val CHUNK = 64 * 1024
    private const val TAG_BITS = 128
    private const val PREFIX_BYTES = 8

    private class PlainBuffer : ByteArrayOutputStream(CHUNK) {
        fun clear() {
            buf.fill(0)
            reset()
        }
    }

    private fun cipher(mode: Int, key: ByteArray, prefix: ByteArray, counter: Int, last: Boolean, magic: ByteArray): Cipher {
        val nonce = ByteBuffer.allocate(12).put(prefix).putInt(counter).array()
        return Cipher.getInstance("AES/GCM/NoPadding").also {
            it.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            it.updateAAD(magic)
            it.updateAAD(byteArrayOf(if (last) 1 else 0))
        }
    }

    /** Writes [header] to [out], then seals what is written to the returned stream under [noteKey]. Closing it finishes the note. */
    fun sealing(out: OutputStream, header: ByteArray, noteKey: ByteArray, magic: ByteArray): OutputStream {
        val prefix = VaultCrypto.randomBytes(PREFIX_BYTES)
        out.write(header)
        out.write(prefix)
        return object : OutputStream() {
            private val buf = PlainBuffer()
            private var counter = 0
            private var closed = false

            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

            override fun write(b: ByteArray, off: Int, len: Int) {
                check(!closed) { "The locked stream is closed." }
                var at = off
                var left = len
                while (left > 0) {
                    // A full chunk is held back until more arrives, so the last chunk is never empty by accident.
                    if (buf.size() == CHUNK) emit(last = false)
                    val take = minOf(left, CHUNK - buf.size())
                    buf.write(b, at, take)
                    at += take
                    left -= take
                }
            }

            private fun emit(last: Boolean) {
                val plain = buf.toByteArray()
                try {
                    val sealed = cipher(Cipher.ENCRYPT_MODE, noteKey, prefix, counter++, last, magic).doFinal(plain)
                    out.write(ByteBuffer.allocate(4).putInt(sealed.size).array())
                    out.write(sealed)
                } finally {
                    plain.fill(0)
                    buf.clear()
                }
            }

            override fun flush() = out.flush()

            override fun close() {
                if (closed) return
                closed = true
                try {
                    emit(last = true)
                } finally {
                    noteKey.fill(0)
                    buf.clear()
                    out.close()
                }
            }
        }
    }

    /** The content of what [sealing] wrote, read from [source] positioned just after the header. */
    fun opening(source: InputStream, noteKey: ByteArray, magic: ByteArray): InputStream {
        val input = PushbackInputStream(source, 1)
        val prefix = ByteArray(PREFIX_BYTES)
        try {
            readFully(input, prefix)
        } catch (e: Throwable) {
            noteKey.fill(0)
            throw e
        }
        return object : InputStream() {
            private var chunk = ByteArray(0)
            private var at = 0
            private var counter = 0
            private var done = false
            private var closed = false

            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                check(!closed) { "The unlocked stream is closed." }
                if (len == 0) return 0
                while (at == chunk.size) {
                    if (done) return -1
                    next()
                }
                val n = minOf(len, chunk.size - at)
                System.arraycopy(chunk, at, b, off, n)
                at += n
                return n
            }

            override fun close() {
                if (closed) return
                closed = true
                noteKey.fill(0)
                chunk.fill(0)
                input.close()
            }

            private fun next() {
                val lengthBytes = ByteArray(4)
                readFully(input, lengthBytes)
                val size = ByteBuffer.wrap(lengthBytes).int
                if (size < TAG_BITS / 8 || size > CHUNK + TAG_BITS / 8) throw VaultException("The locked note is damaged.")
                val sealed = ByteArray(size)
                readFully(input, sealed)
                // The last chunk is the one with nothing after it.
                val after = input.read()
                val last = after < 0
                if (!last) input.unread(after)
                chunk.fill(0)
                chunk = try {
                    cipher(Cipher.DECRYPT_MODE, noteKey, prefix, counter++, last, magic).doFinal(sealed)
                } catch (e: GeneralSecurityException) {
                    throw VaultException("The locked note is damaged, cut short, or not for this vault.")
                }
                at = 0
                done = last
            }
        }
    }

    private fun readFully(input: InputStream, into: ByteArray) {
        var n = 0
        while (n < into.size) {
            val got = input.read(into, n, into.size - n)
            if (got <= 0) throw EOFException("The locked note is cut short or unreadable.")
            n += got
        }
    }
}
