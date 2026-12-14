package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.StickyItem
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

@Composable
internal fun StickyPanelRow(note: StickyItem, page: Int? = null, open: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sticky-row").clickable(onClick = open)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(12.dp).background(note.content.color.paper.toComposeColor(), CircleShape))
        Text(
            stickyPreview(note), Modifier.weight(1f), color = palette.text.toComposeColor(),
            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (page != null) Text(stringResource(R.string.page_n, page + 1), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
    }
}

@Composable
internal fun CanvasStickyPanelButton(editor: InfiniteEditor) {
    val notes = remember(editor, editor.stickies.canvasVersion) { editor.document.items.any { it is StickyItem } }
    if (notes) ToolbarIcon(XnotesIcons.sidebar, stringResource(R.string.toolbar_sidebar), active = editor.stickies.canvasPanel) {
        editor.stickies.canvasPanel = !editor.stickies.canvasPanel
    }
}

@Composable
internal fun CanvasStickyPanel(editor: InfiniteEditor, modifier: Modifier = Modifier) {
    if (!editor.stickies.canvasPanel) return
    val version = editor.stickies.canvasVersion
    val notes = remember(editor, version) { editor.document.items.filterIsInstance<StickyItem>() }
    Column(modifier.width(SIDE_PANEL_WIDTH).fillMaxHeight().floatingBar()) {
        PanelHeader(stringResource(R.string.annotations), onBack = { editor.stickies.canvasPanel = false })
        if (notes.isEmpty()) {
            Text(stringResource(R.string.no_annotations), Modifier.padding(14.dp), color = LocalPalette.current.textDim.toComposeColor(), fontSize = 13.sp)
        } else LazyColumn {
            items(notes) { note ->
                // Read the content version in each lazy row so typing and colour edits refresh it.
                editor.stickies.canvasVersion
                StickyPanelRow(note) {
                    editor.stickies.canvasPanel = false
                    editor.openCanvasSticky(note)
                }
            }
        }
    }
}

internal fun Editor.openStickyFromPanel(sticky: PageSticky) {
    sidebarVisible = false
    openPageSticky(sticky)
}
