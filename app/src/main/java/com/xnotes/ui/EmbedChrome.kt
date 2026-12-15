package com.xnotes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.md.Embeds
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.WikiLinks
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.launch

/**
 * What an embedded note needs around it in the editor. With the caret in a `![[...]]` line a small bar
 * hangs under it: "Edit source" opens the note beside this one, "Section..." picks a heading to show.
 * Typing `#` inside `[[Note#` lists that note's headings too. Embeds are read again whenever the
 * window regains focus and when a note opens, so they show what their source holds now.
 */
@Composable
internal fun EmbedChrome(editor: Editor) {
    editor.flowSelTick
    editor.contentVersion
    val host = editor.embeds
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, editor.shownUri) { if (focused) host.refresh() }

    val ref = host.caretRef()
    val query = headingQuery(editor)
    var picking by remember { mutableStateOf(false) }
    if (ref == null && picking) picking = false
    val scope = rememberCoroutineScope()

    val name = query?.first ?: ref?.target.takeIf { picking }
    if (name != null) {
        val headings by produceState(emptyList<Pair<String, Int>>(), name) { value = host.headingsOf(name) }
        val filter = query?.second.orEmpty()
        val shown = headings.filter { it.first.contains(filter, ignoreCase = true) }.take(8)
        if (shown.isNotEmpty()) {
            HeadingList(editor, shown, withWhole = query == null) { heading ->
                if (query != null) {
                    editor.flowText.replaceExternal(query.third.range, "[[$name#$heading]]")
                } else {
                    val para = host.caretPara()
                    val length = editor.flowText.surface.flow.paragraphs.getOrNull(para)?.length ?: return@HeadingList
                    val to = if (heading == null) "![[$name]]" else "![[$name#$heading]]"
                    editor.flowText.replaceExternal(FlowRange(FlowPos(para, 0), FlowPos(para, length)), to)
                    picking = false
                }
            }
            return
        }
    }
    if (ref == null || query != null || ref.kind == Embeds.Kind.IMAGE) return
    val anchor = editor.slashAnchor() ?: return
    val palette = LocalPalette.current
    val fg = palette.text.toComposeColor()
    val density = LocalDensity.current
    val viewport = editor.viewportSize()
    val gap = with(density) { 6.dp.toPx() }
    val barHeight = with(density) { 44.dp.toPx() }
    val barWidth = with(density) { 260.dp.toPx() }
    val x = anchor.left.coerceIn(0.0, (viewport.x - barWidth).coerceAtLeast(0.0))
    val below = anchor.bottom + gap
    val y = if (below + barHeight <= viewport.y) below else (anchor.top - barHeight - gap).coerceAtLeast(0.0)
    Row(
        Modifier.offset(with(density) { x.toFloat().toDp() }, with(density) { y.toFloat().toDp() })
            .floatingBar().padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        EmbedAction(stringResource(R.string.embed_edit_source), fg, "embed-edit-source") {
            scope.launch {
                val note = host.noteFor(ref) ?: return@launch
                (host.openBeside ?: editor.openInPane)?.invoke(note.destination)
            }
        }
        if (ref.kind == Embeds.Kind.NOTE) {
            EmbedAction(stringResource(R.string.embed_pick_section), fg, "embed-pick-section") { picking = !picking }
        }
    }
}

@Composable
private fun EmbedAction(label: String, color: androidx.compose.ui.graphics.Color, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (tag == "embed-edit-source") Icon(XnotesIcons.split, null, tint = color, modifier = Modifier.size(16.dp))
        Text(label, color = color, maxLines = 1)
    }
}

@Composable
private fun HeadingList(editor: Editor, headings: List<Pair<String, Int>>, withWhole: Boolean, onPick: (String?) -> Unit) {
    val anchor = editor.slashAnchor() ?: return
    val fg = LocalPalette.current.text.toComposeColor()
    val dim = LocalPalette.current.textDim.toComposeColor()
    val density = LocalDensity.current
    val viewport = editor.viewportSize()
    val rows = headings.size + if (withWhole) 1 else 0
    val width = 260.dp
    val heightPx = with(density) { (38.dp * rows + 8.dp).toPx() }
    val x = anchor.left.coerceIn(0.0, (viewport.x - with(density) { width.toPx() }).coerceAtLeast(0.0))
    val gap = with(density) { 6.dp.toPx() }
    val below = anchor.bottom + gap
    val y = if (below + heightPx <= viewport.y) below else (anchor.top - heightPx - gap).coerceAtLeast(0.0)
    Column(
        Modifier.offset(with(density) { x.toFloat().toDp() }, with(density) { y.toFloat().toDp() })
            .width(width).floatingBar().padding(4.dp).testTag("embed-headings"),
    ) {
        if (withWhole) {
            Text(
                stringResource(R.string.embed_whole_note), color = dim,
                modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onPick(null) }.padding(horizontal = 10.dp, vertical = 9.dp),
            )
        }
        for ((text, level) in headings) {
            Text(
                text, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onPick(text) }
                    .padding(start = (10 + 8 * (level - 1)).dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            )
        }
    }
}

/** The note name and the text typed after its `#`, with the open `[[` query, when the caret is in `[[Note#...`. */
private fun headingQuery(editor: Editor): Triple<String, String, WikiLinks.Query>? {
    val flowText = editor.flowText
    if (!flowText.active || !flowText.selection.collapsed || editor.slashQuery() != null) return null
    val q = WikiLinks.queryAt(flowText.surface.flow, flowText.selection.end) ?: return null
    val hash = q.text.indexOf('#')
    if (hash <= 0 || '^' in q.text || '|' in q.text) return null
    return Triple(q.text.substring(0, hash).trim(), q.text.substring(hash + 1).trim(), q)
}
