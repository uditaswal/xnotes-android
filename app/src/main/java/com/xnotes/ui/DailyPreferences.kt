package com.xnotes.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Preferences: the folder daily notes go in and the template a new day starts from. */
@Composable
internal fun DailyPreferences() {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val settings = remember { DailySettings(context) }
    var folder by remember { mutableStateOf(settings.folder) }
    var template by remember { mutableStateOf(settings.template) }
    var menu by remember { mutableStateOf(false) }
    val blank = stringResource(R.string.daily_template_blank)
    val choices = listOf("" to blank) + MarkdownNoteTemplate.entries.mapNotNull { t ->
        t.asset?.let { it to stringResource(t.label) }
    }
    Column(Modifier.fillMaxWidth().testTag("daily-preferences"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.pref_daily_folder), color = palette.accent.toComposeColor(), fontSize = 13.sp)
        DialogField(
            folder, { folder = it; settings.folder = it },
            placeholder = stringResource(R.string.pref_daily_folder_hint),
        )
        Text(stringResource(R.string.pref_daily_template), color = palette.accent.toComposeColor(), fontSize = 13.sp)
        Box {
            Box(
                Modifier.clip(MaterialTheme.shapes.small)
                    .border(1.dp, palette.border.toComposeColor(), MaterialTheme.shapes.small)
                    .clickable { menu = true }.padding(horizontal = 12.dp, vertical = 6.dp).testTag("daily-template"),
            ) {
                Text(choices.firstOrNull { it.first == template }?.second ?: blank, color = palette.text.toComposeColor(), fontSize = 14.sp)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                for ((asset, label) in choices) {
                    ChoiceMenuItem(asset == template, onClick = { template = asset; settings.template = asset; menu = false }) { fg ->
                        Text(label, color = fg)
                    }
                }
            }
        }
        DailyHoursPreferences(settings)
    }
}
