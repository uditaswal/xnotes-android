package com.xnotes.platform

import android.content.Context
import android.util.Base64
import com.xnotes.core.crypt.VaultKeyFile
import java.security.MessageDigest

internal object VaultSettings {
    fun autoLock(context: Context): VaultSession.AutoLock {
        val name = prefs(context).getString("autoLock", null)
        return VaultSession.AutoLock.entries.firstOrNull { it.name == name } ?: VaultSession.AutoLock.LEAVING_APP
    }

    fun setAutoLock(context: Context, value: VaultSession.AutoLock) {
        prefs(context).edit().putString("autoLock", value.name).apply()
        VaultSession.configure(value)
    }

    /** Stable across password changes, different when the library's vault is replaced. */
    fun biometricId(file: VaultKeyFile): String =
        Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(file.byRecovery),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )

    private fun prefs(context: Context) = context.getSharedPreferences("vault_settings", Context.MODE_PRIVATE)
}
