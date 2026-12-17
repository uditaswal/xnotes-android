package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultSecretReachabilityTest {
    @Test fun vaultInputsExposeVisibilityAndDisableEditingDuringVerification() {
        assertTrue(Reachability.mentions("VaultDialogs.kt", "VaultSecretField(password,"))
        assertTrue(Reachability.mentions("VaultDialogs.kt", "recovery = true, enabled = !busy"))
        assertTrue(Reachability.mentions("VaultDialogs.kt", "if (verifying) VaultVerificationProgress(recovering)"))
        assertTrue(Reachability.mentions("VaultSecurity.kt", "if (verifying) VaultVerificationProgress()"))
        assertTrue(Reachability.mentions("VaultSecretField.kt", "showPassword = visible, secret = recovery, enabled = enabled"))
        assertTrue(Reachability.mentions("Dialogs.kt", "onValueChange = onValueChange,\n            enabled = enabled"))
        assertTrue(Reachability.mentions("VaultSecretField.kt", "R.string.vault_hide_secret else R.string.vault_show_secret"))
    }
}
