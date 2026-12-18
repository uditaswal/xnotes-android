package com.xnotes.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.xnotes.R
import com.xnotes.core.crypt.Bip39
import com.xnotes.core.crypt.NewVault
import com.xnotes.core.crypt.Vault
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.BiometricVault
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultSession
import com.xnotes.platform.VaultSettings
import com.xnotes.ui.glass.glass
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class VaultPrompt {
    class Unlock(val uri: String?, val name: String?, val then: (() -> Unit)? = null) : VaultPrompt()
    class Setup(val then: (() -> Unit)? = null) : VaultPrompt()
    internal class RecoverPdf(val root: String, val uri: String, val name: String) : VaultPrompt()
    internal class RemoveFolderLock(val confirm: () -> Unit) : VaultPrompt()
    internal class Manage(val action: VaultManagement) : VaultPrompt()
}

internal object VaultWords {
    @Volatile private var cached: Bip39? = null

    fun get(context: Context): Bip39 = cached ?: synchronized(this) {
        cached ?: context.resources.openRawResource(R.raw.bip39_english).bufferedReader().use {
            Bip39(it.readLines().filter(String::isNotBlank))
        }.also { cached = it }
    }
}

internal tailrec fun Context.vaultActivity(): Activity? =
    this as? Activity ?: (this as? ContextWrapper)?.baseContext?.vaultActivity()

internal val secureVaultDialog = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)

@Composable
internal fun VaultHost(editor: Editor, leaveNote: () -> Unit) {
    val secondary = editor.secondary
    val owner = if (editor.vaultPrompt == null && secondary != null && secondary.vaultPrompt != null) secondary else editor
    val prompt = owner.vaultPrompt
    val root = editor.browseRoot
    val unlockedRoot by VaultSession.unlockedRoot.collectAsState()
    val generation by VaultSession.sessionGeneration.collectAsState()
    val sheet = editor.sheetOpen?.toString() ?: secondary?.sheetOpen?.toString()
    val visible = if (editor.tabs.home) listOfNotNull(sheet) else listOfNotNull(
        sheet,
        editor.shownUri.takeIf { editor.noteOpen },
        secondary?.takeIf { it.noteOpen }?.shownUri,
    )
    val status = rememberVaultProtectedDocuments(editor, visible)
    val protected = status.protected.filter { it in visible }
    val revoked = listOfNotNull(editor, secondary).firstOrNull {
        it.noteOpen && VaultPdfOwners.revoked(it.state.document)
    }?.state?.document?.path
    LaunchedEffect(generation, revoked) {
        editor.suspendRevokedVaultPdf()
        secondary?.suspendRevokedVaultPdf()
    }
    val covered = revoked ?: protected.firstOrNull { unlockedRoot == null || VaultFiles.treeOf(Uri.parse(it)) != unlockedRoot }
    // The password state is not observable, so the titles are read: a newly opened note recomposes this.
    editor.title
    secondary?.title
    val sensitive = unlockedRoot != null || editor.holdsPasswordPdf || secondary?.holdsPasswordPdf == true ||
        VaultPdfOwners.contains(editor.state.document) || secondary?.let { VaultPdfOwners.contains(it.state.document) } == true
    VaultNoteLifecycle(root, protected.firstOrNull(), visible, status.checked == visible, sensitive)
    val visiblePrompt = if (revoked != null) null else prompt
    key(root, visiblePrompt) {
        when (visiblePrompt) {
            is VaultPrompt.Setup -> if (root != null) VaultSetupDialog(owner, root, visiblePrompt)
            is VaultPrompt.RecoverPdf -> VaultPdfRecoveryDialog(owner, visiblePrompt) { owner.vaultPrompt = null }
            is VaultPrompt.Unlock -> {
                val tree = visiblePrompt.uri?.let { VaultFiles.treeOf(Uri.parse(it)) } ?: root
                VaultLockScreen(tree, visiblePrompt.name, { owner.vaultPrompt = null }, stillActive = { owner.vaultPrompt === visiblePrompt }) {
                    owner.vaultPrompt = null
                    visiblePrompt.then?.invoke() ?: visiblePrompt.uri?.let { editor.tabs.open(it, visiblePrompt.name) }
                }
            }
            is VaultPrompt.RemoveFolderLock -> {
                val close = { owner.vaultPrompt = null }
                SheetDialog(
                    title = stringResource(R.string.vault_unlock_note),
                    text = stringResource(R.string.vault_remove_folder_warning),
                    onDismiss = close,
                    properties = secureVaultDialog,
                    foot = {
                        ConfirmButtons(stringResource(R.string.vault_unlock_note), close) {
                            close()
                            visiblePrompt.confirm()
                        }
                    },
                ) {}
            }
            is VaultPrompt.Manage -> if (root != null) VaultManageDialog(root, visiblePrompt.action) { owner.vaultPrompt = null }
            null -> if (covered != null) {
                key(covered) {
                    val name by produceState<String?>(null, covered) {
                        value = withContext(Dispatchers.IO) { editor.displayNameOf(covered) }
                    }
                    VaultLockScreen(
                        VaultFiles.treeOf(Uri.parse(covered)) ?: root,
                        name,
                        onDismiss = {
                            editor.sheetOpen = null
                            secondary?.sheetOpen = null
                            leaveNote()
                        },
                        stillActive = { editor.browseRoot == root },
                        onOpened = { if (revoked == covered) leaveNote() },
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultSetupDialog(editor: Editor, root: String, prompt: VaultPrompt.Setup) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var made by remember { mutableStateOf<NewVault?>(null) }
    val pending = made
    val canFingerprint = remember(context) { BiometricVault.available(context) }
    var step by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf(false) }
    val close = { if (!busy) editor.vaultPrompt = null }

    DisposableEffect(pending) {
        onDispose { pending?.vault?.close() }
    }

    if (pending == null) {
        SheetDialog(
            title = stringResource(R.string.vault_setup_title),
            text = stringResource(R.string.vault_setup_text),
            onDismiss = close,
            properties = secureVaultDialog,
            foot = {
                ConfirmButtons(stringResource(if (busy) R.string.vault_creating else R.string.vault_continue), close, enabled = !busy && password.isNotEmpty()) {
                    error = newPasswordError(password, again)
                    if (error == null) {
                        val secret = password.toCharArray()
                        password = ""
                        again = ""
                        busy = true
                        scope.launch {
                            made = withContext(Dispatchers.Default) {
                                try {
                                    runCatching { Vault.create(secret, VaultWords.get(context)) }.getOrNull()
                                } finally {
                                    secret.fill('\u0000')
                                }
                            }
                            busy = false
                            if (made == null) error = R.string.vault_settings_failed
                            else step = if (canFingerprint) 1 else 2
                        }
                    }
                }
            },
        ) {
            VaultSecretField(password, { password = it; error = null }, label = stringResource(R.string.vault_password), enabled = !busy)
            VaultSecretField(again, { again = it; error = null }, label = stringResource(R.string.vault_password_again), enabled = !busy, error = error?.let { stringResource(it) })
        }
        return
    }

    val id = remember(pending) { VaultSettings.biometricId(pending.keyFile) }
    DisposableEffect(id) {
        onDispose { if (!saved && BiometricVault.hasEnrollment(context, id)) BiometricVault.forget(context, id) }
    }
    when (step) {
        1 -> SheetDialog(
            title = stringResource(R.string.vault_fingerprint_offer),
            onDismiss = close,
            properties = secureVaultDialog,
            foot = {
                DialogButtons {
                    DialogButton(stringResource(R.string.vault_skip), enabled = !busy) { step = 2 }
                    DialogButton(stringResource(R.string.vault_enable_fingerprint), ButtonKind.CONFIRM, enabled = !busy) {
                        val activity = context.vaultActivity() ?: return@DialogButton
                        busy = true
                        val secret = pending.vault.exportKey()
                        BiometricVault.enrol(activity, id, secret, activity.getString(R.string.vault_fingerprint_prompt)) { ok ->
                            secret.fill(0)
                            busy = false
                            if (editor.vaultPrompt !== prompt) {
                                BiometricVault.forget(context, id)
                            } else if (ok) {
                                error = null
                                step = 2
                            } else error = R.string.vault_biometric_failed
                        }
                    }
                }
            },
        ) { VaultError(error) }

        2 -> SheetDialog(
            title = stringResource(R.string.vault_phrase_title),
            text = stringResource(R.string.vault_phrase_text),
            onDismiss = close,
            properties = secureVaultDialog,
            foot = {
                ConfirmButtons(stringResource(R.string.vault_verify), close) { step = 3 }
            },
        ) { VaultPhrase(pending.recoveryPhrase) }

        3 -> VaultVerifyWords(pending.recoveryPhrase, busy, error, close, onBack = { step = 2 }) {
            val ticket = VaultSession.ticket()
            busy = true
            error = null
            scope.launch {
                val stored = withContext(Dispatchers.IO) { VaultFiles.create(context, root, pending) }
                busy = false
                if (!stored) {
                    error = R.string.vault_settings_failed
                } else {
                    saved = true
                    val secret = pending.vault.exportKey()
                    val session = Vault.fromKey(secret)
                    secret.fill(0)
                    val opened = VaultSession.unlocked(root, session, ticket)
                    editor.invalidateExplorerTree()
                    close()
                    if (opened) prompt.then?.invoke()
                }
            }
        }
    }
}

@Composable
private fun VaultVerifyWords(
    phrase: List<String>,
    busy: Boolean,
    saveError: Int?,
    close: () -> Unit,
    onBack: () -> Unit,
    onVerified: () -> Unit,
) {
    val indices = remember(phrase) {
        val random = SecureRandom()
        List(3) { it * 8 + random.nextInt(8) }
    }
    var answers by remember { mutableStateOf(List(3) { "" }) }
    var mismatch by remember { mutableStateOf(false) }
    SheetDialog(
        title = stringResource(R.string.vault_verify_title),
        text = stringResource(R.string.vault_verify_text),
        onDismiss = close,
        properties = secureVaultDialog,
        foot = {
            DialogButtons {
                DialogButton(stringResource(R.string.vault_see_words), enabled = !busy, onClick = onBack)
                DialogButton(stringResource(R.string.vault_done), ButtonKind.CONFIRM, !busy && answers.all(String::isNotBlank)) {
                    mismatch = indices.indices.any { !answers[it].trim().equals(phrase[indices[it]], ignoreCase = true) }
                    if (!mismatch) onVerified()
                }
            }
        },
    ) {
        for ((position, index) in indices.withIndex()) {
            VaultSecretField(
                answers[position],
                { word -> answers = answers.toMutableList().also { it[position] = word }; mismatch = false },
                label = stringResource(R.string.vault_word_number, index + 1),
                enabled = !busy,
            )
        }
        VaultError(if (mismatch) R.string.vault_verify_error else saveError)
    }
}

@Composable
internal fun VaultPhrase(phrase: List<String>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (col in 0 until 3) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in col * 8 until col * 8 + 8) {
                    Text("${i + 1}. ${phrase[i]}", color = LocalPalette.current.text.toComposeColor(), fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
internal fun VaultError(error: Int?) {
    if (error != null) Text(stringResource(error), color = LocalPalette.current.danger.toComposeColor(), fontSize = 14.sp)
}

internal fun newPasswordError(password: String, repeat: String): Int? = when {
    password.length < 8 -> R.string.vault_password_short
    password != repeat -> R.string.vault_password_mismatch
    else -> null
}

@Composable
private fun VaultLockScreen(
    root: String?,
    name: String?,
    onDismiss: () -> Unit,
    stillActive: () -> Boolean,
    onOpened: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var phrase by remember { mutableStateOf("") }
    var recovering by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    val state by produceState<VaultKeyStatus>(VaultKeyStatus.Loading, root) {
        value = withContext(Dispatchers.IO) { VaultKeyStatus.read(context, root) }
    }
    val file = (state as? VaultKeyStatus.Ready)?.file
    val close = { if (!busy) onDismiss() }
    fun opened(vault: Vault, ticket: Long) {
        if (root == null || !stillActive()) {
            vault.close()
        } else if (VaultSession.unlocked(root, vault, ticket)) {
            onOpened()
        }
    }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        Box(
            Modifier.fillMaxSize().background(palette.desk.toComposeColor()).imePadding().padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.widthIn(max = 440.dp).fillMaxWidth()
                    .glass(MaterialTheme.shapes.large, sheet = true)
                    .verticalScroll(rememberScrollState()).padding(22.dp).testTag("vault-lock-screen"),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(XnotesIcons.lock, null, Modifier.size(24.dp), tint = palette.accent.toComposeColor())
                Text(stringResource(R.string.vault_unlock_title), color = palette.text.toComposeColor(), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                if (name != null) Text(DocumentKind.stripSuffix(name), color = palette.text.toComposeColor(), fontSize = 16.sp)
                if (file == null) {
                    Text(
                        stringResource(if (state == VaultKeyStatus.Loading) R.string.loading else R.string.vault_missing_keys),
                        color = palette.textDim.toComposeColor(),
                    )
                    SheetButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), onClick = close)
                } else {
                    if (recovering) {
                        VaultSecretField(phrase, { phrase = it; error = null }, label = stringResource(R.string.vault_phrase_label), recovery = true, enabled = !busy)
                    } else {
                        VaultSecretField(password, { password = it; error = null }, label = stringResource(R.string.vault_password), enabled = !busy)
                    }
                    if (verifying) VaultVerificationProgress(recovering)
                    VaultError(error)
                    ConfirmButtons(
                        stringResource(R.string.vault_unlock), close,
                        enabled = !busy && (if (recovering) phrase.isNotBlank() else password.isNotEmpty()),
                    ) {
                        val ticket = VaultSession.ticket()
                        val recovery = phrase
                        val secret = password.toCharArray()
                        val usePhrase = recovering
                        password = ""
                        busy = true
                        verifying = true
                        error = null
                        scope.launch {
                            val vault = withContext(Dispatchers.Default) {
                                try {
                                    runCatching {
                                        if (usePhrase) Vault.recover(file, recovery, VaultWords.get(context))
                                        else Vault.unlock(file, secret)
                                    }.getOrNull()
                                } finally {
                                    secret.fill('\u0000')
                                }
                            }
                            verifying = false
                            busy = false
                            if (vault != null) opened(vault, ticket)
                            else error = if (usePhrase) R.string.vault_phrase_wrong else R.string.vault_wrong_password
                        }
                    }
                    val id = remember(file) { VaultSettings.biometricId(file) }
                    if (!recovering && BiometricVault.enrolled(context, id)) {
                        SheetButton(stringResource(R.string.vault_use_fingerprint), Modifier.fillMaxWidth(), enabled = !busy) {
                            val activity = context.vaultActivity() ?: return@SheetButton
                            val ticket = VaultSession.ticket()
                            busy = true
                            BiometricVault.unlock(activity, id, activity.getString(R.string.vault_fingerprint_prompt)) { bytes ->
                                busy = false
                                if (bytes == null) error = R.string.vault_biometric_failed
                                else {
                                    val vault = Vault.fromKey(bytes)
                                    bytes.fill(0)
                                    opened(vault, ticket)
                                }
                            }
                        }
                    }
                    SheetButton(
                        stringResource(if (recovering) R.string.vault_use_password else R.string.vault_forgot),
                        Modifier.fillMaxWidth(), enabled = !busy,
                    ) {
                        recovering = !recovering
                        password = ""
                        phrase = ""
                        error = null
                    }
                }
            }
        }
    }
}
