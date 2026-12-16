package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.search.SearchResults
import com.xnotes.platform.PdfSearchReplaceReport
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Replace tools in the existing Find in note panel. */
@Composable
internal fun NoteReplaceControls(editor: Editor, results: SearchResults?) {
    var expanded by remember(editor) { mutableStateOf(false) }
    var replacement by remember(editor) { mutableStateOf("") }
    var outcome by remember(editor, editor.searchQuery) { mutableStateOf<PdfSearchReplaceReport?>(null) }
    val matches = results?.takeIf { it.query.text == editor.searchQuery }
    val current = editor.searchCurrent
    val palette = LocalPalette.current

    Column(Modifier.padding(horizontal = 8.dp)) {
        TextButton(onClick = { expanded = !expanded }) {
            Text(stringResource(if (expanded) R.string.find_replace_hide else R.string.find_replace_show))
        }
        if (expanded) {
            val label = stringResource(R.string.find_replace_with)
            BasicTextField(
                value = replacement,
                onValueChange = { replacement = it; outcome = null },
                singleLine = true,
                textStyle = TextStyle(color = palette.text.toComposeColor(), fontSize = 13.sp),
                cursorBrush = SolidColor(palette.accent.toComposeColor()),
                modifier = Modifier.fillMaxWidth().testTag("replace-with")
                    .semantics { contentDescription = label }
                    .onFocusChanged { editor.panelFieldFocused = it.isFocused },
                decorationBox = { field ->
                    Box(
                        Modifier.fillMaxWidth().height(36.dp).clip(CircleShape)
                            .background(palette.surface.toComposeColor())
                            .border(1.dp, palette.border.toComposeColor(), CircleShape)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (replacement.isEmpty()) {
                            Text(label, color = palette.textDim.toComposeColor(), fontSize = 13.sp)
                        }
                        field()
                    }
                },
            )
            Row {
                TextButton(
                    enabled = !editor.searchReplaceBusy && current != null &&
                        (matches?.indexOf(current) ?: -1) >= 0,
                    onClick = {
                        editor.replaceSearchMatches(replacement, all = false) { outcome = it }
                    },
                ) { Text(stringResource(R.string.replace)) }
                TextButton(
                    enabled = !editor.searchReplaceBusy && matches?.done == true && matches.count > 0,
                    onClick = {
                        editor.replaceSearchMatches(replacement, all = true) { outcome = it }
                    },
                ) { Text(stringResource(R.string.find_replace_all)) }
            }
            if (editor.searchReplaceBusy) {
                Text(stringResource(R.string.find_replace_busy))
            } else outcome?.let { result ->
                Text(stringResource(R.string.find_replace_result, result.replaced, result.skipped))
                result.reasons.forEach { Text(it) }
            }
        }
    }
}
