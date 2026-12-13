package com.xnotes.core.crypt

import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** A password or key that did not open what it was tried on, or bytes that are not what they should be. */
class VaultException(message: String) : Exception(message)

/**
 * The primitives the vault is made of: AES-256-GCM sealing, PBKDF2 for passwords, and key wrapping.
 * Pure JVM, so it is tested without a device.
 */
object VaultCrypto {
    private const val KEY_BYTES = 32
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    fun newKey(): ByteArray = randomBytes(KEY_BYTES)

    /** A key from [password], slow on purpose: [iterations] rounds of PBKDF2-HMAC-SHA256 over [salt]. */
    fun keyFromPassword(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BYTES * 8)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** [plain] sealed under [key]: a fresh IV, then the ciphertext with its tag. [aad] is authenticated but not stored. */
    fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val iv = randomBytes(IV_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad)
        return iv + cipher.doFinal(plain)
    }

    /** What [seal] made, opened; [VaultException] when [key] is wrong or the bytes were changed. */
    fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        if (sealed.size < IV_BYTES + TAG_BITS / 8) throw VaultException("The data is too short to be sealed.")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, sealed.copyOfRange(0, IV_BYTES)))
        cipher.updateAAD(aad)
        return try {
            cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
        } catch (e: java.security.GeneralSecurityException) {
            throw VaultException("The key does not open this.")
        }
    }

    /** [key] wrapped under [wrapping], to be kept next to what it opens. */
    fun wrap(wrapping: ByteArray, key: ByteArray): ByteArray = seal(wrapping, key)

    fun unwrap(wrapping: ByteArray, wrapped: ByteArray): ByteArray = open(wrapping, wrapped)

    /** A key to wrap with from a recovery phrase's 32 bytes, kept apart from any other use of them. */
    fun keyFromRecovery(entropy: ByteArray): ByteArray {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        digest.update("xnotes-vault-recovery-v1".toByteArray())
        return digest.digest(entropy)
    }

    fun concat(vararg parts: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> parts.forEach(out::write) }.toByteArray()
}
