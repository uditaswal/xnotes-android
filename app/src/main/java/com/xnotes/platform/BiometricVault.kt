package com.xnotes.platform

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Fingerprint (or face) unlock of the vault on this device. The vault key is kept wrapped under an
 * Android Keystore key that only the secure hardware will use after the user authenticates, in the
 * app's private storage; it is never written to the synced folder, so each device enrols for itself.
 * Uses the framework prompt, which needs Android 11 or later; older devices fall back to the password.
 */
object BiometricVault {
    private const val ALIAS = "xnotes_vault_bio"
    private const val PREFS = "vault_bio"
    private const val GCM_TAG_BITS = 128

    /** Whether this device can enrol: Android 11+ with a strong biometric set up. */
    fun available(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 30 &&
            context.getSystemService(BiometricManager::class.java)
                ?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    /** Whether this device already holds a wrapped vault key. */
    fun enrolled(context: Context): Boolean = available(context) && prefs(context).contains("ct")

    /** Forgets the wrapped key, e.g. when the vault is replaced or the user turns fingerprint unlock off. */
    fun forget(context: Context) {
        prefs(context).edit().clear().apply()
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    /** Wraps [vaultKey] under a fresh Keystore key after the user authenticates; [done] is told whether it worked. */
    fun enrol(activity: Activity, vaultKey: ByteArray, title: String, done: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) return done(false)
        val cipher = runCatching {
            forget(activity)
            Cipher.getInstance("AES/GCM/NoPadding").also { it.init(Cipher.ENCRYPT_MODE, newKey()) }
        }.getOrElse { return done(false) }
        authenticate(activity, cipher, title) { authed ->
            val ok = authed?.let {
                runCatching {
                    val ct = it.doFinal(vaultKey)
                    prefs(activity).edit()
                        .putString("iv", android.util.Base64.encodeToString(it.iv, android.util.Base64.NO_WRAP))
                        .putString("ct", android.util.Base64.encodeToString(ct, android.util.Base64.NO_WRAP))
                        .apply()
                }.isSuccess
            } ?: false
            done(ok)
        }
    }

    /** The vault key, after the user authenticates, or null when they cancel or the key was invalidated. */
    fun unlock(activity: Activity, title: String, done: (ByteArray?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) return done(null)
        val p = prefs(activity)
        val iv = p.getString("iv", null)?.let { android.util.Base64.decode(it, android.util.Base64.NO_WRAP) }
        val ct = p.getString("ct", null)?.let { android.util.Base64.decode(it, android.util.Base64.NO_WRAP) }
        if (iv == null || ct == null) return done(null)
        val cipher = runCatching {
            val key = keyStore().getKey(ALIAS, null) as SecretKey
            Cipher.getInstance("AES/GCM/NoPadding").also { it.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv)) }
        }.getOrElse {
            // A new fingerprint was enrolled, which invalidates the key: fall back to the password.
            forget(activity)
            return done(null)
        }
        authenticate(activity, cipher, title) { authed -> done(authed?.let { runCatching { it.doFinal(ct) }.getOrNull() }) }
    }

    private fun authenticate(activity: Activity, cipher: Cipher, title: String, done: (Cipher?) -> Unit) {
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setNegativeButton(activity.getString(android.R.string.cancel), activity.mainExecutor) { _, _ -> done(null) }
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(
            BiometricPrompt.CryptoObject(cipher), CancellationSignal(), activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(result.cryptoObject?.cipher)

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = done(null)
            },
        )
    }

    private fun newKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            .setInvalidatedByBiometricEnrollment(true)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").also { it.init(spec) }.generateKey()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
