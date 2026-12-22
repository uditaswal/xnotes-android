package com.xnotes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Fork-specific settings retained alongside the upstream preferences pages. */
@Composable
internal fun forkPreferenceGroups(s: PrefsState, category: PrefCategory): List<PrefGroup> {
    val p = s.prefs
    val items = when (category) {
        PrefCategory.APPEARANCE -> listOf(
            PrefItem(stringResource(R.string.nav_panel_colour)) { ForkPreferenceBlock { NavPanelPreference(p, s::updateHome) } },
        )
        PrefCategory.TOOLBAR -> listOf(
            PrefItem(stringResource(R.string.editor_sidebar_tabs)) {
                ForkPreferenceBlock(R.string.editor_sidebar_tabs) {
                    EditorSidebarPreferences(p.editorSidebarTabs) { s.update(p.copy(editorSidebarTabs = it)) }
                }
            },
            PrefItem(stringResource(R.string.toolbar_edit_colours)) { ForkPreferenceBlock(R.string.toolbar_edit_colours) { ToolbarColorPreferences(s.editor) } },
        )
        PrefCategory.PEN -> {
            val context = LocalContext.current.applicationContext
            val available = remember(context) { com.xnotes.platform.HandwritingProvider.create(context) != null }
            if (!available) emptyList() else listOf(
                PrefItem(stringResource(R.string.hw_model_title)) { ForkPreferenceBlock { HandwritingModelPreference() } },
            )
        }
        PrefCategory.NOTES -> listOf(
            PrefItem(stringResource(R.string.comment_pref_author)) {
                ForkPreferenceBlock { CommentAuthorPreference(p.commentAuthor) { s.update(p.copy(commentAuthor = it)) } }
            },
            PrefItem(stringResource(R.string.vault_security)) { ForkPreferenceBlock { VaultSecuritySection(s.editor) } },
        )
        PrefCategory.HOME -> listOf(
            PrefItem(stringResource(R.string.pref_daily_folder)) {
                ForkPreferenceBlock { key(s.dailyDefaultsVersion) { DailyPreferences() } }
            },
        )
        else -> emptyList()
    }
    return if (items.isEmpty()) emptyList() else listOf(PrefGroup(items))
}

/** Gives existing fork controls a label and spacing inside a preferences card. */
@Composable
private fun ForkPreferenceBlock(@StringRes title: Int? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) Text(stringResource(title), color = LocalPalette.current.accent.toComposeColor(), fontSize = 13.sp)
        content()
    }
}
