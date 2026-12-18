package com.xnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.settings.EditorSidebarTabs
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Choose which tabs appear in the editor's side panel. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorSidebarPreferences(tabs: Set<String>, onChange: (Set<String>) -> Unit) {
    val palette = LocalPalette.current
    Text(stringResource(R.string.editor_sidebar_help), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val labels = mapOf(
            "pages" to R.string.pages, "contents" to R.string.contents,
            "bookmarks" to R.string.bookmarks, "annotations" to R.string.annotations,
            "comments" to R.string.comments_title, "tasks" to R.string.tasks_title,
            "notes" to R.string.note_search_title, "time" to R.string.time_log_title,
        )
        for (name in EditorSidebarTabs.ALL) {
            val selected = name in tabs
            ExplorerChip(
                stringResource(labels.getValue(name)), selected,
                modifier = Modifier.testTag("editor-sidebar-$name"),
                icon = if (selected) XnotesIcons.check else XnotesIcons.plus,
            ) { onChange(EditorSidebarTabs.toggle(tabs, name)) }
        }
    }
}
