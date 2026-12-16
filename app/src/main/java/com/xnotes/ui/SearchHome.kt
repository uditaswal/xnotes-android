package com.xnotes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.search.NoteText
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.NoteSearchIndex
import com.xnotes.platform.NoteSearchIndexer
import com.xnotes.platform.SearchHit
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun SearchHome(editor: Editor, content: @Composable () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    LibrarySearch(editor, query, { query = it }, whenEmpty = content)
}

@Composable
internal fun LibrarySearch(
    editor: Editor,
    query: String,
    onQuery: (String) -> Unit,
    autoFocus: Boolean = false,
    whenEmpty: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val root = editor.browseRoot
    val indexer = remember(context) { NoteSearchIndexer.get(context) }
    val updates by indexer.updates.collectAsState()
    val indexing by indexer.indexing.collectAsState()
    val focus = LocalFocusManager.current
    var debounced by remember { mutableStateOf("") }
    var hits by remember(root) { mutableStateOf(emptyList<SearchHit>()) }
    var shownQuery by remember(root) { mutableStateOf("") }

    LaunchedEffect(query) {
        if (query.isNotBlank()) delay(130)
        debounced = query
    }
    LaunchedEffect(root, debounced, updates) {
        val next = if (root == null || debounced.isBlank()) emptyList() else withContext(Dispatchers.IO) {
            runCatching { indexer.search(root, debounced) }.getOrDefault(emptyList())
        }
        hits = next
        shownQuery = debounced
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).testTag("library-search-field")) {
                DialogField(
                    query, onQuery, placeholder = stringResource(R.string.note_search_hint),
                    autoFocus = autoFocus, onDone = { focus.clearFocus() },
                    onEscape = { onQuery(""); focus.clearFocus() },
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(XnotesIcons.close, stringResource(R.string.clear), tint = LocalPalette.current.text.toComposeColor())
                }
            }
        }
        if (query.isBlank()) {
            whenEmpty()
        } else {
            // The last results stay while the next query runs, dimmed, so the list does not flicker per key.
            val settled = shownQuery == query
            if (settled) {
                when {
                    root == null -> LibraryHint(stringResource(R.string.note_search_no_folder))
                    indexing && hits.isEmpty() -> LibraryHint(stringResource(R.string.note_search_indexing))
                    hits.isEmpty() -> LibraryHint(stringResource(R.string.note_search_none))
                }
                // Only when nothing was found, so a build without handwriting search doesn't nag on every query.
                if (root != null && !indexing && hits.isEmpty() && !indexer.supportsHandwriting) {
                    LibraryHint(stringResource(R.string.note_search_handwriting_full))
                }
            }
            androidx.compose.foundation.layout.Box(Modifier.alpha(if (settled) 1f else 0.55f)) {
                LibrarySearchResults(hits) { hit ->
                    focus.clearFocus()
                    onQuery("")
                    editor.openLibrarySearchHit(hit)
                }
            }
        }
    }
}

@Composable
private fun LibrarySearchResults(hits: List<SearchHit>, onOpen: (SearchHit) -> Unit) {
    val palette = LocalPalette.current
    LazyColumn(Modifier.fillMaxWidth().testTag("library-search-results")) {
        items(hits, key = { it.id }) { hit ->
            val location = hit.location
            val caption = when {
                location.target == NoteText.Target.TITLE -> null
                DocumentKind.ofName(hit.name) == DocumentKind.MARKDOWN -> null
                DocumentKind.ofName(hit.name) == DocumentKind.SHEET -> location.cell?.let {
                    stringResource(R.string.note_search_sheet_cell, location.page + 1, it.toString())
                } ?: stringResource(R.string.note_search_sheet, location.page + 1)
                else -> stringResource(R.string.note_search_page, location.page + 1)
            }
            Column(
                Modifier.fillMaxWidth().clickable { onOpen(hit) }.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    hit.title, style = MaterialTheme.typography.titleSmall, color = palette.text.toComposeColor(),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (caption != null) {
                    Text(caption, style = MaterialTheme.typography.labelSmall, color = palette.textDim.toComposeColor())
                }
                val snippet = remember(hit.snippet) {
                    buildAnnotatedString {
                        val parts = hit.snippet.replace('\n', ' ').split(NoteSearchIndex.MATCH_START)
                        append(parts.first())
                        for (part in parts.drop(1)) {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part.substringBefore(NoteSearchIndex.MATCH_END)) }
                            append(part.substringAfter(NoteSearchIndex.MATCH_END, ""))
                        }
                    }
                }
                Text(
                    snippet, style = MaterialTheme.typography.bodySmall, color = palette.textDim.toComposeColor(),
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LibraryHint(message: String) {
    Text(
        message, Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall, color = LocalPalette.current.textDim.toComposeColor(),
    )
}
