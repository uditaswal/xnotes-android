package com.xnotes.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.xnotes.R

/** Fork-specific settings retained alongside the upstream preferences pages. */
@Composable
internal fun forkPreferenceGroups(s: PrefsState, category: PrefCategory): List<PrefGroup> {
    val p = s.prefs
    val items = when (category) {
        PrefCategory.APPEARANCE -> listOf(
            PrefItem(stringResource(R.string.nav_panel_colour)) { NavPanelPreference(p, s::updateHome) },
        )
        PrefCategory.TOOLBAR -> listOf(
            PrefItem(stringResource(R.string.editor_sidebar_tabs)) {
                EditorSidebarPreferences(p.editorSidebarTabs) { s.update(p.copy(editorSidebarTabs = it)) }
            },
            PrefItem(stringResource(R.string.toolbar_edit_colours)) { ToolbarColorPreferences(s.editor) },
        )
        PrefCategory.PEN -> listOf(
            PrefItem(stringResource(R.string.hw_model_title)) { HandwritingModelPreference() },
        )
        PrefCategory.NOTES -> listOf(
            PrefItem(stringResource(R.string.comment_pref_author)) {
                CommentAuthorPreference(p.commentAuthor) { s.update(p.copy(commentAuthor = it)) }
            },
            PrefItem(stringResource(R.string.vault_security)) { VaultSecuritySection(s.editor) },
        )
        PrefCategory.HOME -> listOf(
            PrefItem(stringResource(R.string.pref_daily_folder)) { DailyPreferences() },
        )
        else -> emptyList()
    }
    return if (items.isEmpty()) emptyList() else listOf(PrefGroup(items))
}
