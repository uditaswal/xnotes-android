package com.xnotes.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** The Notes tab searches the same library as Home. */
@Composable
internal fun NoteSearchPanel(editor: Editor) {
    var query by remember { mutableStateOf("") }
    LibrarySearch(editor, query, { query = it }, autoFocus = true)
}
