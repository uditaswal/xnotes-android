package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.core.tags.TagCompletion
import com.xnotes.platform.NoteSearchIndexer
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ROW_HEIGHT = 36.dp
private val MENU_WIDTH = 220.dp

/** The tag being typed at the caret of a typed note, or null; read off the flow like the emoji completion. */
internal fun Editor.tagQuery(): TagCompletion.Query? {
    if (!markdownInput || !flowText.active) return null
    val sel = flowText.selection
    if (!sel.collapsed || slashQuery() != null) return null
    return TagCompletion.queryAt(liveFlow, sel.start)
}

/** Puts [tag] in place of the name being typed, as its own undo step. */
internal fun Editor.pickTag(query: TagCompletion.Query, tag: String) {
    if (!flowText.active) return
    flowText.flushBurst()
    // The IME still holds the name the edit is about to replace.
    flowText.mirrorStale = true
    val (cmd, caret) = TagCompletion.replace(liveFlow, query, tag)
    flowText.commitEdit(cmd, caret)
    flowSelTick++
}

/**
 * The library's tags that a `#name` being typed could be, hanging under the caret like the emoji menu. A tap
 * puts the tag in; typing on simply keeps the new name. Nothing shows when no tag matches.
 */
@Composable
fun TagMenu(editor: Editor) {
    if (!editor.openIsMarkdown) return
    val context = LocalContext.current
    val root = editor.browseRoot ?: return
    // The tag list stays composed while the user types, so `#` reads it once per index change, not per menu.
    val indexer = remember(context) { NoteSearchIndexer.get(context) }
    val updates by indexer.updates.collectAsState()
    val known by produceState(emptyList<Pair<String, Int>>(), root, updates) {
        value = withContext(Dispatchers.IO) {
            runCatching { indexer.tags(root).groupBy({ it.first }, { it.second }).map { it.key to it.value.toSet().size } }
                .getOrDefault(emptyList())
        }
    }
    editor.flowSelTick
    editor.contentVersion
    val query = editor.tagQuery() ?: return
    val matches = TagCompletion.suggest(known, query.text)
    if (matches.isEmpty()) return
    val anchor = editor.slashAnchor() ?: return
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val menuHeight = with(density) { (ROW_HEIGHT * matches.size + 8.dp).toPx() }
    val menuWidth = with(density) { MENU_WIDTH.toPx() }
    val gap = with(density) { 6.dp.toPx() }
    val viewport = editor.viewportSize()
    val below = anchor.bottom.toFloat() + gap
    val y = if (below + menuHeight <= viewport.y) below else (anchor.top.toFloat() - menuHeight - gap)
    val x = anchor.left.toFloat().coerceIn(0f, (viewport.x.toFloat() - menuWidth).coerceAtLeast(0f))
    Column(
        modifier = Modifier
            .offset(with(density) { x.toDp() }, with(density) { y.coerceAtLeast(0f).toDp() })
            .width(MENU_WIDTH)
            .floatingBar()
            .padding(vertical = 4.dp)
            .testTag("tag-menu"),
    ) {
        for (tag in matches) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ROW_HEIGHT)
                    .padding(horizontal = 6.dp, vertical = 1.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { editor.pickTag(query, tag) }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "#$tag", color = palette.text.toComposeColor(), fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
