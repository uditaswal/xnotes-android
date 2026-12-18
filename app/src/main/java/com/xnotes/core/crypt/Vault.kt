package com.xnotes.core.crypt

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer

/**
 * The key file that lives in the synced folder: the vault key wrapped twice, once under a key from
 * the password and once under the recovery phrase. It holds nothing that opens a note without one
 * of them, so syncing it is safe.
 */
class VaultKeyFile(val iterations: Int, val salt: ByteArray, val byPassword: ByteArray, val byRecovery: ByteArray) {
    fun toBytes(): ByteArray = ByteBuffer.allocate(MAGIC.size + 4 + 2 + salt.size + 2 + byPassword.size + 2 + byRecovery.size).apply {
        put(MAGIC)
        putInt(iterations)
        putShort(salt.size.toShort()).put(salt)
        putShort(byPassword.size.toShort()).put(byPassword)
        putShort(byRecovery.size.toShort()).put(byRecovery)
    }.array()

    companion object {
        private val MAGIC = "XNVAULT1".toByteArray()

        /** The most PBKDF2 rounds a key file may ask for: over 15 times the current default. */
        const val MAX_ITERATIONS = 10_000_000

        fun fromBytes(bytes: ByteArray): VaultKeyFile {
            if (bytes.size < MAGIC.size + 4 || !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw VaultException("This is not a vault key file.")
            val buf = ByteBuffer.wrap(bytes, MAGIC.size, bytes.size - MAGIC.size)
            try {
                val iterations = buf.getInt()
                // The file sits in the synced folder: a count that would spin for hours, or one
                // PBKDF2 refuses, is a damaged or tampered file rather than a slow unlock.
                if (iterations !in 1..MAX_ITERATIONS) throw VaultException("The vault key file is damaged.")
                fun part() = ByteArray(buf.getShort().toInt() and 0xFFFF).also { buf.get(it) }
                return VaultKeyFile(iterations, part(), part(), part())
            } catch (e: java.nio.BufferUnderflowException) {
                throw VaultException("The vault key file is damaged.")
            }
        }
    }
}

/** What making a vault gave: the open vault, the file to keep in the folder, and the phrase to write down (shown once). */
class NewVault(
    val vault: Vault,
    val keyFile: VaultKeyFile,
    val recoveryPhrase: List<String>,
    val recoveryCopy: ByteArray,
)

/**
 * An unlocked vault: one 256-bit key that locks notes. Each note gets its own random key, wrapped
 * under the vault key and stored with it, so a note's lock never depends on another's.
 *
 * Locked bytes are `XNLOCK2`, the wrapped note key, then the content in sealed 64 KiB chunks (see
 * [VaultStreams]), so a flipped bit or a note cut short is caught rather than opened as garbage. [close] clears the key.
 */
class Vault private constructor(private var key: ByteArray?) : AutoCloseable {

    /** [plain] locked. */
    fun lock(plain: ByteArray): ByteArray = ByteArrayOutputStream().also { out ->
        lockingStream(out).use { it.write(plain) }
    }.toByteArray()

    /** What [lock] made, opened; [VaultException] when it is not locked by this vault. */
    fun unlock(locked: ByteArray): ByteArray = unlockingStream(ByteArrayInputStream(locked)).use { it.readBytes() }

    /**
     * A stream that locks what is written to it into [out] as a note, chunk by chunk, so a large
     * note is never held whole. Closing it finishes the note and closes [out].
     */
    @Synchronized
    fun lockingStream(out: OutputStream): OutputStream {
        val noteKey = VaultCrypto.newKey()
        return try {
            val header = VaultCrypto.concat(NOTE_MAGIC, VaultCrypto.wrap(live(), noteKey))
            // The stream owns the note key and clears it when it is closed.
            VaultStreams.sealing(out, header, noteKey, NOTE_MAGIC)
        } catch (e: Throwable) {
            noteKey.fill(0)
            throw e
        }
    }

    /** The content of a locked note read from [input], decrypted as it is read; [VaultException] when it is damaged or not this vault's. */
    @Synchronized
    fun unlockingStream(input: InputStream): InputStream {
        try {
            val head = ByteArray(NOTE_MAGIC.size + WRAPPED_BYTES)
            var n = 0
            while (n < head.size) {
                val got = input.read(head, n, head.size - n)
                if (got <= 0) throw VaultException("This is not a locked note.")
                n += got
            }
            if (!isLocked(head)) throw VaultException("This is not a locked note.")
            val noteKey = VaultCrypto.unwrap(live(), head.copyOfRange(NOTE_MAGIC.size, head.size))
            return VaultStreams.opening(input, noteKey, NOTE_MAGIC)
        } catch (e: Throwable) {
            try {
                input.close()
            } catch (close: Throwable) {
                e.addSuppressed(close)
            }
            throw e
        }
    }

    /** A new key file that opens with [newPassword]; the recovery phrase and every locked note stay as they were. */
    @Synchronized
    fun changePassword(file: VaultKeyFile, newPassword: CharArray, iterations: Int = ITERATIONS): VaultKeyFile {
        val salt = VaultCrypto.randomBytes(SALT_BYTES)
        val kek = VaultCrypto.keyFromPassword(newPassword, salt, iterations)
        return try {
            VaultKeyFile(iterations, salt, VaultCrypto.wrap(kek, live()), file.byRecovery)
        } finally {
            kek.fill(0)
        }
    }

    /** The raw key, for the device to keep wrapped under a fingerprint-guarded key. Handle with care and clear it after. */
    @Synchronized
    fun exportKey(): ByteArray = live().copyOf()

    @Synchronized
    override fun close() {
        key?.fill(0)
        key = null
    }

    /** An encrypted copy of this vault's recovery words, separate from the key file. */
    @Synchronized
    fun saveRecoveryCopy(file: VaultKeyFile, phrase: String, words: Bip39): ByteArray? {
        val entropy = words.decode(phrase) ?: return null
        val recoveryKey = VaultCrypto.keyFromRecovery(entropy)
        try {
            val recovered = VaultCrypto.unwrap(recoveryKey, file.byRecovery)
            try {
                return if (java.security.MessageDigest.isEqual(live(), recovered)) {
                    VaultCrypto.seal(live(), entropy, RECOVERY_COPY)
                } else null
            } finally {
                recovered.fill(0)
            }
        } catch (_: VaultException) {
            return null
        } finally {
            entropy.fill(0)
            recoveryKey.fill(0)
        }
    }

    /** Reads the recovery copy after the user has authenticated with the password. */
    @Synchronized
    fun readRecoveryCopy(copy: ByteArray, words: Bip39): List<String> {
        val entropy = VaultCrypto.open(live(), copy, RECOVERY_COPY)
        try {
            return words.encode(entropy)
        } finally {
            entropy.fill(0)
        }
    }

    private fun live(): ByteArray = key ?: throw VaultException("The vault is locked.")

    companion object {
        /** 600,000 rounds of PBKDF2-HMAC-SHA256: about half a second on a phone. */
        const val ITERATIONS = 600_000
        private const val SALT_BYTES = 16
        private const val WRAPPED_BYTES = 12 + 32 + 16
        private val RECOVERY_COPY = "xnotes-vault-recovery-copy-v1".toByteArray()
        private val NOTE_MAGIC = "XNLOCK2".toByteArray()

        /** Whether [bytes] are a locked note. */
        fun isLocked(bytes: ByteArray): Boolean = bytes.size >= NOTE_MAGIC.size && bytes.copyOfRange(0, NOTE_MAGIC.size).contentEquals(NOTE_MAGIC)

        /** A vault opened by [password] and by a new recovery phrase, which is returned to be shown once. */
        fun create(password: CharArray, words: Bip39, iterations: Int = ITERATIONS): NewVault {
            val key = VaultCrypto.newKey()
            val salt = VaultCrypto.randomBytes(SALT_BYTES)
            val kek = VaultCrypto.keyFromPassword(password, salt, iterations)
            val entropy = VaultCrypto.randomBytes(32)
            val recoveryKek = VaultCrypto.keyFromRecovery(entropy)
            val file = VaultKeyFile(iterations, salt, VaultCrypto.wrap(kek, key), VaultCrypto.wrap(recoveryKek, key))
            val phrase = words.encode(entropy)
            val recoveryCopy = VaultCrypto.seal(key, entropy, RECOVERY_COPY)
            kek.fill(0)
            recoveryKek.fill(0)
            entropy.fill(0)
            return NewVault(Vault(key), file, phrase, recoveryCopy)
        }

        /** The vault [password] opens; [VaultException] for a wrong password. */
        fun unlock(file: VaultKeyFile, password: CharArray): Vault {
            val kek = VaultCrypto.keyFromPassword(password, file.salt, file.iterations)
            try {
                return Vault(VaultCrypto.unwrap(kek, file.byPassword))
            } catch (e: VaultException) {
                throw VaultException("That password is not right.")
            } finally {
                kek.fill(0)
            }
        }

        /** The vault the written-down [phrase] opens, for a forgotten password; null when the phrase has a typo or is not this vault's. */
        fun recover(file: VaultKeyFile, phrase: String, words: Bip39): Vault? {
            val entropy = words.decode(phrase) ?: return null
            val kek = VaultCrypto.keyFromRecovery(entropy)
            try {
                return Vault(VaultCrypto.unwrap(kek, file.byRecovery))
            } catch (e: VaultException) {
                return null
            } finally {
                entropy.fill(0)
                kek.fill(0)
            }
        }

        /** A vault from a key the device kept (see [exportKey]). */
        fun fromKey(key: ByteArray): Vault = Vault(key.copyOf())
    }
}
