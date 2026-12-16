package com.xnotes.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.NoteOutline
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/**
 * The side panel's Contents tab for a typed note: its headings, indented by level. Tapping one scrolls the
 * note to it. The list follows the text as it is typed.
 */
@Composable
internal fun TypedNoteContents(editor: Editor) {
    val palette = LocalPalette.current
    val version = editor.contentVersion
    val outline = remember(version, editor.state.document) { NoteOutline.of(editor.state.document.flow.paragraphs) }
    if (outline.isEmpty()) {
        EmptyHint(stringResource(R.string.typed_note_contents_empty))
        return
    }
    val top = outline.minOf { it.level }
    LazyColumn(
        Modifier.fillMaxSize().testTag("typed-note-contents"),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
    ) {
        itemsIndexed(outline, key = { i, h -> "$i:${h.paragraph}" }) { _, heading ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) {
                        editor.sidebarVisible = false
                        editor.jumpToMarkdownParagraph(heading.paragraph)
                    }
                    .padding(start = (8 + (heading.level - top).coerceAtMost(4) * 14).dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    heading.title, color = palette.text.toComposeColor(), fontSize = 14.sp,
                    fontWeight = if (heading.level == top) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Scrolls the open typed note to [paragraph], the way following a link to a heading does. */
internal fun Editor.jumpToMarkdownParagraph(paragraph: Int) {
    // A paragraph inside a fold has no place on screen until the fold opens.
    if (com.xnotes.core.text.Folding.reveal(state.document.flow.paragraphs, folds, paragraph)) republishFlow(true)
    flowText.surface.frame?.caretRect(FlowPos(paragraph, 0))?.let { (page, rect) ->
        state.goToPage(page)
        flowText.surface.toContent(page, rect)?.let { state.scrollIntoView(it, 16.0 * state.devicePxPerDp) }
        afterView()
    }
}
