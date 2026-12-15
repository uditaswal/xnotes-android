package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.search.QuickItem
import com.xnotes.core.search.QuickSwitcherRanker
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.NoteSearchIndexer
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Whether the quick switcher is showing; the Home button, the files drawer and Ctrl/Cmd-K all set it. */
internal object QuickSwitcher {
    var open by mutableStateOf(false)
    fun show() { open = true }
    fun toggle() { open = !open }
}

private const val ACTION_NEW_TYPED = "action:new-typed-note"
private const val ACTION_HOME = "action:home"
private const val ACTION_FILES = "action:files"
private const val ACTION_CALENDAR = "action:calendar"
private const val ACTION_READ_ALOUD = "action:read-aloud"
private const val MAX_ROWS = 8
private const val MAX_RECENT_ROWS = 6

/** The palette, composed once above both Home and the editor; draws nothing while it is closed. */
@Composable
internal fun QuickSwitcherHost(editor: Editor, onOpen: (String) -> Unit) {
    if (QuickSwitcher.open) QuickSwitcherSheet(editor, onOpen) { QuickSwitcher.open = false }
}

@Composable
private fun QuickSwitcherSheet(editor: Editor, onOpen: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val root = editor.browseRoot
    val indexer = remember(context) { NoteSearchIndexer.get(context) }
    val updates by indexer.updates.collectAsState()
    val names by produceState(emptyList<Pair<String, String>>(), root, updates) {
        value = if (root == null) emptyList() else withContext(Dispatchers.IO) {
            runCatching { indexer.names(root) }.getOrDefault(emptyList())
        }
    }
    var query by remember { mutableStateOf("") }
    var cursor by remember { mutableIntStateOf(0) }
    val atHome = editor.tabs.home
    val newTyped = stringResource(R.string.quick_action_new_typed_note)
    val goHome = stringResource(R.string.quick_action_home)
    val showFiles = stringResource(R.string.quick_action_files)
    val showCalendar = stringResource(R.string.ux_quick_action_calendar)
    val readAloud = stringResource(R.string.ux_quick_action_read_aloud)

    val recents = remember(editor.recentDocs) {
        editor.recentDocs.filter { DocumentKind.ofName(it.name) != null }.take(MAX_RECENT_ROWS * 4)
            .map { QuickItem(it.uri, DocumentKind.stripSuffix(it.name), QuickItem.Kind.RECENT, it.name) }
    }
    val actions = remember(root, atHome, newTyped, goHome, showFiles, showCalendar, readAloud) {
        buildList {
            if (root != null) add(QuickItem(ACTION_NEW_TYPED, newTyped, QuickItem.Kind.ACTION))
            if (!atHome) add(QuickItem(ACTION_HOME, goHome, QuickItem.Kind.ACTION))
            if (!atHome && root != null) add(QuickItem(ACTION_FILES, showFiles, QuickItem.Kind.ACTION))
            add(QuickItem(ACTION_CALENDAR, showCalendar, QuickItem.Kind.ACTION))
            // Typed notes have no other way to be read aloud without first selecting text.
            if (!atHome) add(QuickItem(ACTION_READ_ALOUD, readAloud, QuickItem.Kind.ACTION))
        }
    }
    val found = remember(names) {
        names.filter { DocumentKind.ofName(it.second) != null }
            .map { (uri, name) -> QuickItem(uri, DocumentKind.stripSuffix(name), QuickItem.Kind.NOTE, name) }
    }
    val rows = remember(query, recents, actions, found) {
        if (query.isBlank()) recents.take(MAX_RECENT_ROWS) + actions
        else QuickSwitcherRanker.rank(query, actions + recents + found, MAX_ROWS)
    }
    val selected = cursor.coerceIn(0, (rows.size - 1).coerceAtLeast(0))

    fun choose(item: QuickItem) {
        onClose()
        when {
            item.kind != QuickItem.Kind.ACTION -> onOpen(item.id)
            item.id == ACTION_HOME -> editor.tabs.showHome()
            item.id == ACTION_FILES -> editor.tray.filesOpen = true
            item.id == ACTION_CALENDAR -> DailyCalendar.show()
            item.id == ACTION_READ_ALOUD -> ReadAloud.start(editor)
            item.id == ACTION_NEW_TYPED -> editor.autosaveScope.launch {
                val made = withContext(Dispatchers.IO) { editor.createQuickTypedNote() }
                if (made == null) editor.say(editor.string(R.string.quick_new_failed)) else onOpen(made)
            }
        }
    }

    SheetDialog(title = stringResource(R.string.quick_switcher), onDismiss = onClose, width = 420.dp) {
        Column(
            Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                    Key.DirectionDown -> { cursor = (selected + 1).coerceAtMost(rows.size - 1); true }
                    Key.DirectionUp -> { cursor = (selected - 1).coerceAtLeast(0); true }
                    else -> false
                }
            },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.testTag("quick-switcher-field")) {
                DialogField(
                    query, { query = it; cursor = 0 }, placeholder = stringResource(R.string.quick_switcher_hint),
                    autoFocus = true, onDone = { rows.getOrNull(selected)?.let(::choose) }, onEscape = onClose,
                )
            }
            if (root == null) QuickHint(stringResource(R.string.quick_switcher_no_folder))
            if (rows.isEmpty() && query.isNotBlank()) QuickHint(stringResource(R.string.quick_switcher_none))
            Column(Modifier.fillMaxWidth().heightIn(max = 380.dp).testTag("quick-switcher-results")) {
                rows.forEachIndexed { i, item ->
                    QuickRow(item, active = i == selected, showLabel = i == 0 || rows[i - 1].kind != item.kind) { choose(item) }
                }
            }
        }
    }
}

@Composable
private fun QuickHint(text: String) {
    Text(
        text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        color = LocalPalette.current.textDim.toComposeColor(), fontSize = 13.sp,
    )
}

@Composable
private fun QuickRow(item: QuickItem, active: Boolean, showLabel: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    if (showLabel) {
        Text(
            stringResource(
                when (item.kind) {
                    QuickItem.Kind.RECENT -> R.string.quick_switcher_recent
                    QuickItem.Kind.ACTION -> R.string.quick_switcher_actions
                    QuickItem.Kind.NOTE -> R.string.quick_switcher_notes
                },
            ).uppercase(),
            Modifier.padding(start = 10.dp, top = 8.dp, bottom = 2.dp),
            color = palette.textDim.toComposeColor(), fontSize = 11.sp, letterSpacing = 0.8.sp,
        )
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
            .background(if (active) palette.accentAlpha(0x26).toComposeColor() else androidx.compose.ui.graphics.Color.Transparent)
            .semantics { selected = active }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(quickIcon(item), null, Modifier.size(18.dp), tint = palette.textDim.toComposeColor())
        Text(
            item.title, Modifier.weight(1f), color = palette.text.toComposeColor(), fontSize = 15.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun quickIcon(item: QuickItem): ImageVector = when {
    item.id == ACTION_NEW_TYPED -> XnotesIcons.plus
    item.id == ACTION_HOME -> XnotesIcons.home
    item.id == ACTION_FILES -> XnotesIcons.folderTree
    item.id == ACTION_CALENDAR -> XnotesIcons.calendarMonth
    item.id == ACTION_READ_ALOUD -> XnotesIcons.speaker
    else -> when (DocumentKind.ofName(item.detail)) {
        DocumentKind.CANVAS -> XnotesIcons.canvas
        DocumentKind.PDF -> XnotesIcons.pdf
        DocumentKind.MARKDOWN -> XnotesIcons.markdownFile
        DocumentKind.SHEET -> XnotesIcons.tableEdit
        else -> XnotesIcons.file
    }
}

/**
 * Makes an empty typed note beside the open note (or in the top folder) and returns its address. The name
 * is [R.string.nav_untitled], made unique; the title field at the top of the note renames it. IO.
 */
internal fun Editor.createQuickTypedNote(): String? {
    val root = browseRoot ?: return null
    val parent = currentUri?.takeIf { !tabs.home }?.let { folderChain(root, it) }?.dropLast(1)?.lastOrNull()?.first
        ?: browseRootDocId(root)
    val made = createPlainMarkdown(root, parent, string(R.string.nav_untitled), "")
    if (made != null) invalidateExplorerTree()
    return made
}
