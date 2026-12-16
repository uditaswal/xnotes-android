package com.xnotes.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.search.SearchQuery
import com.xnotes.core.sheet.SheetMatch
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class FindSnapshot(val query: SearchQuery, val sheet: Int?, val revision: Int, val matches: List<SheetMatch>?, val failed: Boolean)

/** Searches the original cell inputs while the grid follows the selected occurrence. */
@Composable
internal fun SheetFindDialog(
    session: SheetSession,
    index: Int,
    onJump: (SheetMatch) -> Unit,
    onClose: () -> Unit,
    onSave: suspend () -> Boolean,
) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var queryText by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var wholeWords by remember { mutableStateOf(false) }
    var workbook by remember { mutableStateOf(false) }
    val query = SearchQuery(queryText, matchCase, wholeWords)
    val sheet = if (workbook) null else index
    val revision = session.revision
    val snapshot by produceState<FindSnapshot?>(null, query, sheet, revision) {
        value = null
        try {
            value = FindSnapshot(query, sheet, revision, session.find(query, sheet), false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            value = FindSnapshot(query, sheet, revision, null, true)
        }
    }
    val current = snapshot?.takeIf { it.query == query && it.sheet == sheet && it.revision == revision }
    val matches = current?.matches.orEmpty()
    var at by remember(query, sheet) { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val selected = matches.getOrNull(at)
    LaunchedEffect(selected, current) {
        if (selected != null) onJump(selected)
    }
    fun step(delta: Int) {
        if (matches.isNotEmpty()) at = (at + delta + matches.size) % matches.size
    }
    fun replace(all: Boolean) {
        val target = if (all) null else selected ?: return
        if (!all && target?.replaceable != true) return
        val replacementText = replacement
        working = true
        scope.launch {
            try {
                val result = session.replace(query, sheet, replacementText, target)
                status = result.replaced to result.skipped
                failed = false
                if (all) at = 0
                else if (result.replaced > 0 && target != null) {
                    val next = session.find(query, sheet)
                    at = next.indexOfFirst { match ->
                        match.sheet > target.sheet || match.sheet == target.sheet &&
                            (match.address.row > target.address.row || match.address.row == target.address.row &&
                                (match.address.column > target.address.column || match.address.column == target.address.column &&
                                    match.start >= target.start + replacementText.length))
                    }.coerceAtLeast(0)
                }
                if (!onSave()) onClose()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                working = false
            }
        }
    }
    SheetDialog(
        title = stringResource(R.string.sheet_find_title),
        onDismiss = { if (!working) onClose() },
        foot = {
            DialogButtons {
                DialogButton(stringResource(R.string.sheet_find_replace), ButtonKind.CONFIRM, enabled = !working && selected?.replaceable == true) { replace(false) }
                DialogButton(stringResource(R.string.sheet_find_all), enabled = !working && matches.isNotEmpty()) { replace(true) }
            }
            DialogButtons {
                DialogButton(stringResource(R.string.close), enabled = !working, onClick = onClose)
            }
        },
    ) {
        Box(Modifier.testTag("sheet-find-query")) {
            DialogField(queryText, { queryText = it; at = 0; status = null; failed = false }, label = stringResource(R.string.sheet_find_query))
        }
        Box(Modifier.testTag("sheet-find-replacement")) {
            DialogField(replacement, { replacement = it; status = null }, label = stringResource(R.string.sheet_find_replacement))
        }
        Text(stringResource(R.string.sheet_find_scope), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DialogButton(stringResource(R.string.sheet_find_current), if (!workbook) ButtonKind.CHOICE else ButtonKind.PLAIN) {
                workbook = false; at = 0; status = null
            }
            DialogButton(stringResource(R.string.sheet_find_workbook), if (workbook) ButtonKind.CHOICE else ButtonKind.PLAIN) {
                workbook = true; at = 0; status = null
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FindToggle(stringResource(R.string.sheet_find_case), matchCase) { matchCase = !matchCase; at = 0; status = null }
            FindToggle(stringResource(R.string.sheet_find_word), wholeWords) { wholeWords = !wholeWords; at = 0; status = null }
        }
        val position = selected?.let {
            stringResource(R.string.sheet_find_position, at + 1, matches.size, "${session.names[it.sheet]}!${it.address}")
        } ?: stringResource(when {
            current?.failed == true || failed -> R.string.sheet_find_failed
            current == null -> R.string.sheet_find_loading
            else -> R.string.sheet_find_none
        })
        Text(position, Modifier.testTag("sheet-find-position"), color = palette.text.toComposeColor(), fontSize = 14.sp)
        if (failed) Text(stringResource(R.string.sheet_find_failed), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
        if (selected != null && !selected.replaceable) Text(stringResource(R.string.sheet_find_skipped_cell), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DialogButton(stringResource(R.string.sheet_find_previous), enabled = !working && matches.isNotEmpty()) { step(-1) }
            DialogButton(stringResource(R.string.sheet_find_next), enabled = !working && matches.isNotEmpty()) { step(1) }
        }
        Text(stringResource(R.string.sheet_find_formula_hint), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
        status?.let {
            Text(stringResource(R.string.sheet_find_summary, it.first, it.second), Modifier.testTag("sheet-find-summary"),
                color = palette.text.toComposeColor(), fontSize = 13.sp)
        }
    }
}

@Composable
private fun FindToggle(label: String, checked: Boolean, toggle: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { toggle() }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, color = palette.text.toComposeColor(), fontSize = 13.sp)
    }
}
