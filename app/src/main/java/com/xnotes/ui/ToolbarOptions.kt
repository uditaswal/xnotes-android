package com.xnotes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.tools.Tool
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Edit the actual swatches shown by both toolbars for the current appearance. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolbarColorPreferences(editor: Editor) {
    val palette = LocalPalette.current
    var editing by remember { mutableStateOf<Int?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        editor.toolbarColors.take(editor.toolbarColorCount).forEachIndexed { index, color ->
            val label = stringResource(R.string.toolbar_swatch_number, index + 1)
            Box(
                Modifier.size(36.dp)
                    .testTag("toolbar-swatch-$index")
                    .semantics { contentDescription = label }
                    .border(1.dp, palette.border.toComposeColor(), CircleShape)
                    .padding(4.dp)
                    .background(color.toComposeColor(), CircleShape)
                    .clickable(role = Role.Button) { editing = index },
            ) {
                if (editing == index) {
                    ColorPickerPopup(
                        initial = color,
                        recents = editor.recentColors,
                        onDismiss = { editor.finishToolbarColorPreference(index); editing = null },
                        onPick = { editor.setToolbarColorPreference(index, it) },
                    )
                }
            }
        }
    }
}

/** The pinned tool name and cancel action remain available when the rail scrolls. */
@Composable
internal fun ActiveToolStatus(tool: Tool, onCancel: () -> Unit) {
    ActiveToolbarStatus(tool.labelRes, tool != Tool.PAN, onCancel)
}

/** A hidden mode still needs a visible way to cancel it. */
@Composable
internal fun ActiveToolbarStatus(@StringRes labelRes: Int, canCancel: Boolean, onCancel: () -> Unit) {
    val palette = LocalPalette.current
    val name = stringResource(labelRes)
    val active = stringResource(R.string.toolbar_active_tool, name)
    val cancel = stringResource(R.string.toolbar_cancel_tool)
    val vertical = LocalBar.current.vertical
    val label: @Composable () -> Unit = {
        Text(
            name, color = palette.text.toComposeColor(), fontSize = 10.sp,
            maxLines = if (vertical) 2 else 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.semantics { contentDescription = active },
        )
    }
    val button: @Composable () -> Unit = {
        if (canCancel) {
            Box(
                Modifier.size(32.dp).clickable(role = Role.Button, onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) { Icon(XnotesIcons.close, cancel, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp)) }
        }
    }
    if (vertical) {
        Column(Modifier.width(LocalBar.current.thickness).padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            label()
            button()
        }
    } else {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            label()
            button()
        }
    }
}
