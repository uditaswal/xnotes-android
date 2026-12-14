package com.xnotes.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.canvas.TYPED_NOTE_GUTTER_DP
import com.xnotes.core.md.NoteAppearance
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bumped after the icon or cover changes, so everything showing them reads the note's frontmatter again. */
private val appearanceRevision = mutableIntStateOf(0)

private val COVER_HEIGHT = 96.dp
private const val MAX_COVER_BYTES = 12 * 1024 * 1024
private const val MAX_COVER_PIXELS = 1600

private val ICONS = listOf(
    "📝", "📚", "📌", "⭐", "💡", "🎯", "📅", "✅", "🔖", "📎", "📁", "🗂️", "💼", "⚖️", "🏛️", "📜",
    "🧾", "💰", "📊", "🧠", "🔬", "🎓", "✈️", "🏠", "🛒", "🍳", "🎵", "🎨", "🌿", "☕", "❤️", "🔥",
)

private val COVERS = listOf(
    "#e8d9c4", "#d4c1d9", "#c4d9e8", "#c8dcc6", "#f0c9c0", "#f2e3a9", "#3a4a5c", "#2b2b2f",
)

/** Which of the two pickers is showing. */
internal enum class AppearancePicker { ICON, COVER }

/** The icon and cover of the open typed note, read from its frontmatter again whenever they change. */
@Composable
internal fun rememberNoteAppearance(editor: Editor): NoteAppearance {
    val uri = editor.currentUri
    val revision = appearanceRevision.intValue
    val state = produceState(NoteAppearance(), uri, revision) {
        value = withContext(Dispatchers.IO) {
            NoteAppearance.of(uri?.let { runCatching { editor.markdownNotes.read(it) }.getOrNull() })
        }
    }
    return state.value
}

/** A note's emoji when it has one, otherwise the icon of its kind. */
@Composable
internal fun NoteGlyph(entry: BrowseEntry, modifier: Modifier, tint: Color) {
    val icon = entry.icon
    if (icon == null) Icon(kindIcon(entryKind(entry)), null, modifier, tint = tint)
    else Box(modifier, contentAlignment = Alignment.Center) { Text(icon, fontSize = 14.sp, maxLines = 1, softWrap = false) }
}

/** The note's emoji, small, before its name on a tile or row; nothing when it has none. */
@Composable
internal fun NoteIconMark(entry: BrowseEntry) {
    val icon = entry.icon ?: return
    Text(icon, Modifier.padding(end = 6.dp), fontSize = 14.sp, maxLines = 1, softWrap = false)
}

/**
 * The cover and icon at the top of a typed note, above its title. A note with neither shows nothing here;
 * the Note info sheet adds them. Tapping one opens its picker.
 */
@Composable
internal fun NoteCoverAndIcon(editor: Editor) {
    if (editor.state.document.markdownSource == null) return
    val appearance = rememberNoteAppearance(editor)
    var picker by remember { mutableStateOf<AppearancePicker?>(null) }
    if (!appearance.isPlain) {
        Column(Modifier.fillMaxWidth().testTag("typed-note-appearance")) {
            appearance.cover?.let { cover ->
                NoteCover(editor, cover, Modifier.fillMaxWidth().height(COVER_HEIGHT)
                    .clickable(enabled = !editor.readOnly, role = Role.Button) { picker = AppearancePicker.COVER })
            }
            appearance.icon?.let { icon ->
                Text(
                    icon,
                    Modifier.padding(start = TYPED_NOTE_GUTTER_DP.dp, top = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !editor.readOnly, role = Role.Button) { picker = AppearancePicker.ICON }
                        .testTag("typed-note-icon"),
                    fontSize = 44.sp,
                )
            }
        }
    }
    NoteAppearancePickers(editor, picker, appearance) { picker = null }
}

@Composable
private fun NoteCover(editor: Editor, cover: String, modifier: Modifier) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val parsed = remember(cover) { NoteAppearance(cover = cover) }
    val note = editor.currentUri
    val image by produceState<ImageBitmap?>(null, parsed.coverImage, note) {
        val path = parsed.coverImage
        value = if (path == null || note == null) null else withContext(Dispatchers.IO) { loadCover(editor, context, note, path) }
    }
    Box(modifier.background(parsed.coverColour?.toComposeColor() ?: palette.surface.toComposeColor())) {
        image?.let {
            Image(it, stringResource(R.string.note_appearance_cover_description), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** The cover picture shrunk to fit the screen, or null when it is gone or is not a picture. IO. */
private fun loadCover(editor: Editor, context: Context, note: String, path: String): ImageBitmap? = runCatching {
    val uri = editor.markdownNotes.relativeUri(note, path) ?: return@runCatching null
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / sample > MAX_COVER_PIXELS) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
}.getOrNull()

/** The Note info sheet's two rows: add or change the icon, add or change the cover. */
@Composable
internal fun NoteAppearanceRows(editor: Editor) {
    if (editor.readOnly || editor.state.document.markdownSource == null) return
    val appearance = rememberNoteAppearance(editor)
    var picker by remember { mutableStateOf<AppearancePicker?>(null) }
    NavRow(
        stringResource(if (appearance.icon == null) R.string.note_appearance_add_icon else R.string.note_appearance_change_icon),
        "", onClick = { picker = AppearancePicker.ICON },
    ) { Icon(XnotesIcons.edit, null) }
    NavRow(
        stringResource(if (appearance.cover == null) R.string.note_appearance_add_cover else R.string.note_appearance_change_cover),
        "", onClick = { picker = AppearancePicker.COVER },
    ) { Icon(XnotesIcons.image, null) }
    NoteAppearancePickers(editor, picker, appearance) { picker = null }
}

@Composable
internal fun NoteAppearancePickers(editor: Editor, open: AppearancePicker?, appearance: NoteAppearance, onClose: () -> Unit) {
    when (open) {
        AppearancePicker.ICON -> IconPicker(editor, appearance, onClose)
        AppearancePicker.COVER -> CoverPicker(editor, appearance, onClose)
        null -> Unit
    }
}

@Composable
private fun IconPicker(editor: Editor, appearance: NoteAppearance, onClose: () -> Unit) {
    val palette = LocalPalette.current
    var typed by remember { mutableStateOf("") }
    fun choose(icon: String?) {
        editor.saveNoteAppearance(NoteAppearance.ICON_KEY, NoteAppearance.iconValue(icon))
        onClose()
    }
    SheetDialog(title = stringResource(R.string.note_appearance_pick_icon), onDismiss = onClose) {
        DialogField(
            typed, { typed = it }, placeholder = stringResource(R.string.note_appearance_icon_field),
            onDone = { NoteAppearance.cleanIcon(typed)?.let(::choose) },
        )
        for (row in ICONS.chunked(6)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (icon in row) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { choose(icon) },
                        contentAlignment = Alignment.Center,
                    ) { Text(icon, fontSize = 24.sp) }
                }
            }
        }
        if (appearance.icon != null) PickerAction(stringResource(R.string.note_appearance_remove_icon)) { choose(null) }
    }
}

@Composable
private fun CoverPicker(editor: Editor, appearance: NoteAppearance, onClose: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) editor.attachCoverImage(context, picked)
        onClose()
    }
    SheetDialog(title = stringResource(R.string.note_appearance_pick_cover), onDismiss = onClose) {
        PickerAction(stringResource(R.string.note_appearance_cover_image)) { picker.launch(arrayOf("image/*")) }
        Text(
            stringResource(R.string.note_appearance_cover_colours), color = palette.textDim.toComposeColor(),
            fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp),
        )
        for (row in COVERS.chunked(4)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (hex in row) {
                    val colour = NoteAppearance(cover = hex).coverColour?.toComposeColor() ?: Color.Gray
                    Box(
                        Modifier.size(width = 64.dp, height = 40.dp).clip(RoundedCornerShape(10.dp)).background(colour)
                            .border(1.dp, palette.border.toComposeColor(), RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) {
                                editor.saveNoteAppearance(NoteAppearance.COVER_KEY, NoteAppearance.coverValue(hex))
                                onClose()
                            },
                    )
                }
            }
        }
        if (appearance.cover != null) PickerAction(stringResource(R.string.note_appearance_remove_cover)) {
            editor.saveNoteAppearance(NoteAppearance.COVER_KEY, NoteAppearance.coverValue(null))
            onClose()
        }
    }
}

@Composable
private fun PickerAction(label: String, onClick: () -> Unit) {
    Text(
        label, Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 12.dp),
        color = LocalPalette.current.accent.toComposeColor(), fontSize = 15.sp,
    )
}

/** Writes one `xnotes:` frontmatter value of the open note after any pending save, then refreshes what shows it. */
internal fun Editor.saveNoteAppearance(key: String, value: String) {
    val uri = currentUri ?: return
    autosaveScope.launch {
        noteWriteJob?.join()
        val ok = withContext(Dispatchers.IO) { runCatching { updateMarkdownSetting(uri, key, value) }.getOrDefault(false) }
        if (ok) {
            appearanceRevision.intValue++
            invalidateExplorerTree()
        } else say(string(R.string.note_appearance_saved_failed))
    }
}

/** Copies the picture into the note's `attachments/` folder and makes it the cover. */
private fun Editor.attachCoverImage(context: Context, picked: Uri) {
    val note = currentUri ?: return
    autosaveScope.launch {
        val path = withContext(Dispatchers.IO) { runCatching { copyCover(context, note, picked) }.getOrNull() }
        if (path == null) say(string(R.string.note_appearance_saved_failed))
        else saveNoteAppearance(NoteAppearance.COVER_KEY, NoteAppearance.coverValue(path))
    }
}

private fun Editor.copyCover(context: Context, note: String, picked: Uri): String? {
    val bytes = context.contentResolver.openInputStream(picked)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            out.write(buffer, 0, count)
            if (out.size() > MAX_COVER_BYTES) return null
        }
        out.toByteArray()
    } ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val mime = bounds.outMimeType ?: return null
    val extension = when (mime) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> return null
    }
    return markdownNotes.attach(note, "cover.$extension", mime) { it.write(bytes) }
}
