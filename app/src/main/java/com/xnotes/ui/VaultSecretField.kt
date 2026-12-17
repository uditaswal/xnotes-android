package com.xnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** A private field with an explicit, temporary way to inspect its contents. */
@Composable
internal fun VaultSecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    recovery: Boolean = false,
    enabled: Boolean = true,
    error: String? = null,
) {
    var visible by remember(enabled) { mutableStateOf(false) }
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
            ToolbarIcon(
                if (visible) XnotesIcons.eyeOff else XnotesIcons.eye,
                stringResource(if (visible) R.string.vault_hide_secret else R.string.vault_show_secret),
                enabled = enabled,
                onClick = { visible = !visible },
            )
        }
        DialogField(
            value, onValueChange, error = error, lines = if (recovery) 3 else 1,
            password = true, showPassword = visible, secret = recovery, enabled = enabled,
        )
    }
}

/** Shows the work underway while vault credentials are checked off the UI thread. */
@Composable
internal fun VaultVerificationProgress(recovery: Boolean = false) {
    val palette = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), color = palette.accent.toComposeColor(), strokeWidth = 2.dp)
        Text(
            stringResource(if (recovery) R.string.vault_verifying_phrase else R.string.vault_verifying_password),
            color = palette.textDim.toComposeColor(), fontSize = 14.sp,
        )
    }
}
