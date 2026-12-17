package com.xnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.core.template.TemplateKind
import com.xnotes.core.template.TemplateStarter
import com.xnotes.format.TemplateReader
import com.xnotes.platform.TemplateLibrary
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** Edit a template's source and save a new library copy. Pictures remain in packaged templates. */
@Composable
internal fun CustomTemplateEditor(
    kind: TemplateKind,
    source: TemplateLibrary.Entry?,
    onDismiss: () -> Unit,
    onSave: (String, TemplateLibrary.Entry?, (String?) -> Unit) -> Unit,
) {
    var json by rememberSaveable(source?.key, kind) {
        mutableStateOf(source?.text ?: TemplateStarter.json(kind, TemplateStarter.Pattern.BLANK))
    }
    var starterMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val parsed = remember(json) {
        if (json.toByteArray(Charsets.UTF_8).size > TemplateReader.MAX_BYTES) null
        else runCatching { TemplateReader.read(json) }.getOrNull()
    }
    val palette = LocalPalette.current
    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(16.dp).widthIn(max = 600.dp),
            shape = MaterialTheme.shapes.large,
            color = palette.menuBg.toComposeColor(),
        ) {
            Column(
                Modifier.heightIn(max = 700.dp).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(if (source == null) R.string.template_create_custom else R.string.template_edit_copy),
                    style = MaterialTheme.typography.titleLarge, color = palette.text.toComposeColor())
                Text(stringResource(R.string.template_editor_help), color = palette.textDim.toComposeColor())
                if (source == null) {
                    androidx.compose.foundation.layout.Box {
                        OutlinedButton(onClick = { starterMenu = true }, enabled = !busy) {
                            Text(stringResource(R.string.template_choose_starter))
                        }
                        DropdownMenu(expanded = starterMenu, onDismissRequest = { starterMenu = false }) {
                            for ((pattern, label) in listOf(
                                TemplateStarter.Pattern.BLANK to R.string.template_pattern_blank,
                                TemplateStarter.Pattern.RULED to R.string.template_pattern_ruled,
                                TemplateStarter.Pattern.GRID to R.string.template_pattern_grid,
                                TemplateStarter.Pattern.DOTS to R.string.template_pattern_dots,
                            )) {
                                MenuItem(stringResource(label), XnotesIcons.file) {
                                    json = TemplateStarter.json(kind, pattern)
                                    saveError = null
                                    starterMenu = false
                                }
                            }
                        }
                    }
                    Text(stringResource(R.string.template_starter_help), color = palette.textDim.toComposeColor(),
                        style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = json,
                    onValueChange = { if (it.length <= TemplateReader.MAX_BYTES) { json = it; saveError = null } },
                    modifier = Modifier.fillMaxWidth().testTag("custom-template-source"),
                    label = { Text(stringResource(R.string.template_source)) },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    minLines = 6,
                    maxLines = 12,
                    enabled = !busy,
                    isError = parsed == null,
                )
                Text(
                    saveError ?: parsed?.let { stringResource(R.string.template_valid_name, it.name) }
                        ?: stringResource(R.string.template_invalid_source),
                    color = (if (saveError != null || parsed == null) palette.danger else palette.textDim).toComposeColor(),
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) }
                    Button(enabled = parsed != null && !busy, onClick = {
                        busy = true
                        onSave(json, source) { error ->
                            busy = false
                            if (error == null) onDismiss() else saveError = error
                        }
                    }) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}
