package com.xnotes.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.search.SearchQuery
import com.xnotes.core.search.SearchResults
import com.xnotes.platform.PdfSearchReplaceReport
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Keep the replace controls usable even when the keyboard leaves little of the Find panel visible. */
@Composable
internal fun NoteReplaceControls(editor: Editor, results: SearchResults?, onClose: () -> Unit) {
    var replacement by remember(editor) { mutableStateOf("") }
    var outcome by remember(editor, editor.searchQuery) { mutableStateOf<PdfSearchReplaceReport?>(null) }
    val query = SearchQuery(editor.searchQuery, editor.searchMatchCase, editor.searchWholeWords)
    val matches = results?.takeIf { it.query == query }
    val at = editor.searchCurrent?.let { matches?.indexOf(it) } ?: -1
    val busy = editor.searchReplaceBusy
    val palette = LocalPalette.current

    SheetDialog(
        title = stringResource(R.string.find_replace_show),
        onDismiss = { if (!busy) onClose() },
        foot = {
            DialogButtons {
                DialogButton(stringResource(R.string.replace), ButtonKind.CONFIRM, enabled = !busy && at >= 0) {
                    editor.replaceSearchMatches(replacement, all = false) { outcome = it }
                }
                DialogButton(stringResource(R.string.find_replace_all), enabled = !busy && matches?.done == true && matches.count > 0) {
                    editor.replaceSearchMatches(replacement, all = true) { outcome = it }
                }
            }
            DialogButtons { DialogButton(stringResource(R.string.close), enabled = !busy, onClick = onClose) }
        },
    ) {
        DialogField(
            editor.searchQuery, editor::searchFor, label = stringResource(R.string.find_in_note),
        )
        Box(Modifier.testTag("replace-with")) {
            DialogField(replacement, { replacement = it; outcome = null }, label = stringResource(R.string.find_replace_with))
        }
        Row {
            DialogButton(stringResource(R.string.previous_match), enabled = !busy && at >= 0) { editor.searchStep(false) }
            DialogButton(stringResource(R.string.next_match), enabled = !busy && at >= 0) { editor.searchStep(true) }
        }
        val status = when {
            busy -> stringResource(R.string.find_replace_busy)
            at >= 0 && matches != null -> stringResource(R.string.find_replace_position, at + 1, matches.count)
            matches?.done == true -> stringResource(R.string.no_matches)
            else -> null
        }
        status?.let { Text(it, color = palette.textDim.toComposeColor(), fontSize = 13.sp) }
        outcome?.let { result ->
            Text(stringResource(R.string.find_replace_result, result.replaced, result.skipped))
            result.reasons.forEach { Text(it, color = palette.textDim.toComposeColor(), fontSize = 13.sp) }
        }
    }
}
