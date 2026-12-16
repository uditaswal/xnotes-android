package com.xnotes.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable

/**
 * Whether the soft keyboard is up. The typed note folds away its cover, icon and file banner while it
 * is, so on a phone the text being written keeps more than a few lines of room.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun typedNoteKeyboardUp(): Boolean = WindowInsets.isImeVisible
