package com.xnotes.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.model.Rgba
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** The colour of a PDF mark, chosen with the shared colour picker. */
@Composable
internal fun PdfMarkColor(ink: Rgba, onChange: (Rgba) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.caption_colour), Modifier.weight(1f), color = palette.text.toComposeColor())
        Box {
            ColorDot(ink.toComposeColor(), selected = true) { picking = true }
            if (picking) ColorPickerPopup(ink, emptyList(), { picking = false }, onChange)
        }
    }
}
