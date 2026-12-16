package com.xnotes.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.text.CalloutKind
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.InputRules
import com.xnotes.core.text.ListKind
import com.xnotes.core.text.Paragraph
import com.xnotes.ui.icons.XnotesIcons

/** More portable editing actions stay reachable beside the scrolling typed toolbar. */
@Composable
internal fun TypedNoteEditingMenu(editor: Editor, paragraph: Paragraph?, style: CharStyle) {
    var open by remember { mutableStateOf(false) }
    var equation by remember { mutableStateOf(false) }
    val inCell = paragraph?.table != null
    val inList = paragraph != null && paragraph.list != ListKind.NONE
    Box {
        ToolbarIcon(XnotesIcons.more, stringResource(R.string.typed_edit_more), active = open) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun choice(label: Int, active: Boolean = false, available: Boolean = true, apply: () -> Unit) {
                DropdownMenuItem(
                    text = { androidx.compose.material3.Text(stringResource(label)) },
                    selected = active,
                    enabled = available,
                    onClick = { open = false; apply() },
                )
            }
            choice(R.string.underline, style.underline) { editor.flowToggleUnderline() }
            choice(R.string.strikethrough, style.strike) { editor.flowToggleStrike() }
            choice(R.string.typed_edit_inline_code, style.code) { editor.flowSetChar { it.copy(code = !style.code) } }
            choice(R.string.code_block, paragraph?.codeLang != null, !inCell) { editor.flowToggleCode() }
            choice(R.string.equation, style.math) {
                if (editor.flowText.selection.collapsed) equation = true else editor.flowToggleMath()
            }
            MenuDivider()
            choice(R.string.quote, available = !inCell && paragraph?.quote == null) { editor.flowStartQuote(null) }
            choice(R.string.typed_edit_callout, available = !inCell && paragraph?.quote == null) {
                editor.flowStartQuote(CalloutKind.NOTE)
            }
            choice(R.string.typed_edit_divider, available = !inCell && paragraph?.codeLang == null) {
                editor.flowText.flushBurst()
                editor.flowText.mirrorStale = true
                val edit = InputRules.insertDivider(editor.liveFlow, editor.flowText.selection.normalized().start)
                editor.flowText.commitEdit(edit.command, edit.caret)
            }
            choice(R.string.indent, available = !inCell && inList) { editor.flowIndent(1) }
            choice(R.string.outdent, available = !inCell && inList && (paragraph?.indent ?: 0) > 0) { editor.flowIndent(-1) }
        }
    }
    if (equation) {
        var latex by remember { mutableStateOf("") }
        val dismiss: () -> Unit = {
            equation = false
            editor.flowText.requestIme()
        }
        SheetDialog(
            title = stringResource(R.string.equation),
            onDismiss = dismiss,
            foot = {
                ConfirmButtons(stringResource(R.string.insert), dismiss, enabled = latex.isNotBlank()) {
                    editor.flowInsertMath(latex)
                    dismiss()
                }
            },
        ) {
            DialogField(latex, { latex = it }, label = stringResource(R.string.typed_edit_latex), autoFocus = true)
        }
    }
}
