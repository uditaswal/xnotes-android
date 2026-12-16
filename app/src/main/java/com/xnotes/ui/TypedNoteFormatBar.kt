package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import com.xnotes.R
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.ListKind
import com.xnotes.core.text.MarkdownParser
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TypedNoteFormatBar(editor: Editor, focused: Boolean) {
    editor.flowSelTick
    editor.contentVersion
    var table by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf<FlowRange?>(null) }
    val doc = editor.state.document
    // A hardware keyboard (tablet, DeX, Chromebook) shows no soft keyboard, but the bar is just as needed there.
    val config = LocalConfiguration.current
    val hardKeyboard = config.keyboard == android.content.res.Configuration.KEYBOARD_QWERTY &&
        config.hardKeyboardHidden == android.content.res.Configuration.HARDKEYBOARDHIDDEN_NO
    if (focused && !editor.readOnly && editor.flowEditingActive && (WindowInsets.isImeVisible || hardKeyboard)) {
        val paragraph = editor.flowCaretParagraph()
        val style = editor.flowCaretStyle()
        val inCell = paragraph?.table != null
        CompositionLocalProvider(LocalTipSide provides TipSide.ABOVE) {
            Row(
                Modifier.fillMaxWidth().height(48.dp)
                    .background(LocalPalette.current.panel.toComposeColor()).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolbarIcon(XnotesIcons.checkboxItem, stringResource(R.string.checkbox_item), paragraph?.list == ListKind.CHECK, !inCell) {
                    editor.flowToggleList(ListKind.CHECK)
                }
                ToolbarIcon(Icons.AutoMirrored.Filled.FormatListBulleted, stringResource(R.string.bullet_list), paragraph?.list == ListKind.BULLET, !inCell) {
                    editor.flowToggleList(ListKind.BULLET)
                }
                ToolbarIcon(Icons.Filled.FormatListNumbered, stringResource(R.string.ordered_list), paragraph?.list == ListKind.ORDERED, !inCell) {
                    editor.flowToggleList(ListKind.ORDERED)
                }
                HeadingButton(editor, paragraph?.headingLevel ?: 0, enabled = !inCell)
                ToolbarIcon(XnotesIcons.chevronRight, stringResource(R.string.fold_toggle), paragraph?.quote?.toggle == true, !inCell) {
                    editor.flowStartQuote(null, toggle = true)
                }
                ToolbarIcon(Icons.Filled.FormatBold, stringResource(R.string.bold), style.bold) { editor.flowToggleBold() }
                ToolbarIcon(Icons.Filled.FormatItalic, stringResource(R.string.italic), style.italic) { editor.flowToggleItalic() }
                ToolbarIcon(XnotesIcons.highlight, stringResource(R.string.typed_note_highlight), style.highlight != null) {
                    editor.flowSetCharHighlight(if (style.highlight == null) CharStyle.DEFAULT_HIGHLIGHT else null)
                }
                ToolbarIcon(XnotesIcons.image, stringResource(R.string.md_insert_image), enabled = editor.canEmbedFlowImage()) {
                    editor.requestFlowImage()
                }
                ToolbarIcon(XnotesIcons.tableEdit, stringResource(R.string.insert_table), enabled = !inCell) { table = true }
                ToolbarIcon(XnotesIcons.link, stringResource(R.string.typed_note_insert_link), style.link != null) {
                    link = editor.flowText.selection
                }
                ToolbarIcon(XnotesIcons.undo, stringResource(R.string.undo), enabled = editor.canUndo || editor.flowText.hasTypingBurst) { editor.undo() }
                ToolbarIcon(XnotesIcons.redo, stringResource(R.string.redo), enabled = editor.canRedo && !editor.flowText.hasTypingBurst) { editor.redo() }
            }
        }
    }
    if (table) TableDialog(editor, null) { table = false }
    link?.let { range ->
        TypedNoteLinkDialog(
            onDismiss = {
                link = null
                editor.flowText.requestIme()
            },
            onInsert = { label, address ->
                link = null
                if (editor.flowText.active && editor.state.document === doc && !editor.readOnly) {
                    editor.flowText.setSelection(range)
                    if (range.collapsed) editor.flowText.replaceExternal(range, label, editor.flowCaretStyle().copy(link = address))
                    else editor.flowSetChar { it.copy(link = address) }
                    editor.flowText.requestIme()
                }
            },
        )
    }
}

@Composable
private fun TypedNoteLinkDialog(onDismiss: () -> Unit, onInsert: (String, String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val address = MarkdownParser.linkTarget(text)
    SheetDialog(
        title = stringResource(R.string.typed_note_insert_link),
        onDismiss = onDismiss,
        foot = {
            ConfirmButtons(stringResource(R.string.insert), onDismiss, enabled = address != null) {
                if (address != null) onInsert(text.trim(), address)
            }
        },
    ) {
        DialogField(text, { text = it }, label = stringResource(R.string.typed_note_link_address), autoFocus = true)
    }
}
