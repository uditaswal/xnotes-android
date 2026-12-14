package com.xnotes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.template.TemplateCatalog
import com.xnotes.core.template.TemplateCategory
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

private val CARD_MIN_WIDTH = 148.dp
private val MINI_WIDTH = 104.dp

/**
 * The typed-note template gallery: a "recently used" row, shelves (All, Planning, Work, ...) and
 * a grid of cards, each with a drawing of what the note will look like. Used by New note and by
 * "Start from a template" in an empty typed note.
 */
@Composable
internal fun TemplateGallery(selected: MarkdownNoteTemplate, showCaption: Boolean, onSelect: (MarkdownNoteTemplate) -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    var shelf by remember { mutableStateOf<TemplateCategory?>(null) }
    val recent = remember {
        TemplatePreviewRecents.typed(context).mapNotNull { asset -> MarkdownNoteTemplate.entries.firstOrNull { it.asset == asset } }
    }
    Column(
        Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (showCaption) Text(stringResource(R.string.markdown_start_from), color = palette.textDim.toComposeColor(), modifier = Modifier.padding(horizontal = 4.dp))
        if (recent.isNotEmpty() && shelf == null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.template_recently_used),
                    color = palette.textDim.toComposeColor(), fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (t in recent) TemplateCard(t, selected == t, compact = true, onSelect = onSelect, modifier = Modifier.width(MINI_WIDTH))
                }
            }
        }
        ShelfChips(shelf) { shelf = it }
        val shown = MarkdownNoteTemplate.entries.filter { t ->
            shelf == null || TemplateCatalog.byMarkdownAsset(t.asset)?.category == shelf
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 10.dp
            val columns = ((maxWidth + gap) / (CARD_MIN_WIDTH + gap)).toInt().coerceIn(2, 5)
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                for (row in shown.chunked(columns)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        for (t in row) TemplateCard(t, selected == t, compact = false, onSelect = onSelect, modifier = Modifier.weight(1f))
                        // A short last row keeps its cards the size of the rest.
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfChips(shelf: TemplateCategory?, onShelf: (TemplateCategory?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShelfChip(stringResource(R.string.template_shelf_all), shelf == null) { onShelf(null) }
        for (c in TemplateCategory.entries) ShelfChip(stringResource(shelfLabel(c)), shelf == c) { onShelf(c) }
    }
}

private fun shelfLabel(c: TemplateCategory): Int = when (c) {
    TemplateCategory.PLANNING -> R.string.template_shelf_planning
    TemplateCategory.WORK -> R.string.template_shelf_work
    TemplateCategory.STUDY -> R.string.template_shelf_study
    TemplateCategory.LIFE -> R.string.template_shelf_life
    TemplateCategory.LEGAL -> R.string.template_shelf_legal
}

@Composable
private fun ShelfChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (selected) accent.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
            .border(1.dp, if (selected) accent else palette.border.toComposeColor(), CircleShape)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = if (selected) accent else palette.textDim.toComposeColor(),
            fontSize = 13.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1, softWrap = false,
        )
    }
}

/** One template: its drawing, name and one line of what it is for. [compact] drops the line. */
@Composable
private fun TemplateCard(t: MarkdownNoteTemplate, selected: Boolean, compact: Boolean, onSelect: (MarkdownNoteTemplate) -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()
    val shape = RoundedCornerShape(12.dp)
    val name = stringResource(t.label)
    Column(
        modifier
            .clip(shape)
            .testTag("template-card-${t.name.lowercase()}")
            .selectable(selected, role = Role.RadioButton) { onSelect(t) }
            .padding(2.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(100f / 130f)
                .clip(RoundedCornerShape(9.dp))
                .background(palette.paper.toComposeColor())
                .border(if (selected) BorderStroke(2.dp, accent) else BorderStroke(1.dp, palette.border.toComposeColor()), RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val sketch = rememberTemplateSketch(t.asset).value
            when {
                t.asset == null -> Icon(XnotesIcons.plus, null, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(22.dp))
                sketch != null -> TemplateSketchThumb(sketch, Modifier.fillMaxWidth().aspectRatio(100f / 130f))
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            name,
            color = if (selected) accent else palette.text.toComposeColor(),
            fontSize = 13.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 3.dp),
        )
        if (!compact) {
            Text(
                stringResource(t.description),
                color = palette.textDim.toComposeColor(),
                fontSize = 11.sp, lineHeight = 14.sp,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 3.dp, end = 3.dp, top = 2.dp, bottom = 4.dp),
            )
        }
    }
}
