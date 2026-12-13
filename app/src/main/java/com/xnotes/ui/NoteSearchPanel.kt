package com.xnotes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.platform.NoteSearchIndex
import com.xnotes.platform.NoteSearchIndexer
import com.xnotes.platform.SearchHit
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Search across every note in the open folder. The index is brought up to date when the tab
 * opens (only changed notes are read), then queries run against it as the user types.
 */
@Composable
internal fun NoteSearchPanel(editor: Editor) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val root = editor.browseRoot
    val index = remember { NoteSearchIndex(context) }
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var indexing by remember { mutableStateOf(root != null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(root) {
        if (root == null) return@LaunchedEffect
        indexing = true
        withContext(Dispatchers.IO) { NoteSearchIndexer.refresh(context, root, index) }
        indexing = false
    }
    LaunchedEffect(query, indexing) {
        delay(150)
        hits = if (query.isBlank()) emptyList() else withContext(Dispatchers.IO) { index.search(query) }
    }

    Column {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            DialogField(query, { query = it }, placeholder = stringResource(R.string.note_search_hint), autoFocus = true)
        }
        when {
            root == null -> Hint(stringResource(R.string.note_search_no_folder))
            indexing && hits.isEmpty() -> Hint(stringResource(R.string.note_search_indexing))
            query.isNotBlank() && hits.isEmpty() -> Hint(stringResource(R.string.note_search_none))
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(hits, key = { it.uri + "#" + it.page }) { hit ->
                Column(
                    Modifier.fillMaxWidth()
                        .clickable { scope.launch { editor.openAsync(hit.uri, hit.title) } }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(hit.title, style = MaterialTheme.typography.titleSmall, color = palette.text.toComposeColor(),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(hit.snippet.replace('\n', ' '), style = MaterialTheme.typography.bodySmall,
                        color = palette.textDim.toComposeColor(), maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
        color = LocalPalette.current.textDim.toComposeColor())
}
