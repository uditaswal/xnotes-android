package com.xnotes.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.xnotes.R

/** Preferences row for the name that signs comments and replies. */
@Composable
internal fun CommentAuthorPreference(name: String, onChange: (String) -> Unit) {
    DialogField(
        value = name,
        onValueChange = { onChange(it.take(MAX_AUTHOR)) },
        label = stringResource(R.string.comment_pref_author),
        placeholder = stringResource(R.string.comment_author_you),
    )
}

private const val MAX_AUTHOR = 60
