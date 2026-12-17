package com.xnotes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.template.TemplateKind
import com.xnotes.format.TemplateVisual
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Edits common paper settings while leaving the template's artwork in place. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TemplateVisualControls(value: TemplateVisual, change: (TemplateVisual) -> Unit) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DialogField(value.name, { change(value.copy(name = it.take(100))) }, label = stringResource(R.string.template_visual_name))
        Text(stringResource(R.string.template_visual_kind), color = palette.textDim.toComposeColor())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((kind, label) in listOf(TemplateKind.PAGE to R.string.template_visual_page, TemplateKind.COVER to R.string.template_visual_cover)) {
                SheetButton(stringResource(label), kind = if (value.kind == kind) ButtonKind.CHOICE else ButtonKind.PLAIN) {
                    change(value.copy(kind = kind))
                }
            }
        }
        Text(stringResource(R.string.template_visual_paper), color = palette.textDim.toComposeColor())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((paper, label) in listOf(
                TemplateVisual.Paper.INHERIT to R.string.template_visual_inherit,
                TemplateVisual.Paper.WHITE to R.string.template_visual_white,
                TemplateVisual.Paper.CREAM to R.string.template_visual_cream,
                TemplateVisual.Paper.BLUE to R.string.template_visual_blue,
                TemplateVisual.Paper.GREEN to R.string.template_visual_green,
            )) SheetButton(stringResource(label), kind = if (value.paper == paper) ButtonKind.CHOICE else ButtonKind.PLAIN) {
                change(value.copy(paper = paper))
            }
        }
        Text(stringResource(R.string.template_visual_pattern), color = palette.textDim.toComposeColor())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((pattern, label) in listOf(
                TemplateVisual.Pattern.NONE to R.string.template_pattern_blank,
                TemplateVisual.Pattern.RULED to R.string.template_pattern_ruled,
                TemplateVisual.Pattern.GRID to R.string.template_pattern_grid,
                TemplateVisual.Pattern.DOTS to R.string.template_pattern_dots,
            )) SheetButton(stringResource(label), kind = if (value.pattern == pattern) ButtonKind.CHOICE else ButtonKind.PLAIN) {
                change(value.copy(pattern = pattern))
            }
        }
        if (value.pattern != TemplateVisual.Pattern.NONE) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.template_visual_spacing, value.spacing), color = palette.text.toComposeColor())
                val less = stringResource(R.string.template_visual_less)
                val more = stringResource(R.string.template_visual_more)
                SheetButton("−", Modifier.semantics { contentDescription = less }, enabled = value.spacing > 3) {
                    change(value.copy(spacing = value.spacing - 1))
                }
                SheetButton("+", Modifier.semantics { contentDescription = more }, enabled = value.spacing < 20) {
                    change(value.copy(spacing = value.spacing + 1))
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((tone, label) in listOf(TemplateVisual.Tone.INK to R.string.template_visual_ink, TemplateVisual.Tone.ACCENT to R.string.template_visual_accent)) {
                    SheetButton(stringResource(label), kind = if (value.tone == tone) ButtonKind.CHOICE else ButtonKind.PLAIN) {
                        change(value.copy(tone = tone))
                    }
                }
            }
        }
        Text(stringResource(R.string.template_visual_help), color = palette.textDim.toComposeColor())
        Text(stringResource(R.string.template_visual_preview), color = palette.textDim.toComposeColor())
        val paper = value.paper.hex?.let { Color(android.graphics.Color.parseColor(it)) } ?: palette.paper.toComposeColor()
        val ink = (if (value.tone == TemplateVisual.Tone.INK) palette.text else palette.accent).toComposeColor().copy(alpha = 0.25f)
        Canvas(Modifier.width(100.dp).height(141.dp)) {
            drawRect(paper)
            val step = size.width * value.spacing / 210f
            if (step > 0f && value.pattern != TemplateVisual.Pattern.NONE) {
                var y = 0f
                while (y <= size.height) {
                    if (value.pattern == TemplateVisual.Pattern.DOTS) {
                        var x = 0f
                        while (x <= size.width) { drawCircle(ink, size.width * 0.35f / 210f, Offset(x, y)); x += step }
                    } else drawLine(ink, Offset(0f, y), Offset(size.width, y), size.width * 0.25f / 210f)
                    y += step
                }
                if (value.pattern == TemplateVisual.Pattern.GRID) {
                    var x = 0f
                    while (x <= size.width) {
                        drawLine(ink, Offset(x, 0f), Offset(x, size.height), size.width * 0.25f / 210f)
                        x += step
                    }
                }
            }
        }
    }
}
