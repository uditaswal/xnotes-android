package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.util.DocumentKind
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Favourites section at the top of the Files drawer: the notes the user has pinned, one tap from
 * anywhere. A favourite is the same thing as a note pinned to the top of the explorer, so the two stay in
 * step and both sync with the notes. Draws nothing while there are none. Tapping a row runs [onOpen]; the
 * bookmark at its end removes it.
 */
@Composable
internal fun NavFavourites(editor: Editor, root: String, revision: Int, currentUri: String?, onOpen: (String) -> Unit) {
    val nav = navColorsNow()
    val favourites by produceState(emptyList<BrowseEntry>(), root, revision, editor.treeVersion) {
        value = withContext(Dispatchers.IO) {
            runCatching { editor.loadNotePins(); editor.pinnedEntries(root) }.getOrDefault(emptyList())
        }
    }
    if (favourites.isEmpty()) return
    Column(Modifier.fillMaxWidth().heightIn(max = 200.dp).verticalScroll(rememberScrollState()).testTag("nav-favourites")) {
        NavSectionLabel(stringResource(R.string.nav_favourites))
        for (entry in favourites) {
            key(entry.documentUri) {
                val active = entry.documentUri == currentUri
                val title = DocumentKind.stripSuffix(entry.name)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) nav.pill.toComposeColor() else Color.Transparent)
                        .semantics { selected = active }
                        .clickable(role = Role.Button) { onOpen(entry.documentUri) }
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NoteGlyph(entry, Modifier.size(17.dp), tint = (if (active) nav.text else nav.textDim).toComposeColor())
                    Text(
                        title, Modifier.weight(1f), color = nav.text.toComposeColor(), fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.nav_remove_favourite)) {
                                setFavourite(editor, entry.documentUri, false)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(XnotesIcons.bookmarkFilled, stringResource(R.string.nav_remove_favourite), Modifier.size(15.dp),
                            tint = nav.textDim.toComposeColor())
                    }
                }
            }
        }
        NavHairline()
    }
}

/** The tree row menu's entry for a note: add it to the favourites, or take it out. Folders have none. */
@Composable
internal fun FavouriteMenuItem(editor: Editor, entry: BrowseEntry, onDone: () -> Unit) {
    if (entry.isDir) return
    val on = editor.isNotePinned(entry.documentUri)
    MenuItem(
        stringResource(if (on) R.string.nav_remove_favourite else R.string.nav_add_favourite),
        if (on) XnotesIcons.bookmarkFilled else XnotesIcons.bookmark,
        onClick = { onDone(); setFavourite(editor, entry.documentUri, !on) },
    )
}

/** Pins or unpins [uri] off the main thread, then refreshes the drawer; says so when the write failed. */
private fun setFavourite(editor: Editor, uri: String, favourite: Boolean) {
    editor.autosaveScope.launch {
        val ok = withContext(Dispatchers.IO) { runCatching { editor.setNotePinned(uri, favourite) }.getOrDefault(false) }
        if (ok) editor.invalidateExplorerTree() else editor.say(editor.string(R.string.nav_favourite_failed))
    }
}

/** The drawer's first row: opens the quick switcher, the way a search field would. */
@Composable
internal fun NavQuickSwitcherRow() {
    val nav = navColorsNow()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp).height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button) { QuickSwitcher.show() }
            .testTag("nav-quick-switcher")
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(XnotesIcons.search, null, Modifier.size(17.dp), tint = nav.textDim.toComposeColor())
        Text(stringResource(R.string.quick_switcher), color = nav.textDim.toComposeColor(), fontSize = 14.sp, maxLines = 1)
    }
}
