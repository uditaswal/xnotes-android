package com.xnotes.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.xnotes.R

/** Finger input is shared by the paged editor and the infinite canvas. */
@Composable
internal fun FingerDrawingMenu(editor: Editor) {
    val enabled = remember(editor, editor.prefsVersion) { editor.preferences.fingerDraws }
    MenuCard(listOf({
        MenuSwitch(stringResource(R.string.finger_drawing_toggle), enabled) { draws ->
            editor.applyPreferences(editor.preferences.copy(fingerDraws = draws))
        }
    }))
}
