package com.xnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.inbox.InboxEntry
import com.xnotes.platform.InboxChoices
import com.xnotes.platform.InboxTarget
import com.xnotes.platform.SharedPayload
import com.xnotes.settings.MaterialColourMode
import com.xnotes.settings.Preferences
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.MaterialColors
import com.xnotes.ui.theme.Palette
import com.xnotes.ui.theme.XnotesTheme
import com.xnotes.ui.theme.dynamicMaterialColors
import com.xnotes.ui.theme.toComposeColor

/**
 * The compact sheet shown when another app shares into xnotes: where to put it, an optional
 * comment and Save. It stands in for a full launch of the app, so [onSave] gets the choices and
 * whether to open the result afterwards, and the host closes the sheet when the save is done.
 */
@Composable
internal fun ShareTargetSheet(
    prefs: Preferences,
    payload: SharedPayload,
    choices: InboxChoices?,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (target: InboxTarget, comment: String, imagesAsPdf: Boolean, open: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val dark = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    val palette = remember(prefs, dark) {
        val appearance = if (prefs.uiAppearance == "system") (if (dark) "dark" else "light") else prefs.uiAppearance
        val night = appearance != "light"
        val colors = when (prefs.materialMode) {
            MaterialColourMode.CUSTOM -> MaterialColors.seeded(prefs.materialAccent, night, prefs.materialStyle, prefs.materialSurface, prefs.materialContrast)
            MaterialColourMode.SYSTEM -> dynamicMaterialColors(context, dark = night)
                ?: MaterialColors.seeded(Preferences.DEFAULT_MATERIAL_ACCENT, night, surfaceSeed = Preferences.DEFAULT_MATERIAL_SURFACE)
        }
        Palette.material(appearance, colors)
    }
    XnotesTheme(palette) { ShareTargetContent(payload, choices, busy, error, onDismiss, onSave) }
}

@Composable
private fun ShareTargetContent(
    payload: SharedPayload,
    choices: InboxChoices?,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (InboxTarget, String, Boolean, Boolean) -> Unit,
) {
    val colors = LocalPalette.current
    var picked by remember { mutableStateOf<InboxTarget>(InboxTarget.Inbox) }
    var comment by rememberSaveable { mutableStateOf("") }
    var combine by rememberSaveable { mutableStateOf(payload.images.size > 1) }
    val dismiss = { if (!busy) onDismiss() }
    val filesOnly = payload.onlyPdfs
    SheetDialog(
        title = stringResource(R.string.share_in_title),
        text = shareSummary(payload).ifEmpty { null },
        onDismiss = dismiss,
        foot = {
            // Saving can take a moment for big pictures; show that it is under way, not just greyed buttons.
            if (busy) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator(
                        Modifier.size(22.dp), color = colors.accent.toComposeColor(), strokeWidth = 2.dp,
                    )
                }
            }
            if (filesOnly) {
                DialogButtons {
                    DialogButton(stringResource(R.string.share_in_just_save), enabled = !busy) { onSave(picked, comment, combine, false) }
                    DialogButton(stringResource(R.string.share_in_open_now), ButtonKind.CONFIRM, !busy) { onSave(picked, comment, combine, true) }
                }
            } else {
                ConfirmButtons(stringResource(R.string.save), dismiss, enabled = !busy) { onSave(picked, comment, combine, false) }
            }
        },
    ) {
        Text(
            stringResource(R.string.share_in_destination),
            color = colors.textDim.toComposeColor(),
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 4.dp),
        )
        Column(Modifier.fillMaxWidth().testTag("share-destinations"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DestinationRow(
                if (filesOnly) stringResource(R.string.share_in_notes_folder) else stringResource(R.string.share_in_inbox),
                picked == InboxTarget.Inbox,
                !busy,
            ) { picked = InboxTarget.Inbox }
            choices?.folders?.forEach { folder ->
                DestinationRow(stringResource(R.string.share_in_folder, folder.name), picked == folder, !busy) { picked = folder }
            }
            if (!filesOnly) choices?.notes?.forEach { note ->
                DestinationRow(stringResource(R.string.share_in_note, note.name), picked == note, !busy) { picked = note }
            }
        }
        if (payload.images.size > 1) {
            PanelSwitch(stringResource(R.string.share_in_combine_pdf), combine, enabled = !busy) { combine = it }
        }
        DialogField(
            comment, { if (!busy && it.length <= MAX_COMMENT) comment = it },
            placeholder = stringResource(R.string.share_in_comment_hint), lines = 2,
            error = error,
        )
    }
}

@Composable
private fun DestinationRow(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    SheetButton(
        label,
        Modifier.fillMaxWidth(),
        if (selected) ButtonKind.CHOICE else ButtonKind.PLAIN,
        enabled,
        onClick,
    )
}

@Composable
private fun shareSummary(payload: SharedPayload): String {
    val parts = buildList {
        if (!payload.text.isNullOrBlank()) {
            add(stringResource(if (InboxEntry.isLink(payload.text)) R.string.share_in_link_summary else R.string.share_in_text_summary))
        }
        val pictures = payload.images.size
        if (pictures > 0) add(pluralStringResource(R.plurals.share_in_pictures, pictures, pictures))
        val pdfs = payload.pdfs.size
        if (pdfs > 0) add(pluralStringResource(R.plurals.share_in_pdfs, pdfs, pdfs))
    }
    return parts.joinToString(" · ")
}

private const val MAX_COMMENT = 2000
