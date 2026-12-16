package com.xnotes.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.md.MarkdownLinks
import com.xnotes.core.md.MarkdownSource
import com.xnotes.core.md.NoteIndex
import com.xnotes.core.model.Document
import com.xnotes.core.model.PageStyle
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TemplateSettings
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.tools.ToolbarItem
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import org.json.JSONObject

/** The typed-note templates, in gallery order; [asset] is the file under `assets/md_templates`. */
enum class MarkdownNoteTemplate(val asset: String?, val label: Int, val description: Int) {
    BLANK(null, R.string.markdown_blank, R.string.template_start_blank),
    TODO_LIST("todo-list.md", R.string.template_name_todo_list, R.string.template_desc_todo_list),
    DAILY_TIMETABLE("daily-timetable.md", R.string.template_name_daily_timetable, R.string.template_desc_daily_timetable),
    WEEKLY_PLANNER("weekly-planner.md", R.string.template_name_weekly_planner, R.string.template_desc_weekly_planner),
    REMINDERS("reminders.md", R.string.template_name_reminders, R.string.template_desc_reminders),
    MEETING_NOTES("meeting-notes.md", R.string.markdown_meeting_notes, R.string.template_desc_meeting_notes),
    PROJECT_TRACKER("project-tracker.md", R.string.template_name_project_tracker, R.string.template_desc_project_tracker),
    CORNELL_NOTES("cornell-notes.md", R.string.template_name_cornell_notes, R.string.template_desc_cornell_notes),
    READING_NOTES("reading-notes.md", R.string.template_name_reading_notes, R.string.template_desc_reading_notes),
    HABIT_TRACKER("habit-tracker.md", R.string.template_name_habit_tracker, R.string.template_desc_habit_tracker),
    GROCERY_PACKING("grocery-packing.md", R.string.template_name_grocery_packing, R.string.template_desc_grocery_packing),
    CASE_SUMMARY("case-summary.md", R.string.markdown_case_summary, R.string.template_desc_case_summary),
    HEARING_NOTES("hearing-notes.md", R.string.markdown_hearing_notes, R.string.template_desc_hearing_notes),
    CLIENT_INTAKE("client-intake.md", R.string.markdown_client_intake, R.string.template_desc_client_intake),
    MATTER_CHECKLIST("matter-checklist.md", R.string.template_name_matter_checklist, R.string.template_desc_matter_checklist),
    TIME_LOG("time-log.md", R.string.template_name_time_log, R.string.template_desc_time_log),
}

@Composable
internal fun MarkdownNoteType(typed: Boolean, enabled: Boolean, onSelect: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val palette = LocalPalette.current
        for (choice in listOf(false, true)) {
            val selected = choice == typed
            Row(
                Modifier.weight(1f).selectable(selected, enabled = enabled, role = Role.RadioButton) { onSelect(choice) }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tint = (if (selected) palette.accent else palette.textDim).toComposeColor()
                Icon(if (choice) XnotesIcons.markdownFile else XnotesIcons.note, null, tint = tint)
                Text(stringResource(if (choice) R.string.markdown_typed_note else R.string.markdown_handwritten_note), color = tint)
            }
        }
    }
}

/** The template gallery for typed notes; see [TemplateGallery]. */
@Composable
internal fun MarkdownTemplates(selected: MarkdownNoteTemplate, showCaption: Boolean = true, onSelect: (MarkdownNoteTemplate) -> Unit) =
    TemplateGallery(selected, showCaption, onSelect)

internal val markdownToolbarItems = setOf(
    ToolbarItem.HOME, ToolbarItem.SIDEBAR, ToolbarItem.BOOKMARKS, ToolbarItem.PAN, ToolbarItem.TEXT,
    ToolbarItem.IMAGE, ToolbarItem.UNDO, ToolbarItem.REDO, ToolbarItem.SEARCH,
)

@Composable
internal fun MarkdownInsertMenu(editor: Editor, onTakePhoto: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        picked?.let(editor::attachMarkdownFile)
    }
    Box {
        ToolbarIcon(XnotesIcons.paperclip, stringResource(R.string.insert), active = expanded) { expanded = true }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            InsertMenuRow(XnotesIcons.paperclip, stringResource(R.string.markdown_add_attachment)) {
                expanded = false
                picker.launch(arrayOf("*/*"))
            }
            InsertMenuRow(XnotesIcons.camera, stringResource(R.string.take_photo)) {
                expanded = false
                onTakePhoto()
            }
            InsertMenuRow(XnotesIcons.paste, stringResource(R.string.paste_image)) {
                expanded = false
                editor.pasteImage()
            }
        }
    }
}

@Composable
internal fun ColumnScope.MarkdownNoteInfo(editor: Editor, showHeader: Boolean = true, onBack: () -> Unit) {
    val uri = editor.currentUri
    val backlinks by produceState<List<NoteIndex.Note>?>(null, uri, editor.browseRoot) {
        value = null
        uri?.let { value = editor.markdownBacklinks(it) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        picked?.let(editor::attachMarkdownFile)
    }
    if (showHeader) {
        PanelHeader(stringResource(R.string.markdown_note_info), onBack)
        PanelGap()
    }
    PanelCard {
        NoteAppearanceRows(editor)
        if (!editor.readOnly) {
            NavRow(stringResource(R.string.markdown_add_attachment), "", onClick = { picker.launch(arrayOf("*/*")) }) {
                Icon(XnotesIcons.paperclip, null)
            }
        }
        NavRow(stringResource(R.string.markdown_share), "", onClick = { editor.shareMarkdown() }) {
            Icon(XnotesIcons.share, null)
        }
        NavRow(stringResource(R.string.markdown_copy), "", onClick = { editor.copyMarkdown() }) {
            Icon(XnotesIcons.copy, null)
        }
    }
    PanelGap()
    PanelCard {
        PanelCaption(stringResource(R.string.markdown_backlinks))
        val linked = backlinks
        if (linked.isNullOrEmpty()) {
            val hint = if (linked == null) R.string.markdown_backlinks_loading else R.string.markdown_no_backlinks
            Text(stringResource(hint), color = LocalPalette.current.textDim.toComposeColor(), modifier = Modifier.padding(vertical = 8.dp))
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
                items(linked, key = { it.uri }) { note ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { editor.openMarkdownNote(note.uri) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(note.path, color = LocalPalette.current.text.toComposeColor(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

internal suspend fun shareMarkdownFile(context: Context, title: String, markdown: String): Boolean {
    val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val directory = java.io.File(context.cacheDir, "share/markdown").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
            val stem = title.replace(Regex("[^\\p{L}\\p{N} _.-]"), "_").take(96).trim('.').ifBlank { "Note" }
            val folder = java.io.File(directory, java.util.UUID.randomUUID().toString()).apply { mkdir() }
            java.io.File(folder, "$stem.md").apply { writeText(markdown, Charsets.UTF_8) }
        }.getOrNull()
    } ?: return false
    return runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType(com.xnotes.platform.MarkdownNoteStore.MIME)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newUri(context.contentResolver, title, uri)
        context.startActivity(Intent.createChooser(send, context.getString(R.string.markdown_share))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

internal fun openMarkdownAttachment(context: Context, uri: Uri): Boolean = runCatching {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, context.contentResolver.getType(uri))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}.isSuccess

internal fun markdownAttachmentParagraph(label: String, path: String, image: com.xnotes.core.text.FlowImage? = null): Paragraph {
    val text = if (image == null) label else com.xnotes.core.text.FlowImage.CHARACTER.toString()
    val link = if (image == null) MarkdownLinks.relative(path) else MarkdownLinks.image(path)
    return Paragraph(mutableListOf(Run(text, CharStyle(link = link, image = image?.copy(caption = label)))))
}

internal fun markdownPaper(source: MarkdownSource): PageStyle {
    val paper = PageStyle(
        template = source.setting("paper-style")?.takeUnless { it == "null" },
        pageColor = Rgba.fromHex(source.setting("paper-colour")),
    )
    val settings = runCatching { source.setting("paper-settings")?.let { JSONObject(it) } }.getOrNull() ?: return paper
    val numbers = settings.optJSONObject("parameters")
    val colours = settings.optJSONObject("colours")
    return paper.withSettings(TemplateSettings(
        patternColor = Rgba.fromHex(settings.optString("pattern")),
        spacing = settings.optDouble("spacing").takeIf(Double::isFinite),
        accentColor = Rgba.fromHex(settings.optString("accent")),
        params = numbers?.let { values ->
            values.keys().asSequence().mapNotNull { key ->
                values.optDouble(key).takeIf(Double::isFinite)?.let { key to it }
            }.toMap()
        },
        colors = colours?.let { values ->
            values.keys().asSequence().mapNotNull { key ->
                Rgba.fromHex(values.optString(key))?.let { key to it }
            }.toMap()
        },
    ))
}

private fun markdownPaperSettings(settings: TemplateSettings): String = JSONObject().apply {
    settings.patternColor?.let { put("pattern", "#%08x".format(it.toArgb())) }
    settings.accentColor?.let { put("accent", "#%08x".format(it.toArgb())) }
    settings.spacing?.takeIf(Double::isFinite)?.let { put("spacing", it) }
    settings.params?.let { put("parameters", JSONObject(it.filterValues(Double::isFinite))) }
    settings.colors?.let { colours -> put("colours", JSONObject(colours.mapValues { "#%08x".format(it.value.toArgb()) })) }
}.toString()

internal fun markdownText(doc: Document, latest: MarkdownSource? = null): String? {
    val source = doc.markdownSource ?: return null
    val original = markdownPaper(latest ?: source)
    val settings = if (!doc.markdownPaperEdited) emptyMap() else buildMap {
        if (doc.style.template != original.template) put("paper-style", doc.style.template?.let { MarkdownSource.quoted(it) } ?: "null")
        if (doc.style.pageColor != original.pageColor) put("paper-colour", MarkdownSource.colour(doc.style.pageColor))
        if (doc.style.settings != original.settings) put("paper-settings", markdownPaperSettings(doc.style.settings))
    }
    return source.render(doc.flow, latest ?: source, settings)
}
