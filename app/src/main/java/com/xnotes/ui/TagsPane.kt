package com.xnotes.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.tags.TagNode
import com.xnotes.core.tags.TagTree
import com.xnotes.platform.NoteSearchIndexer
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Tags section of the Files drawer: every tag in the library as a tree (`#court`, then `#court/high`
 * under it) with the number of notes that carry it. Tapping a tag lists those notes; holding it renames the
 * tag in every note. Draws nothing while no note has a tag. The list is read from the search index, so it
 * follows saves as the index does.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NavTags(editor: Editor, root: String, revision: Int, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val nav = navColorsNow()
    val indexer = remember(context) { NoteSearchIndexer.get(context) }
    val updates by indexer.updates.collectAsState()
    val roots by produceState(emptyList<TagNode>(), root, updates, revision, editor.treeVersion) {
        value = withContext(Dispatchers.IO) { runCatching { TagTree.build(indexer.tags(root)) }.getOrDefault(emptyList()) }
    }
    var expanded by remember(root) { mutableStateOf(emptySet<String>()) }
    var hidden by remember(root) { mutableStateOf(false) }
    var shown by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }

    shown?.let { tag ->
        TagNotesSheet(editor, root, tag, onOpen = { shown = null; onOpen(it) }, onRename = { shown = null; renaming = tag }, onDismiss = { shown = null })
    }
    renaming?.let { tag -> TagRenameSheet(editor, root, tag) { renaming = null } }

    if (roots.isEmpty()) return
    val rows = TagTree.rows(roots, expanded)
    Column(Modifier.fillMaxWidth().testTag("nav-tags")) {
        Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { hidden = !hidden }) {
            NavSectionLabel(stringResource(R.string.tags_section))
        }
        if (!hidden) Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
            for (row in rows) {
                key(row.node.path) {
                    val node = row.node
                    val hasKids = node.children.isNotEmpty()
                    val state = stringResource(if (row.expanded) R.string.ux_expanded else R.string.ux_collapsed)
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .semantics { if (hasKids) stateDescription = state }
                            .combinedClickable(
                                role = Role.Button,
                                onLongClickLabel = stringResource(R.string.tags_rename),
                                onLongClick = { renaming = node.path },
                                onClick = { shown = node.path },
                            )
                            .padding(start = (4 + 16 * row.depth).dp)
                            .testTag("nav-tag-${node.path}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasKids) {
                            Box(
                                Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).clickable(
                                    role = Role.Button,
                                    onClickLabel = stringResource(if (row.expanded) R.string.tags_collapse else R.string.tags_expand),
                                ) { expanded = if (row.expanded) expanded - node.path else expanded + node.path },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (row.expanded) XnotesIcons.chevronDown else XnotesIcons.chevronRight,
                                    stringResource(if (row.expanded) R.string.tags_collapse else R.string.tags_expand),
                                    Modifier.size(14.dp), tint = nav.textDim.toComposeColor(),
                                )
                            }
                        } else Box(Modifier.width(32.dp))
                        Text(
                            "#" + node.segment, Modifier.weight(1f), color = nav.text.toComposeColor(), fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            node.count.toString(), Modifier.padding(horizontal = 12.dp),
                            color = nav.textDim.toComposeColor(), fontSize = 12.sp,
                        )
                    }
                }
            }
        }
        NavHairline()
    }
}

/** The notes that carry [tag] (or a tag nested under it), each with an excerpt around where it is used. */
@Composable
private fun TagNotesSheet(
    editor: Editor,
    root: String,
    tag: String,
    onOpen: (String) -> Unit,
    onRename: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val indexer = remember(context) { NoteSearchIndexer.get(context) }
    val updates by indexer.updates.collectAsState()
    val notes by produceState<List<com.xnotes.platform.TagNoteHit>?>(null, root, tag, updates) {
        value = withContext(Dispatchers.IO) { runCatching { indexer.tagNotes(root, tag) }.getOrDefault(emptyList()) }
    }
    SheetDialog(
        title = "#$tag", onDismiss = onDismiss, width = 420.dp,
        action = {
            Text(
                stringResource(R.string.tags_rename), Modifier.clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onRename).padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("tag-rename"),
                color = palette.accent.toComposeColor(), fontSize = 14.sp,
            )
        },
    ) {
        val list = notes
        if (list != null && list.isEmpty()) {
            Text(stringResource(R.string.tags_notes_none), color = palette.textDim.toComposeColor(), fontSize = 13.sp, modifier = Modifier.padding(10.dp))
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).testTag("tag-notes")) {
            for (note in list.orEmpty().take(200)) {
                key(note.uri) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) { onOpen(note.uri) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            note.title, color = palette.text.toComposeColor(), fontSize = 15.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            note.snippet ?: stringResource(R.string.tags_in_frontmatter),
                            color = palette.textDim.toComposeColor(), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
