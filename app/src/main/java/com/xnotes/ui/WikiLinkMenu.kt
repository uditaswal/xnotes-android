package com.xnotes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xnotes.core.text.WikiLinkLookup
import com.xnotes.core.text.WikiLinks
import com.xnotes.core.text.WikiNote
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import com.xnotes.core.util.DocumentKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun WikiLinkMenu(editor: Editor) {
    editor.flowSelTick
    editor.contentVersion
    editor.tableChromeTick
    val query = editor.wikiQuery() ?: return
    val notes by produceState(emptyList<WikiNote>(), editor, editor.shownUri, editor.browseRoot) {
        value = editor.folderWikiNotes()
    }
    val matches = WikiLinks.suggestions(WikiLinkLookup { notes }, query.text)
    if (matches.isEmpty()) return
    val anchor = editor.slashAnchor() ?: return
    val density = LocalDensity.current
    val fg = LocalPalette.current.text.toComposeColor()
    val viewport = editor.viewportSize()
    val width = 244.dp
    val rowHeight = 38.dp
    val heightPx = with(density) { (rowHeight * matches.size + 8.dp).toPx() }
    val x = anchor.left.coerceIn(0.0, (viewport.x - with(density) { width.toPx() }).coerceAtLeast(0.0))
    val gap = with(density) { 6.dp.toPx() }
    val below = anchor.bottom + gap
    val y = if (below + heightPx <= viewport.y) below else (anchor.top - heightPx - gap).coerceAtLeast(0.0)
    Column(
        Modifier.offset(with(density) { x.toFloat().toDp() }, with(density) { y.toFloat().toDp() })
            .width(width).floatingBar().padding(4.dp),
    ) {
        for (note in matches) {
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable { editor.pickWikiNote(query, note) }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
            ) {
                Text(note.name, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun Editor.wikiQuery(): WikiLinks.Query? {
    if (!flowText.active || !flowText.selection.collapsed || slashQuery() != null) return null
    return WikiLinks.queryAt(flowText.surface.flow, flowText.selection.end)
}

internal suspend fun Editor.folderWikiNotes(): List<WikiNote> = withContext(Dispatchers.IO) {
    val root = browseRoot ?: return@withContext emptyList()
    val uri = shownUri
    val parent = uri?.let(::folderUriOf)?.let(::browseDocId) ?: browseRootDocId(root)
    val notes = browseChildren(root, parent).filter {
        !it.isDir && it.documentUri != uri && DocumentKind.ofName(it.name) != DocumentKind.CANVAS
    }
    val byTitle = notes.groupBy { DocumentKind.stripSuffix(it.name).lowercase(java.util.Locale.ROOT) }
    notes.map {
        val title = DocumentKind.stripSuffix(it.name)
        val name = if (byTitle[title.lowercase(java.util.Locale.ROOT)]?.size == 1) title else it.name
        WikiNote(name, it.documentUri)
    }
}

private fun Editor.pickWikiNote(query: WikiLinks.Query, note: WikiNote) {
    if (wikiQuery() != query) return
    flowText.replaceExternal(query.range, "[[${note.name}]]")
}
