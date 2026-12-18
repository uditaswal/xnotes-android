package com.xnotes.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.crypt.Vault
import com.xnotes.core.crypt.VaultKeyFile
import com.xnotes.platform.BiometricVault
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultSession
import com.xnotes.platform.VaultSession.AutoLock
import com.xnotes.platform.VaultSettings
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface VaultKeyStatus {
    data object Loading : VaultKeyStatus
    data object Absent : VaultKeyStatus
    data object Unreadable : VaultKeyStatus
    data class Ready(val file: VaultKeyFile) : VaultKeyStatus

    companion object {
        fun read(context: Context, root: String?): VaultKeyStatus {
            if (root == null) return Absent
            return VaultFiles.readKeyFile(context, root)?.let { Ready(it) }
                ?: if (VaultFiles.hasKeyFile(context, root)) Unreadable else Absent
        }
    }
}

internal enum class VaultManagement(val title: Int) {
    PASSWORD(R.string.vault_change_password),
    RECOVERY(R.string.vault_show_recovery),
    FINGERPRINT(R.string.vault_enable_fingerprint),
}

@Composable
internal fun VaultSecuritySection(editor: Editor) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val root = editor.browseRoot
    val prompt = editor.vaultPrompt
    val unlockedRoot by VaultSession.unlockedRoot.collectAsState()
    val state by produceState<VaultKeyStatus>(VaultKeyStatus.Loading, root, prompt, editor.treeVersion) {
        value = withContext(Dispatchers.IO) { VaultKeyStatus.read(context, root) }
    }
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.vault_security), color = palette.text.toComposeColor(), fontSize = 15.sp, fontWeight = FontWeight.Bold)
        when (val status = state) {
            VaultKeyStatus.Loading -> Text(stringResource(R.string.loading), color = palette.textDim.toComposeColor())
            VaultKeyStatus.Unreadable -> VaultError(R.string.vault_missing_keys)
            VaultKeyStatus.Absent -> if (root == null) {
                Text(stringResource(R.string.vault_choose_library), color = palette.textDim.toComposeColor())
            } else {
                SheetButton(stringResource(R.string.vault_setup_title), Modifier.fillMaxWidth()) {
                    editor.vaultPrompt = VaultPrompt.Setup()
                }
            }
            is VaultKeyStatus.Ready -> {
                SheetButton(stringResource(R.string.vault_change_password), Modifier.fillMaxWidth()) {
                    editor.vaultPrompt = VaultPrompt.Manage(VaultManagement.PASSWORD)
                }
                SheetButton(stringResource(R.string.vault_show_recovery), Modifier.fillMaxWidth()) {
                    editor.vaultPrompt = VaultPrompt.Manage(VaultManagement.RECOVERY)
                }
                val id = remember(status.file) { VaultSettings.biometricId(status.file) }
                var enrolled by remember(id, prompt) { mutableStateOf(BiometricVault.hasEnrollment(context, id)) }
                if (enrolled || BiometricVault.available(context)) {
                    SheetButton(
                        stringResource(if (enrolled) R.string.vault_disable_fingerprint else R.string.vault_enable_fingerprint),
                        Modifier.fillMaxWidth(),
                    ) {
                        if (enrolled) {
                            BiometricVault.forget(context, id)
                            enrolled = false
                        } else editor.vaultPrompt = VaultPrompt.Manage(VaultManagement.FINGERPRINT)
                    }
                }
                VaultAutoLockPicker()
                SheetButton(stringResource(R.string.vault_lock_now), Modifier.fillMaxWidth(), enabled = unlockedRoot == root) {
                    val ticket = VaultSession.ticket()
                    scope.launch {
                        if (root != null && editor.saveVaultPdfsBeforeLock() && VaultSession.isCurrent(root, ticket)) VaultSession.lock()
                        else editor.say(context.getString(R.string.err_save_note))
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultAutoLockPicker() {
    val context = LocalContext.current
    var current by remember { mutableStateOf(VaultSettings.autoLock(context)) }
    var expanded by remember { mutableStateOf(false) }
    val labels = mapOf(
        AutoLock.IMMEDIATELY to R.string.vault_auto_immediately,
        AutoLock.ONE_MINUTE to R.string.vault_auto_1,
        AutoLock.FIVE_MINUTES to R.string.vault_auto_5,
        AutoLock.FIFTEEN_MINUTES to R.string.vault_auto_15,
        AutoLock.LEAVING_APP to R.string.vault_auto_background,
    )
    Box {
        SheetButton(
            stringResource(R.string.vault_auto_lock, stringResource(labels.getValue(current))),
            Modifier.fillMaxWidth(),
        ) { expanded = true }
        DropdownMenu(expanded, { expanded = false }) {
            labels.forEach { (option, label) ->
                ChoiceMenuItem(current == option, onClick = {
                    expanded = false
                    current = option
                    VaultSettings.setAutoLock(context, option)
                }) { ink -> Text(stringResource(label), color = ink) }
            }
        }
    }
    if (current == AutoLock.IMMEDIATELY) {
        Text(stringResource(R.string.vault_auto_immediately_detail), color = LocalPalette.current.textDim.toComposeColor(), fontSize = 13.sp)
    }
}

@Composable
internal fun VaultManageDialog(root: String, action: VaultManagement, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var phrase by remember { mutableStateOf<List<String>?>(null) }
    var legacyPhrase by remember { mutableStateOf("") }
    var legacyVault by remember { mutableStateOf<Pair<VaultKeyFile, Vault>?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    val active = remember { booleanArrayOf(true) }
    val dismiss = { if (!busy) close() }
    val verified = legacyVault

    DisposableEffect(Unit) { onDispose { active[0] = false } }
    DisposableEffect(verified) { onDispose { verified?.second?.close() } }

    phrase?.let { words ->
        SheetDialog(
            title = stringResource(R.string.vault_show_recovery),
            onDismiss = close,
            properties = secureVaultDialog,
            foot = { SheetButton(stringResource(R.string.vault_done), Modifier.fillMaxWidth(), onClick = close) },
        ) { VaultPhrase(words) }
        return
    }

    if (verified != null) {
        SheetDialog(
            title = stringResource(R.string.vault_add_recovery),
            text = stringResource(R.string.vault_add_recovery_text),
            onDismiss = dismiss,
            properties = secureVaultDialog,
            foot = {
                ConfirmButtons(stringResource(R.string.vault_continue), dismiss, enabled = !busy && legacyPhrase.isNotBlank()) {
                    busy = true
                    val entered = legacyPhrase
                    scope.launch {
                        val words = withContext(Dispatchers.IO) {
                            val dictionary = VaultWords.get(context)
                            val copy = verified.second.saveRecoveryCopy(verified.first, entered, dictionary)
                                ?: return@withContext null
                            if (VaultFiles.writeRecoveryCopy(context, root, verified.first, copy)) {
                                verified.second.readRecoveryCopy(copy, dictionary)
                            } else emptyList()
                        }
                        busy = false
                        when {
                            words == null -> error = R.string.vault_phrase_wrong
                            words.isEmpty() -> error = R.string.vault_settings_failed
                            else -> {
                                phrase = words
                                legacyPhrase = ""
                                legacyVault = null
                            }
                        }
                    }
                }
            },
        ) {
            VaultSecretField(legacyPhrase, { legacyPhrase = it; error = null }, label = stringResource(R.string.vault_phrase_label), recovery = true, enabled = !busy)
            if (busy) VaultVerificationProgress(recovery = true)
            VaultError(error)
        }
        return
    }

    SheetDialog(
        title = stringResource(action.title),
        onDismiss = dismiss,
        properties = secureVaultDialog,
        foot = {
            ConfirmButtons(stringResource(R.string.vault_continue), dismiss, enabled = !busy && password.isNotEmpty()) {
                error = if (action == VaultManagement.PASSWORD) newPasswordError(newPassword, repeat) else null
                if (error == null) {
                    val current = password.toCharArray()
                    val replacement = newPassword.toCharArray()
                    password = ""
                    newPassword = ""
                    repeat = ""
                    busy = true
                    scope.launch {
                        var waitingForFingerprint = false
                        try {
                            val file = withContext(Dispatchers.IO) { VaultFiles.readKeyFile(context, root) }
                            if (file == null) {
                                error = R.string.vault_missing_keys
                                return@launch
                            }
                            verifying = true
                            val vault = withContext(Dispatchers.Default) { runCatching { Vault.unlock(file, current) }.getOrNull() }
                            verifying = false
                            if (vault == null) {
                                error = R.string.vault_wrong_password
                                return@launch
                            }
                            try {
                                when (action) {
                                    VaultManagement.PASSWORD -> {
                                        val updated = withContext(Dispatchers.Default) { vault.changePassword(file, replacement) }
                                        if (withContext(Dispatchers.IO) { VaultFiles.changePassword(context, root, file, updated) }) close()
                                        else error = R.string.vault_settings_failed
                                    }
                                    VaultManagement.RECOVERY -> {
                                        val copy = withContext(Dispatchers.IO) { VaultFiles.readRecoveryCopy(context, root) }
                                        if (copy == null) {
                                            legacyVault = file to vault
                                        } else {
                                            phrase = withContext(Dispatchers.Default) {
                                                runCatching { vault.readRecoveryCopy(copy, VaultWords.get(context)) }.getOrNull()
                                            }
                                            if (phrase == null) legacyVault = file to vault
                                        }
                                    }
                                    VaultManagement.FINGERPRINT -> {
                                        val activity = context.vaultActivity() ?: return@launch
                                        val id = VaultSettings.biometricId(file)
                                        val bytes = vault.exportKey()
                                        waitingForFingerprint = true
                                        BiometricVault.enrol(activity, id, bytes, activity.getString(R.string.vault_fingerprint_prompt)) { success ->
                                            bytes.fill(0)
                                            busy = false
                                            if (!active[0] && success) BiometricVault.forget(context, id)
                                            else if (success) close()
                                            else error = R.string.vault_biometric_failed
                                        }
                                        return@launch
                                    }
                                }
                            } finally {
                                if (legacyVault?.second !== vault) vault.close()
                            }
                        } finally {
                            current.fill('\u0000')
                            replacement.fill('\u0000')
                            if (!waitingForFingerprint) busy = false
                        }
                    }
                }
            }
        },
    ) {
        VaultSecretField(password, { password = it; error = null }, label = stringResource(R.string.vault_password), enabled = !busy)
        if (action == VaultManagement.PASSWORD) {
            VaultSecretField(newPassword, { newPassword = it; error = null }, label = stringResource(R.string.vault_recover_new_password), enabled = !busy)
            VaultSecretField(repeat, { repeat = it; error = null }, label = stringResource(R.string.vault_password_again), enabled = !busy)
            Text(stringResource(R.string.vault_change_password_old_copies), color = LocalPalette.current.textDim.toComposeColor(), fontSize = 13.sp)
        }
        if (verifying) VaultVerificationProgress()
        VaultError(error)
    }
}
