package com.xnotes.ui

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.util.DocumentKind
import com.xnotes.core.util.ExplorerTreeRow
import com.xnotes.core.util.NavPanelColors
import com.xnotes.core.util.NavPanelMode
import com.xnotes.core.util.expandExplorerPath
import com.xnotes.core.util.navPanelColors
import com.xnotes.core.util.toggleExplorerFolder
import com.xnotes.core.util.flattenExplorerTree
import com.xnotes.settings.ExplorerSortKey
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal class ExplorerTreeState(private val preferences: SharedPreferences, private val root: String) {
    var visible by mutableStateOf(preferences.getBoolean("$root/visible", false))
        private set
    var expanded by mutableStateOf(preferences.getStringSet("$root/expanded", emptySet()).orEmpty().toSet())
        private set
    var width by mutableStateOf(preferences.getFloat("$root/width", 288f))
        private set
    var sort by mutableStateOf(
        ExplorerSortKey.entries.firstOrNull { it.name == preferences.getString("$root/sort", null) }
            ?: ExplorerSortKey.NAME,
    )
        private set

    fun show(value: Boolean) {
        visible = value
        preferences.edit().putBoolean("$root/visible", value).apply()
    }

    fun expand(id: String) = replaceExpanded(expanded + id)
    fun toggle(id: String) = replaceExpanded(toggleExplorerFolder(expanded, id))

    fun replaceExpanded(value: Set<String>) {
        if (expanded == value) return
        expanded = value
        preferences.edit().putStringSet("$root/expanded", value).apply()
    }

    fun resize(value: Float) { width = value }
    fun saveWidth() { preferences.edit().putFloat("$root/width", width).apply() }

    fun sortBy(value: ExplorerSortKey) {
        sort = value
        preferences.edit().putString("$root/sort", value.name).apply()
    }
}

@Composable
internal fun rememberExplorerTree(root: String, editorPane: Boolean = false): ExplorerTreeState {
    val context = LocalContext.current
    return remember(context, root, editorPane) {
        val settings = context.getSharedPreferences(if (editorPane) "editor_tree" else "explorer_tree", 0)
        ExplorerTreeState(settings, root)
    }
}

@Composable
internal fun ExplorerTreeToggle(tree: ExplorerTreeState) {
    TreeButton(
        XnotesIcons.folderTree,
        stringResource(if (tree.visible) R.string.explorer_hide_tree else R.string.explorer_show_tree),
        Modifier.explorerDragSpot(priority = 2, onHold = { tree.show(true) }),
    ) { tree.show(!tree.visible) }
}

/**
 * Lays the tree panel beside [content] on a wide screen, or over it as a drawer on a narrow one. With
 * [overlay] it is always a drawer, which is how the note editor uses it. [shown] and [onHide] default to
 * the tree's own saved state.
 */
@Composable
internal fun ExplorerTreeLayout(
    tree: ExplorerTreeState,
    panel: @Composable () -> Unit,
    overlay: Boolean = false,
    shown: Boolean = tree.visible,
    onHide: () -> Unit = { tree.show(false) },
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val docked = !overlay && maxWidth >= 700.dp
        val limit = minOf(408.dp, maxWidth * 0.48f)
        val width = if (docked) tree.width.dp.coerceIn(256.dp, limit) else minOf(320.dp, maxWidth * 0.86f)
        BackHandler(enabled = shown && !docked) { onHide() }
        if (docked) {
            Row(Modifier.fillMaxSize()) {
                if (shown) {
                    Box(Modifier.width(width).fillMaxHeight()) { panel() }
                    TreeResizeHandle(tree, width.value, limit.value)
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
        } else {
            Box(Modifier.fillMaxSize()) { content() }
            AnimatedVisibility(shown, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
                Box(Modifier.fillMaxSize().background(LocalPalette.current.materialColors.scrim.withAlpha(102).toComposeColor())
                    .clickable(onClickLabel = stringResource(R.string.explorer_hide_tree)) { onHide() })
            }
            AnimatedVisibility(
                shown,
                enter = slideInHorizontally(tween(220)) { -it },
                exit = slideOutHorizontally(tween(170)) { -it },
            ) {
                // The drawer takes every touch on it, so a tap on its empty space does not reach the scrim.
                Box(Modifier.width(width).fillMaxHeight().pointerInput(Unit) { detectTapGestures { } }) { panel() }
            }
        }
    }
}

/** The colours the navigation panel draws with; set by the panel for its rows and buttons. */
internal val LocalNavColors = staticCompositionLocalOf<NavPanelColors?> { null }

@Composable
internal fun navColorsNow(): NavPanelColors {
    LocalNavColors.current?.let { return it }
    val palette = LocalPalette.current
    return remember(palette.surface) { navPanelColors(NavPanelMode.THEME, palette.surface, palette.surface) }
}

@Composable
private fun TreeResizeHandle(tree: ExplorerTreeState, start: Float, max: Float) {
    val palette = LocalPalette.current
    val effectiveStart by androidx.compose.runtime.rememberUpdatedState(start)
    var focused by remember { mutableStateOf(false) }
    val label = stringResource(R.string.explorer_resize_tree)
    val narrower = stringResource(R.string.explorer_narrow_tree)
    val wider = stringResource(R.string.explorer_widen_tree)
    fun step(delta: Float): Boolean {
        val next = (effectiveStart + delta).coerceIn(256f, max)
        if (next == effectiveStart) return false
        tree.resize(next)
        tree.saveWidth()
        return true
    }
    Box(Modifier.width(16.dp).fillMaxHeight()
        .onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent {
            it.type == KeyEventType.KeyDown && when (it.key) {
                Key.DirectionLeft -> step(-24f)
                Key.DirectionRight -> step(24f)
                else -> false
            }
        }
        .semantics {
            contentDescription = label
            customActions = listOf(CustomAccessibilityAction(narrower) { step(-24f) },
                CustomAccessibilityAction(wider) { step(24f) })
        }
        .focusable()
        .drawBehind {
            val color = (if (focused) palette.accent else palette.border).toComposeColor()
            drawLine(color, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height))
        }
        .pointerInput(tree, max) {
            var width = 0f
            detectHorizontalDragGestures(
                onDragStart = { width = effectiveStart },
                onDragEnd = tree::saveWidth,
                onDragCancel = tree::saveWidth,
            ) { change, delta ->
                change.consume()
                width = (width + delta.toDp().value).coerceIn(256f, max)
                tree.resize(width)
            }
        })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExplorerTreePanel(
    editor: Editor,
    root: String,
    tree: ExplorerTreeState,
    revision: Int,
    currentUri: String?,
    onChanged: () -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenFolder: ((List<Pair<String, String>>) -> Unit)? = null,
    tabsSection: (@Composable () -> Unit)? = null,
    onClose: () -> Unit = { tree.show(false) },
) {
    val palette = LocalPalette.current
    val prefs = remember(editor.prefsVersion) { editor.preferences }
    val nav = rememberNavPanelColors(prefs)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rootId = remember(root) { editor.browseRootDocId(root) }
    val rootName by produceState(editor.cachedRootName(root), root) {
        value = withContext(Dispatchers.IO) { editor.browseRootName(root) }
    }
    val loaded = remember(root) { mutableStateMapOf<String, List<BrowseEntry>>() }
    val reads = remember(root) { Semaphore(2) }
    val comparator = remember(tree.sort) {
        explorerComparator(tree.sort, descending = tree.sort != ExplorerSortKey.NAME, createdOf = editor::createdOf)
    }
    val visible = remember(loaded.toMap(), tree.expanded, comparator) {
        flattenExplorerTree(rootId, tree.expanded, loaded.mapValues { (_, children) -> children.sortedWith(comparator) },
            { editor.browseDocId(it.documentUri) }, BrowseEntry::isDir)
    }
    val branches = listOf(rootId) + visible.filter { it.folder && it.id in tree.expanded }.map { it.id }
    branches.forEach { id ->
        androidx.compose.runtime.key(id) {
            LaunchedEffect(root, revision, editor.treeVersion, id) {
                loaded[id] = reads.withPermit { withContext(Dispatchers.IO) { editor.browseChildren(root, id) } }
            }
        }
    }
    var selected by remember(root) { mutableStateOf(rootId) }
    LaunchedEffect(root, currentUri) {
        val chain = currentUri?.let { withContext(Dispatchers.IO) { editor.folderChain(root, it) } }
        val parents = chain.orEmpty().dropLast(1).map { it.first }.filterNot { it == rootId }
        tree.replaceExpanded(expandExplorerPath(tree.expanded, rootId, parents))
        selected = parents.lastOrNull() ?: rootId
    }
    val selectedFolder = selected.takeIf { id -> visible.any { it.folder && it.id == id } } ?: rootId
    val list = rememberLazyListState()
    var sortMenu by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf<TreePrompt?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalNavColors provides nav) {
    Column(
        Modifier.fillMaxSize().background(nav.background.toComposeColor())
            .drawBehind {
                val x = size.width - 0.5.dp.toPx()
                drawLine(nav.divider.toComposeColor(), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
            }
            .explorerDragSpot(priority = 3),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TreeButton(XnotesIcons.edit, stringResource(R.string.new_note_menu)) { error = null; prompt = TreePrompt.Create(selectedFolder, false) }
            TreeButton(XnotesIcons.folder, stringResource(R.string.new_folder)) { error = null; prompt = TreePrompt.Create(selectedFolder, true) }
            Box {
                TreeButton(XnotesIcons.sort, stringResource(R.string.sort_by)) { sortMenu = true }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    ExplorerSortKey.entries.forEach { sort ->
                        ChoiceMenuItem(sort == tree.sort, onClick = { tree.sortBy(sort); sortMenu = false }) { color ->
                            Text(sortLabel(sort), color = color)
                        }
                    }
                }
            }
            TreeButton(XnotesIcons.chevronUp, stringResource(R.string.explorer_collapse_all)) {
                tree.replaceExpanded(emptySet())
                selected = rootId
            }
            TreeButton(XnotesIcons.close, stringResource(R.string.explorer_hide_tree)) { onClose() }
        }
        NavHairline()
        // The sections above the tree share at most 45% of the screen and scroll there, so in phone
        // landscape the tree itself is never pushed off the bottom.
        val sectionsMax = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.45f).dp
        Column(Modifier.fillMaxWidth().heightIn(max = sectionsMax).verticalScroll(rememberScrollState())) {
            NavQuickSwitcherRow()
            NavFavourites(editor, root, revision, currentUri) { uri -> onOpenNote(uri) }
            NavTags(editor, root, revision) { uri -> onOpenNote(uri) }
            if (tabsSection != null) {
                tabsSection()
                NavHairline()
                NavSectionLabel(stringResource(R.string.nav_files_section))
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth()) {
            val shape = RoundedCornerShape(10.dp)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(44.dp).clip(shape)
                    .background(if (selectedFolder == rootId) nav.pill.toComposeColor() else Color.Transparent)
                    .explorerDragSpot(destination = ExplorerDestination(rootId), priority = 4)
                    .semantics { this.selected = selectedFolder == rootId }
                    .clickable(role = Role.Button) {
                        selected = rootId
                        onOpenFolder?.invoke(emptyList())
                    }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(XnotesIcons.folder, null, Modifier.size(18.dp), tint = palette.accent.toComposeColor())
                Text(rootName ?: stringResource(R.string.top_folder), color = nav.text.toComposeColor(),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val rowsById = remember(visible) { visible.associateBy { it.id } }
            val render: @Composable (ExplorerTreeRow<BrowseEntry>, Modifier, Boolean) -> Unit = { row, modifier, pinned ->
                TreeEntry(
                    editor, row, modifier = modifier, pinned = pinned, expanded = row.id in tree.expanded,
                    active = if (row.folder) selectedFolder == row.id else row.value.documentUri == currentUri,
                    onExpand = { selected = row.id; tree.toggle(row.id) },
                    onHover = { tree.expand(row.id) },
                    onClick = {
                        if (row.folder) {
                            selected = row.id
                            tree.expand(row.id)
                            onOpenFolder?.invoke(row.ancestors.drop(1).mapNotNull { id ->
                                rowsById[id]?.let { id to it.value.name }
                            } + (row.id to row.value.name))
                        } else onOpenNote(row.value.documentUri)
                    },
                    onRename = { error = null; prompt = TreePrompt.Rename(row.value) },
                )
            }
            // Plain items, not sticky headers: a pinned header sits on top of the scroll and swallowed
            // the long press that starts a drag.
            LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth().explorerDragScroll(list)) {
                items(visible, key = { it.id }, contentType = { it.folder }) { row ->
                    render(row, Modifier.animateItem(), false)
                }
                if (loaded[rootId] == null) item { EmptyNote(stringResource(R.string.loading), Modifier.fillMaxWidth()) }
            }
        }
    }
    }

    prompt?.let { operation ->
        val rename = (operation as? TreePrompt.Rename)?.entry
        val creation = operation as? TreePrompt.Create
        val folder = rename?.isDir ?: (creation?.folder == true)
        NameDialog(
            title = stringResource(if (rename != null) {
                if (folder) R.string.rename_folder else R.string.rename_note
            } else if (folder) R.string.new_folder else R.string.new_note_menu),
            initial = rename?.let { if (folder) it.name else DocumentKind.stripSuffix(it.name) }.orEmpty(),
            confirmLabel = stringResource(if (rename != null) R.string.rename else R.string.create),
            allowEmpty = rename == null && !folder,
            error = error,
            onDismiss = { if (!saving) prompt = null },
            onConfirm = { name ->
                if (!saving) {
                    saving = true
                    scope.launch {
                        try {
                            val ok = if (rename != null) {
                                val kind = DocumentKind.ofName(rename.name)
                                val newName = if (folder || kind == null) name else DocumentKind.withSuffix(DocumentKind.stripSuffix(name), kind)
                                editor.renameDocument(rename.documentUri, newName).also { renamed ->
                                    if (renamed && rename.color != null) withContext(Dispatchers.IO) {
                                        editor.moveItemColor(root, rename.parentDocId, rename.name, newName)
                                    }
                                }
                            } else if (creation != null) {
                                withContext(Dispatchers.IO) {
                                    if (folder) editor.createFolder(root, creation.parent, name)
                                    else editor.createBlankNoteFile(root, creation.parent, name) != null
                                }.also { if (it && creation.parent != rootId) tree.expand(creation.parent) }
                            } else false
                            if (ok) {
                                prompt = null
                                onChanged()
                            } else error = context.getString(when {
                                rename != null -> R.string.explorer_rename_failed
                                folder -> R.string.err_create_folder
                                else -> R.string.err_create_note
                            })
                        } finally {
                            saving = false
                        }
                    }
                }
            },
        )
    }
}

private sealed interface TreePrompt {
    data class Create(val parent: String, val folder: Boolean) : TreePrompt
    data class Rename(val entry: BrowseEntry) : TreePrompt
}

@Composable
private fun TreeEntry(
    editor: Editor,
    row: ExplorerTreeRow<BrowseEntry>,
    modifier: Modifier,
    pinned: Boolean,
    expanded: Boolean,
    active: Boolean,
    onExpand: () -> Unit,
    onHover: () -> Unit,
    onClick: () -> Unit,
    onRename: () -> Unit,
) {
    val palette = LocalPalette.current
    val nav = navColorsNow()
    val indent = (row.ancestors.size - 1).coerceAtMost(8)
    val guide = nav.divider.toComposeColor()
    val shape = RoundedCornerShape(10.dp)
    val entry = row.value
    var menu by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val chevron by animateFloatAsState(if (expanded) 90f else 0f, tween(160), label = "Tree chevron")
    Row(
        modifier.fillMaxWidth().padding(horizontal = 6.dp).height(44.dp).clip(shape)
            .background(if (active) nav.pill.toComposeColor() else Color.Transparent)
            .explorerDropTargetOrSource(entry, row, expanded, onHover, pinned) { menu = true }
            .drawBehind {
                repeat(indent) { depth ->
                    val x = (14 + depth * 14).dp.toPx()
                    drawLine(guide, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false else when {
                    event.key == Key.F2 -> { onRename(); true }
                    row.folder && event.key == Key.DirectionRight && !expanded -> { onExpand(); true }
                    row.folder && event.key == Key.DirectionLeft && expanded -> { onExpand(); true }
                    else -> false
                }
            }
            .drawBehind {
                if (focused) drawRect(palette.accent.toComposeColor(), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
            .semantics {
                selected = active
                onLongClick { menu = true; true }
            }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = (indent * 14).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.folder) {
            TreeButton(
                XnotesIcons.chevronRight,
                stringResource(if (expanded) R.string.explorer_collapse_folder else R.string.expand_entry),
                iconModifier = Modifier.rotate(chevron),
                width = 36.dp,
                onClick = onExpand,
            )
        } else Spacer(Modifier.width(36.dp))
        NoteGlyph(entry, Modifier.size(17.dp),
            tint = entry.color?.let { codeTint(it, palette) } ?: if (active) nav.text.toComposeColor() else nav.textDim.toComposeColor())
        Text(
            if (entry.isDir) entry.name else DocumentKind.stripSuffix(entry.name),
            Modifier.weight(1f).padding(start = 10.dp),
            color = (if (active) nav.text else nav.text.withAlpha(0xDD)).toComposeColor(),
            fontSize = 14.sp, fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        VaultBadge(editor, entry)
        Box {
            TreeButton(XnotesIcons.more, stringResource(R.string.more_for, entry.name)) { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                VaultEntryMenu(editor, entry) { menu = false }
                FavouriteMenuItem(editor, entry) { menu = false }
                MenuItem(stringResource(R.string.rename), XnotesIcons.edit, onClick = { menu = false; onRename() })
            }
        }
    }
}

/** A tree row is both a thing to pick up and, for a folder, a place to drop; this applies both in one call. */
@Composable
private fun Modifier.explorerDropTargetOrSource(
    entry: BrowseEntry,
    row: ExplorerTreeRow<BrowseEntry>,
    expanded: Boolean,
    onHover: () -> Unit,
    pinned: Boolean,
    onMenu: () -> Unit,
): Modifier = explorerDragSpot(
    entry,
    destination = if (row.folder) ExplorerDestination(row.id, row.ancestors.toSet()) else null,
    priority = if (pinned) 5 else 4,
    onHold = if (row.folder && !expanded) onHover else null,
    onSelect = onMenu,
)

@Composable
private fun TreeButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    iconModifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = 44.dp,
    onClick: () -> Unit,
) {
    val nav = navColorsNow()
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.size(width, 44.dp).clip(RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) nav.pill.toComposeColor() else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, iconModifier.size(18.dp), tint = nav.textDim.toComposeColor())
    }
}

/** The hairline between the drawer's parts. */
@Composable
internal fun NavHairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(navColorsNow().divider.toComposeColor()))
}

/** A small quiet label above a section of the drawer. */
@Composable
internal fun NavSectionLabel(text: String) {
    Text(
        text.uppercase(), Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        color = navColorsNow().textDim.toComposeColor(), fontSize = 11.sp, fontWeight = FontWeight.Medium,
        letterSpacing = 0.8.sp,
    )
}

/**
 * The note editor's Files drawer: it slides over the page from the left when the tray's Files entry is
 * tapped, and shows the open tabs above the folder tree. Opening a note closes it.
 */
@Composable
internal fun EditorExplorerTree(
    editor: Editor,
    openNote: (String) -> Unit,
    onCloseTabs: (List<Long>) -> Unit,
    content: @Composable () -> Unit,
) {
    val root = editor.browseRoot
    if (root == null) {
        content()
        return
    }
    val tree = rememberExplorerTree(root, editorPane = true)
    val context = LocalContext.current
    val tray = editor.tray
    var revision by remember(root) { mutableIntStateOf(0) }
    ExplorerDragSurface(
        editor, root, selection = { listOf(it) },
        onDrop = { entries, target ->
            editor.launchExplorerMove {
                val moved = moveExplorerEntries(editor, context, root, entries, target)
                if (moved < entries.size) editor.say(context.getString(R.string.err_move_some))
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        ExplorerTreeLayout(
            tree,
            overlay = true,
            shown = tray.filesOpen,
            onHide = { tray.filesOpen = false },
            panel = {
                ExplorerTreePanel(editor, root, tree, revision, if (editor.tabs.strip.focusB) editor.secondary?.currentUri else editor.currentUri,
                    onChanged = { revision++ },
                    onOpenNote = { uri -> tray.filesOpen = false; openNote(uri) },
                    tabsSection = { NavOpenTabs(editor, onCloseTabs) { tray.filesOpen = false } },
                    onClose = { tray.filesOpen = false })
            },
        ) {
            Box(Modifier.fillMaxSize()) { content() }
        }
    }
}
