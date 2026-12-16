package com.xnotes.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.search.SearchResults
import com.xnotes.platform.PdfSearchReplaceReport

/** Replace tools in the existing Find in note panel. */
@Composable
internal fun NoteReplaceControls(editor: Editor, results: SearchResults?) {
    var expanded by remember(editor) { mutableStateOf(false) }
    var replacement by remember(editor) { mutableStateOf("") }
    var outcome by remember(editor, editor.searchQuery) { mutableStateOf<PdfSearchReplaceReport?>(null) }
    val matches = results?.takeIf { it.query.text == editor.searchQuery }
    val current = editor.searchCurrent

    Column(Modifier.padding(horizontal = 8.dp)) {
        TextButton(onClick = { expanded = !expanded }) {
            Text(stringResource(if (expanded) R.string.find_replace_hide else R.string.find_replace_show))
        }
        if (expanded) {
            OutlinedTextField(
                value = replacement,
                onValueChange = { replacement = it; outcome = null },
                label = { Text(stringResource(R.string.find_replace_with)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("replace-with").onFocusChanged { editor.panelFieldFocused = it.isFocused },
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
