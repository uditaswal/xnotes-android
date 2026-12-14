package com.xnotes.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.model.StickyItem
import com.xnotes.settings.MaterialColourMode
import com.xnotes.settings.Preferences
import com.xnotes.ui.theme.MaterialColors
import com.xnotes.ui.theme.Palette
import com.xnotes.ui.theme.XnotesTheme
import com.xnotes.ui.theme.dynamicMaterialColors

@Composable
internal fun StickyQuickCapture(
    prefs: Preferences,
    onDismiss: () -> Unit,
    save: (String, (Boolean) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val dark = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val submit = {
        if (!busy && text.isNotBlank()) {
            busy = true
            failed = false
            save(text) { ok -> busy = false; failed = !ok }
        }
    }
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
    XnotesTheme(palette) {
        val dismiss = { if (!busy) onDismiss() }
        SheetDialog(
            title = stringResource(R.string.sticky_widget_quick),
            onDismiss = dismiss,
            foot = { ConfirmButtons(stringResource(R.string.save), dismiss, enabled = !busy && text.isNotBlank(), onConfirm = submit) },
        ) {
            DialogField(
                text, { if (!busy && it.length <= StickyItem.MAX_TEXT) text = it },
                placeholder = stringResource(R.string.sticky_text_hint), lines = 4, autoFocus = true,
                error = if (failed) stringResource(R.string.sticky_widget_save_failed) else null,
            )
        }
    }
}
