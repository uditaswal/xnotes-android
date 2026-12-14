package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.util.DocumentKind
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.toComposeColor

/**
 * The Open tabs section of the Files drawer: one row per open note, the one on screen as a pill. Tapping
 * a row switches to it and runs [onPicked]; the cross closes it through [onClose], which asks about unsaved
 * edits as the tab strip's own cross does.
 */
@Composable
internal fun NavOpenTabs(editor: Editor, onClose: (List<Long>) -> Unit, onPicked: () -> Unit) {
    val nav = navColorsNow()
    val tabs = editor.tabs
    val order = tabs.strip.order
    if (order.isEmpty()) return
    val shown = tabs.strip.shown
    Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
        NavSectionLabel(stringResource(R.string.nav_open_tabs))
        for (id in order) {
            val tab = tabs[id] ?: continue
            key(id) {
                val active = id in shown && !tabs.home
                val title = tab.title.ifBlank { stringResource(R.string.nav_untitled) }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) nav.pill.toComposeColor() else Color.Transparent)
                        .semantics { selected = active }
                        .clickable(role = Role.Button) { tabs.select(id); onPicked() }
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(tabIcon(tab.kind), null, Modifier.size(17.dp),
                        tint = (if (active) nav.text else nav.textDim).toComposeColor())
                    Text(
                        title, Modifier.weight(1f),
                        color = nav.text.toComposeColor(), fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.nav_close_tab, title)) {
                                onClose(listOf(id))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(XnotesIcons.close, stringResource(R.string.nav_close_tab, title), Modifier.size(15.dp),
                            tint = nav.textDim.toComposeColor())
                    }
                }
            }
        }
    }
}

private fun tabIcon(kind: DocumentKind): ImageVector = when (kind) {
    DocumentKind.CANVAS -> XnotesIcons.canvas
    DocumentKind.PDF -> XnotesIcons.pdf
    DocumentKind.NOTE -> XnotesIcons.file
    DocumentKind.MARKDOWN -> XnotesIcons.markdownFile
    DocumentKind.SHEET -> XnotesIcons.tableEdit
}
