package com.xnotes.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xnotes.ui.theme.LocalPalette
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.xnotes.ui.theme.toComposeColor
import com.xnotes.R
import com.xnotes.core.pdf.PdfPasswordRules
import com.xnotes.platform.PdfPassword
import com.xnotes.platform.PdfProtection
import com.xnotes.platform.VaultSession
import com.xnotes.ui.icons.XnotesIcons

@Composable
internal fun PdfPasswordHost(editor: Editor) {
    val request = editor.pdfPasswordRequest
    if (request != null) key(request) {
        var password by remember { mutableStateOf("") }
        var show by remember(request.verifying) { mutableStateOf(false) }
        var rememberOnDevice by remember { mutableStateOf(false) }
        val vaultLocked = request.usesVault && VaultSession.unlockedRoot.value == null
        val cancel: () -> Unit = { request.answer.complete(null) }
        val submit: () -> Unit = {
            if (PdfPasswordRules.canOpen(password)) request.submit(PdfPasswordEntry(password, rememberOnDevice))
        }
        if (editor.vaultPrompt == null) SheetDialog(
            title = stringResource(R.string.pdf_password_open_title),
            onDismiss = { if (!request.verifying) cancel() },
            action = { if (!request.verifying) PdfPasswordVisibility(show) { show = !show } },
            foot = {
                DialogButtons {
                    DialogButton(stringResource(R.string.cancel), enabled = !request.verifying, onClick = cancel)
                    DialogButton(stringResource(R.string.open), ButtonKind.CONFIRM, !request.verifying && PdfPasswordRules.canOpen(password)) { submit() }
                }
            },
        ) {
            DialogField(
                password, { password = it }, label = stringResource(R.string.pdf_password_open_label),
                error = if (request.failed && password.isEmpty()) stringResource(R.string.pdf_password_incorrect) else null,
                autoFocus = true, onDone = submit, password = true, showPassword = show, enabled = !request.verifying,
            )
            if (request.verifying) Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                val palette = LocalPalette.current
                CircularProgressIndicator(Modifier.size(18.dp), color = palette.accent.toComposeColor(), strokeWidth = 2.dp)
                Text(stringResource(R.string.pdf_password_verifying), color = palette.textDim.toComposeColor())
            }
            PanelSwitch(stringResource(R.string.pdf_password_remember), rememberOnDevice, enabled = !vaultLocked && !request.verifying) {
                rememberOnDevice = it
            }
            // Without a vault the remembered password is kept by the device alone: say what that means.
            if (rememberOnDevice && !request.usesVault) {
                androidx.compose.material3.Text(
                    stringResource(R.string.pdf_password_remember_no_vault),
                    color = com.xnotes.ui.theme.LocalPalette.current.textDim.toComposeColor(),
                    fontSize = 13.sp,
                )
            }
            if (vaultLocked && !request.verifying) DialogButtons {
                DialogButton(stringResource(R.string.vault_unlock)) {
                    editor.vaultPrompt = VaultPrompt.Unlock(null, null, request.retryRemembered)
                }
            }
        }
    }
    val save = editor.pdfPasswordSaveRequest
    if (save != null && save.document === editor.state.document) key(save) {
        PdfPasswordSaveDialog(save.protection, save.cancel, save.complete)
    }
}

private enum class PdfPasswordSaveChoice(val label: Int) {
    KEEP(R.string.pdf_password_keep),
    REMOVE(R.string.pdf_password_remove),
    CHANGE(R.string.pdf_password_change),
}

@Composable
private fun PdfPasswordSaveDialog(
    current: PdfProtection, onDismiss: () -> Unit, onSave: (PdfProtection?) -> Unit,
) {
    val canKeep = remember(current) { PdfPassword.validate(current.password, current.owner) }
    var choice by remember { mutableStateOf(if (canKeep) PdfPasswordSaveChoice.KEEP else PdfPasswordSaveChoice.CHANGE) }
    var password by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val changing = choice == PdfPasswordSaveChoice.CHANGE
    val valid = remember(password, current) { PdfPassword.validate(password, current.owner) }
    SheetDialog(
        title = stringResource(R.string.pdf_password_save_title),
        onDismiss = onDismiss,
        action = { if (changing) PdfPasswordVisibility(show) { show = !show } },
        foot = {
            ConfirmButtons(stringResource(R.string.save), onDismiss, enabled = !changing || valid) {
                onSave(when (choice) {
                    PdfPasswordSaveChoice.KEEP -> current
                    PdfPasswordSaveChoice.REMOVE -> null
                    PdfPasswordSaveChoice.CHANGE -> PdfProtection(password, current.permissions, current.owner)
                })
            }
        },
    ) {
        for (option in PdfPasswordSaveChoice.entries) {
            DialogButtons {
                DialogButton(
                    stringResource(option.label),
                    kind = if (choice == option) ButtonKind.CONFIRM else ButtonKind.CHOICE,
                    enabled = option != PdfPasswordSaveChoice.KEEP || canKeep,
                ) { choice = option }
            }
        }
        if (changing) DialogField(
            password, { password = it }, label = stringResource(R.string.pdf_password_new),
            error = if (password.isNotEmpty() && !valid) stringResource(R.string.pdf_password_invalid) else null,
            password = true, showPassword = show,
        )
    }
}

internal class PdfPasswordOutputRequest(
    val title: Int,
    val initial: PdfProtection?,
    val cancel: () -> Unit = {},
    val complete: (PdfProtection?) -> Unit,
)

@Composable
internal fun PdfPasswordOutputDialog(
    request: PdfPasswordOutputRequest, onDismiss: () -> Unit, forceProtection: Boolean = false,
    confirm: Int = R.string.pdf_password_continue,
) {
    val initial = request.initial
    var protect by remember { mutableStateOf(forceProtection || initial != null) }
    var password by remember { mutableStateOf(initial?.password.orEmpty()) }
    var owner by remember { mutableStateOf(initial?.owner.orEmpty()) }
    var print by remember { mutableStateOf(initial == null || (initial.permissions and 4) != 0) }
    var copy by remember { mutableStateOf(initial == null || (initial.permissions and 16) != 0) }
    val samePermissions = initial != null && print == ((initial.permissions and 4) != 0) &&
        copy == ((initial.permissions and 16) != 0)
    val needsOwner = (!print || !copy) && !samePermissions
    val valid = remember(password, owner) { PdfPassword.validate(password, owner.takeIf { it.isNotEmpty() }) }
    val canSave = !protect || (valid && (!needsOwner || owner.isNotEmpty()))
    val cancel = { onDismiss(); request.cancel() }
    SheetDialog(
        title = stringResource(request.title),
        onDismiss = cancel,
        foot = {
            ConfirmButtons(stringResource(confirm), cancel, enabled = canSave) {
                onDismiss()
                request.complete(if (protect) PdfProtection(
                    password,
                    if (samePermissions) requireNotNull(initial).permissions else PdfPasswordRules.permissions(print, copy),
                    owner.takeIf { it.isNotEmpty() },
                ) else null)
            }
        },
    ) {
        if (!forceProtection) PanelSwitch(stringResource(R.string.pdf_password_switch), protect) { protect = it }
        if (protect) {
            PdfOutputSecretField(
                password, { password = it }, label = stringResource(R.string.pdf_password_open_label),
                error = if (password.isNotEmpty() && !valid && owner.isEmpty()) stringResource(R.string.pdf_password_invalid) else null,
            )
            PanelSwitch(stringResource(R.string.pdf_password_print), print) { print = it }
            PanelSwitch(stringResource(R.string.pdf_password_copy), copy) { copy = it }
            if (needsOwner || owner.isNotEmpty()) PdfOutputSecretField(
                owner, { owner = it }, label = stringResource(R.string.pdf_password_owner),
                error = if (owner.isNotEmpty() && password.isNotEmpty() && !valid) stringResource(R.string.pdf_password_invalid) else null,
            )
        }
    }
}

/** Each output password can be inspected independently. */
@Composable
private fun PdfOutputSecretField(
    value: String, onValueChange: (String) -> Unit, label: String, error: String?,
) {
    var show by remember { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = LocalPalette.current.textDim.toComposeColor(), fontSize = 12.sp)
            PdfPasswordVisibility(show) { show = !show }
        }
        DialogField(value, onValueChange, error = error, password = true, showPassword = show)
    }
}

@Composable
private fun PdfPasswordVisibility(show: Boolean, onToggle: () -> Unit) {
    ToolbarIcon(
        if (show) XnotesIcons.eyeOff else XnotesIcons.eye,
        stringResource(if (show) R.string.pdf_password_hide else R.string.pdf_password_show),
        onClick = onToggle,
    )
}

@Composable
internal fun PdfPasswordTool(editor: Editor, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val doc = remember(editor) { editor.state.document }
    var chosen by remember { mutableStateOf<PdfProtection?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val protection = chosen
        chosen = null
        if (uri != null && protection != null && editor.state.document === doc) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            editor.savePdfAs(uri.toString(), editor.displayNameOf(uri.toString()) ?: "${editor.title}.pdf", protection)
        }
        onDismiss()
    }
    if (chosen != null) return
    val current = PdfPasswordSessions[doc]?.protection
    if (!PdfPassword.available) {
        SheetDialog(
            title = stringResource(R.string.pdf_password_protect),
            text = stringResource(R.string.pdf_password_unavailable),
            onDismiss = onDismiss,
            foot = { DialogButtons { DialogButton(stringResource(R.string.cancel), onClick = onDismiss) } },
        )
    } else if (current != null && editor.openIsPdf) {
        PdfPasswordSaveDialog(current, onDismiss) {
            onDismiss()
            if (editor.state.document === doc) editor.changePdfProtection(it)
        }
    } else {
        val request = PdfPasswordOutputRequest(R.string.pdf_password_protect, null, cancel = onDismiss) { protection ->
            if (protection != null && editor.state.document === doc) {
                if (editor.openIsPdf) {
                    onDismiss()
                    editor.changePdfProtection(protection)
                } else {
                    chosen = protection
                    picker.launch("${editor.title}.pdf")
                }
            } else onDismiss()
        }
        PdfPasswordOutputDialog(
            request, onDismiss = {}, forceProtection = true,
            confirm = if (editor.openIsPdf) R.string.save else R.string.pdf_password_continue,
        )
    }
}
