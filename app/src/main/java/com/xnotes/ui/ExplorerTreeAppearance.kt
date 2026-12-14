package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.Rgba
import com.xnotes.core.util.NavPanelColors
import com.xnotes.core.util.NavPanelMode
import com.xnotes.core.util.navPanelColors
import com.xnotes.settings.Preferences
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** The colours the navigation panel draws with, from the Preferences choice and the app theme. */
@Composable
internal fun rememberNavPanelColors(prefs: Preferences): NavPanelColors {
    val palette = LocalPalette.current
    return remember(prefs.navPanel, prefs.navPanelCustom, palette.surface) {
        navPanelColors(NavPanelMode.fromId(prefs.navPanel), Rgba.fromArgb(prefs.navPanelCustom), palette.surface)
    }
}

/** Preferences → Appearance → Navigation panel: Black, Graphite, Follow theme or a picked colour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NavPanelPreference(prefs: Preferences, update: (Preferences) -> Unit) {
    val palette = LocalPalette.current
    val mode = NavPanelMode.fromId(prefs.navPanel)
    var picking by remember { mutableStateOf(false) }
    Text(stringResource(R.string.nav_panel_colour), color = palette.accent.toComposeColor(), fontSize = 13.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            NavPanelMode.BLACK to R.string.nav_panel_black,
            NavPanelMode.GRAPHITE to R.string.nav_panel_graphite,
            NavPanelMode.THEME to R.string.nav_panel_theme,
            NavPanelMode.CUSTOM to R.string.nav_panel_custom,
        ).forEach { (option, label) ->
            NavChip(stringResource(label), mode == option) {
                update(prefs.copy(navPanel = option.id))
                if (option == NavPanelMode.CUSTOM) picking = true
            }
        }
        if (mode == NavPanelMode.CUSTOM) Box {
            Box(
                Modifier.size(32.dp).clip(CircleShape)
                    .background(androidx.compose.ui.graphics.Color(prefs.navPanelCustom))
                    .border(1.dp, palette.border.toComposeColor(), CircleShape)
                    .clickable(onClickLabel = stringResource(R.string.nav_panel_pick)) { picking = true },
            )
            if (picking) ColorPickerPopup(
                initial = Rgba.fromArgb(prefs.navPanelCustom),
                recents = emptyList(),
                onDismiss = { picking = false },
                onPick = { update(prefs.copy(navPanel = NavPanelMode.CUSTOM.id, navPanelCustom = it.withAlpha(255).toArgb())) },
            )
        }
    }
}

@Composable
private fun NavChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) palette.selectionBackground.toComposeColor() else palette.surface.toComposeColor())
            .border(1.dp, if (selected) palette.accent.toComposeColor() else palette.border.toComposeColor(), MaterialTheme.shapes.small)
            .semantics { this.selected = selected }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            color = if (selected) palette.selectionForeground.toComposeColor() else palette.text.toComposeColor(),
            fontSize = 14.sp, maxLines = 1, softWrap = false,
        )
    }
}
