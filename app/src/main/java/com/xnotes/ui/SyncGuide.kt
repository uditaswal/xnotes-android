package com.xnotes.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.xnotes.R

/** A button that opens the short guide to syncing the notes folder with another device. */
@Composable
internal fun SyncGuideButton() {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.sync_guide_button)) }
    if (open) {
        SheetDialog(
            title = stringResource(R.string.sync_guide_title),
            onDismiss = { open = false },
            text = stringResource(R.string.sync_guide_body),
            action = { DialogButton(stringResource(R.string.sync_guide_close)) { open = false } },
        )
    }
}
