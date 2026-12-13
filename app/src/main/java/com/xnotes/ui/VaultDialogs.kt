package com.xnotes.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.crypt.Bip39
import com.xnotes.core.crypt.Vault
import com.xnotes.core.crypt.VaultKeyFile
import com.xnotes.platform.BiometricVault
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultSession
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A vault dialog the app is asking for. */
sealed class VaultPrompt {
    /** Unlock the vault, then open the note at [uri] ([name]) when there is one. */
    class Unlock(val uri: String?, val name: String?, val then: (() -> Unit)? = null) : VaultPrompt()

    /** Create the vault; [then] runs once it is open. */
    class Setup(val then: (() -> Unit)? = null) : VaultPrompt()
}

/** The 2048-word list, read once from the app's resources. */
private object Words {
    @Volatile private var cached: Bip39? = null

    fun get(context: Context): Bip39 = cached ?: synchronized(this) {
        cached ?: Bip39(context.resources.openRawResource(R.raw.bip39_english).bufferedReader().readLines().filter { it.isNotBlank() })
            .also { cached = it }
    }
}

private tailrec fun Context.activity(): Activity? = this as? Activity ?: (this as? ContextWrapper)?.baseContext?.activity()

/** Shows whichever vault dialog [Editor.vaultPrompt] asks for. */
@Composable
internal fun VaultHost(editor: Editor) {
    when (val prompt = editor.vaultPrompt) {
        is VaultPrompt.Setup -> VaultSetupDialog(editor, prompt)
        is VaultPrompt.Unlock -> VaultUnlockDialog(editor, prompt)
        null -> Unit
    }
}

@Composable
private fun VaultSetupDialog(editor: Editor, prompt: VaultPrompt.Setup) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var created by remember { mutableStateOf<List<String>?>(null) }
    var written by remember { mutableStateOf(false) }
    val close = { editor.vaultPrompt = null }

    val phrase = created
    if (phrase == null) {
        SheetDialog(
            title = stringResource(R.string.vault_setup_title),
            text = stringResource(R.string.vault_setup_text),
            onDismiss = close,
            foot = {
                ConfirmButtons(
                    stringResource(if (busy) R.string.vault_creating else R.string.vault_continue), close,
                    enabled = !busy && password.isNotEmpty(),
                ) {
                    when {
                        password.length < 8 -> error = R.string.vault_password_short
                        password != again -> error = R.string.vault_password_mismatch
                        else -> {
                            busy = true
                            scope.launch {
                                val made = withContext(Dispatchers.Default) { Vault.create(password.toCharArray(), Words.get(context)) }
                                val saved = withContext(Dispatchers.IO) {
                                    editor.browseRoot?.let { VaultFiles.writeKeyFile(context, it, made.keyFile) } ?: false
                                }
                                busy = false
                                if (saved) {
                                    VaultSession.unlocked(made.vault)
                                    created = made.recoveryPhrase
                                } else {
                                    made.vault.close()
                                    error = R.string.vault_failed_message
                                }
                            }
                        }
                    }
                }
            },
        ) {
            DialogField(password, { password = it; error = null }, label = stringResource(R.string.vault_password), password = true)
            DialogField(again, { again = it; error = null }, label = stringResource(R.string.vault_password_again), password = true, error = error?.let { stringResource(it) })
        }
    } else {
        val canFinger = remember { BiometricVault.available(context) }
        SheetDialog(
            title = stringResource(R.string.vault_phrase_title),
            text = stringResource(R.string.vault_phrase_text),
            onDismiss = {},
            properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            foot = {
                ConfirmButtons(stringResource(R.string.vault_done), {}, enabled = written) {
                    close()
                    prompt.then?.invoke()
                }
            },
        ) {
            val palette = LocalPalette.current
            // Three columns of eight, numbered, so they are easy to copy down in order.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (col in 0 until 3) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (i in col * 8 until col * 8 + 8) {
                            Text("${i + 1}. ${phrase[i]}", color = palette.text.toComposeColor(), fontSize = 15.sp)
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(written, { written = it })
                Text(stringResource(R.string.vault_phrase_written), color = palette.text.toComposeColor())
            }
            if (canFinger) {
                DialogButtons {
                    DialogButton(stringResource(R.string.vault_fingerprint_offer)) {
                        val activity = context.activity() ?: return@DialogButton
                        VaultSession.get()?.let { v ->
                            val key = v.exportKey()
                            BiometricVault.enrol(activity, key, activity.getString(R.string.vault_fingerprint_prompt)) { key.fill(0) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultUnlockDialog(editor: Editor, prompt: VaultPrompt.Unlock) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var phrase by remember { mutableStateOf("") }
    var recovering by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val close = { editor.vaultPrompt = null }
    val keyFile = remember { editor.browseRoot?.let { VaultFiles.readKeyFile(context, it) } }

    /** The vault opened: lock state is held, the dialog goes, and what was asked for goes ahead. */
    fun opened(vault: Vault) {
        VaultSession.unlocked(vault)
        close()
        prompt.then?.invoke()
        prompt.uri?.let { uri -> scope.launch { editor.openAsync(uri, prompt.name) } }
    }

    fun tryPassword(file: VaultKeyFile) {
        busy = true
        scope.launch {
            val vault = withContext(Dispatchers.Default) { runCatching { Vault.unlock(file, password.toCharArray()) }.getOrNull() }
            busy = false
            if (vault != null) opened(vault) else error = R.string.vault_wrong_password
        }
    }

    fun tryPhrase(file: VaultKeyFile) {
        busy = true
        scope.launch {
            val vault = withContext(Dispatchers.Default) { Vault.recover(file, phrase, Words.get(context)) }
            busy = false
            if (vault != null) opened(vault) else error = R.string.vault_phrase_wrong
        }
    }

    SheetDialog(
        title = stringResource(R.string.vault_unlock_title),
        text = if (keyFile == null) stringResource(R.string.vault_missing_keys)
        else prompt.name?.let { stringResource(R.string.vault_unlock_text, it) } ?: stringResource(R.string.vault_unlock_generic),
        onDismiss = close,
        foot = {
            if (keyFile != null) {
                ConfirmButtons(stringResource(R.string.vault_unlock), close, enabled = !busy && (if (recovering) phrase.isNotBlank() else password.isNotEmpty())) {
                    if (recovering) tryPhrase(keyFile) else tryPassword(keyFile)
                }
            }
        },
    ) {
        if (keyFile != null) {
            if (recovering) {
                DialogField(phrase, { phrase = it; error = null }, label = stringResource(R.string.vault_phrase_label), lines = 3, error = error?.let { stringResource(it) })
            } else {
                DialogField(password, { password = it; error = null }, label = stringResource(R.string.vault_password), password = true, autoFocus = true, error = error?.let { stringResource(it) })
                DialogButtons {
                    if (BiometricVault.enrolled(context)) {
                        DialogButton(stringResource(R.string.vault_use_fingerprint)) {
                            val activity = context.activity() ?: return@DialogButton
                            BiometricVault.unlock(activity, activity.getString(R.string.vault_fingerprint_prompt)) { key ->
                                if (key != null) {
                                    val vault = Vault.fromKey(key)
                                    key.fill(0)
                                    opened(vault)
                                }
                            }
                        }
                    }
                    DialogButton(stringResource(R.string.vault_forgot)) { recovering = true; error = null }
                }
            }
        }
    }
}
