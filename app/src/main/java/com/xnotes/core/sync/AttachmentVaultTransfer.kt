package com.xnotes.core.sync

import com.xnotes.core.crypt.Vault
import java.io.InputStream
import java.io.OutputStream

/** Streams attachment bytes through the vault format used by locked notes. */
object AttachmentVaultTransfer {
    private const val BUFFER_BYTES = 64 * 1024

    /** [encrypted] must be temporary: discard it if this operation fails. */
    fun encrypt(vault: Vault, plaintext: InputStream, encrypted: OutputStream, stopped: () -> Boolean = { false }) {
        plaintext.use { source ->
            encrypted.use { destination ->
                vault.lockingStream(destination).use { target -> copy(source, target, stopped) }
            }
        }
    }

    /** [plaintext] must be temporary: publish it only after this operation succeeds. */
    fun decrypt(vault: Vault, encrypted: InputStream, plaintext: OutputStream, stopped: () -> Boolean = { false }) {
        plaintext.use { target ->
            encrypted.use { input ->
                vault.unlockingStream(input).use { source -> copy(source, target, stopped) }
            }
        }
    }

    private fun copy(source: InputStream, target: OutputStream, stopped: () -> Boolean) {
        val buffer = ByteArray(BUFFER_BYTES)
        try {
            while (true) {
                if (stopped()) throw Stopped()
                val count = source.read(buffer)
                if (count < 0) break
                if (count == 0) throw java.io.IOException("attachment read did not advance")
                target.write(buffer, 0, count)
            }
            if (stopped()) throw Stopped()
        } finally {
            buffer.fill(0)
        }
    }
}
