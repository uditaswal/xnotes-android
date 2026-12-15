package com.xnotes.platform

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A device-local password entry, sealed by the configured vault or Android Keystore. */
internal class PdfPasswordStore(context: Context, private val tree: String?) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("pdf_passwords", Context.MODE_PRIVATE)

    val usesVault: Boolean get() = tree?.let { VaultFiles.readKeyFile(app, it) } != null

    fun read(uri: String): String? = runCatching {
        val id = id(uri)
        val encoded = prefs.getString(id, null) ?: return null
        val usesVaultEntry = when (encoded.first()) {
            'v' -> true
            'k' -> false
            else -> return null
        }
        if (!usesVaultEntry && usesVault) return null
        val vault = if (usesVaultEntry) VaultSession.get(tree) ?: return null else null
        val bytes = Base64.decode(encoded.substring(1), Base64.NO_WRAP)
        val opened = cipher(Cipher.DECRYPT_MODE, id, bytes.copyOfRange(0, IV_LENGTH))
            .doFinal(bytes, IV_LENGTH, bytes.size - IV_LENGTH)
        val plain = if (vault == null) opened else vault.unlock(opened)
        try {
            plain.toString(Charsets.UTF_8)
        } finally {
            plain.fill(0)
        }
    }.getOrNull()

    fun remember(uri: String, password: String): Boolean = runCatching {
        val id = id(uri)
        val plain = password.toByteArray(Charsets.UTF_8)
        val encoded = try {
            val useVault = usesVault
            val vault = if (useVault) VaultSession.get(tree) ?: return false else null
            val sealed = vault?.lock(plain) ?: plain
            // The device key also keeps vault-backed entries local across Android backup and restore.
            val enc = cipher(Cipher.ENCRYPT_MODE, id)
            val marker = if (useVault) "v" else "k"
            marker + Base64.encodeToString(enc.iv + enc.doFinal(sealed), Base64.NO_WRAP)
        } finally {
            plain.fill(0)
        }
        prefs.edit().putString(id, encoded).commit()
    }.getOrDefault(false)

    fun forget(uri: String) {
        prefs.edit().remove(id(uri)).apply()
    }

    private fun id(uri: String): String = Base64.encodeToString(
        MessageDigest.getInstance("SHA-256")
            .digest(PdfExports.keyOf(uri).toByteArray(Charsets.UTF_8)),
        Base64.NO_WRAP,
    )

    private fun cipher(mode: Int, id: String, iv: ByteArray? = null): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            if (iv == null) init(mode, key()) else init(mode, key(), GCMParameterSpec(128, iv))
            updateAAD(id.toByteArray(Charsets.UTF_8))
        }

    private companion object {
        const val KEY = "xnotes.pdf.passwords"
        const val IV_LENGTH = 12

        @Synchronized fun key(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(KEY, null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build())
                generateKey()
            }
        }
    }
}
