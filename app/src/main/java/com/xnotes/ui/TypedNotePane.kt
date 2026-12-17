package com.xnotes.ui

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.xnotes.R
import com.xnotes.canvas.TYPED_NOTE_GUTTER_DP
import com.xnotes.canvas.TYPED_NOTE_WIDTH_DP
import com.xnotes.core.text.typedNoteWordCount
import com.xnotes.ui.glass.GlassMenuLayer
import com.xnotes.ui.glass.GlassMenus
import com.xnotes.ui.glass.LocalGlassMenus
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TypedNotePane(
    editor: Editor,
    focused: Boolean,
    onHome: () -> Unit,
    onClose: (() -> Unit)?,
    onTakePhoto: () -> Unit,
    onOpenDrawNote: (String) -> Unit,
    canvas: () -> View,
) {
    val doc = editor.state.document
    val version = editor.contentVersion
    val window = LocalView.current
    val menus = remember(window) { GlassMenus(window) }
    val palette = LocalPalette.current
    key(doc) {
        var templates by remember { mutableStateOf(false) }
        var info by remember { mutableStateOf(false) }
        var confirmDraw by remember { mutableStateOf(false) }
        var drawing by remember { mutableStateOf(false) }
        val focus = LocalFocusManager.current
        val empty = remember(version) { doc.flow.isEmpty }
        CompositionLocalProvider(LocalGlassMenus provides menus) {
            Box(Modifier.fillMaxSize().testTag("typed-note")) {
                Column(
                    Modifier.align(Alignment.TopCenter).widthIn(max = TYPED_NOTE_WIDTH_DP.dp).fillMaxSize(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ToolbarIcon(XnotesIcons.home, stringResource(R.string.home)) {
                            focus.clearFocus()
                            onHome()
                        }
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ToolbarIcon(XnotesIcons.sidebar, stringResource(R.string.side_panel),
                                active = editor.sidebarVisible && !editor.searchOpen) {
                                editor.flowText.endSession()
                                if (editor.searchOpen) editor.closeSearch() else editor.toggleSidebar()
                                if (editor.sidebarVisible && editor.sidePanelTab == SidePanelTab.PAGES) {
                                    editor.sidePanelTab = SidePanelTab.CONTENTS
                                }
                            }
                            ToolbarIcon(XnotesIcons.search, stringResource(R.string.find_in_note), active = editor.searchOpen) {
                                editor.flowText.endSession()
                                editor.toggleSearch()
                            }
                            ToolbarIcon(XnotesIcons.info, stringResource(R.string.markdown_note_info)) { info = true }
                            // Dated notes have this control in their day bar.
                            if (com.xnotes.core.calendar.DailyNames.dateOf("${editor.shownTitle}.md") == null) {
                                DailyNoteHours(editor)
                            }
                            if (!editor.readOnly) {
                                MarkdownInsertMenu(editor, onTakePhoto)
                                Row(
                                    Modifier.clip(CircleShape)
                                        .clickable(enabled = !drawing, role = Role.Button) {
                                            focus.clearFocus()
                                            confirmDraw = true
                                        }.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val accent = palette.accent.toComposeColor()
                                    Icon(XnotesIcons.edit, null, tint = accent, modifier = Modifier.size(18.dp))
                                    Text(stringResource(R.string.typed_note_draw), color = accent, fontSize = 14.sp)
                                }
                            }
                        }
                        if (onClose != null) ToolbarIcon(XnotesIcons.close, stringResource(R.string.close_pane), onClick = onClose)
                    }
                    val keyboardUp = typedNoteKeyboardUp()
                    if (!keyboardUp) NoteCoverAndIcon(editor)
                    TypedNoteHeader(editor)
                    if (!keyboardUp) ImportedFileBanner(editor, onOpenDrawNote)
                    DailyDayBar(editor)
                    Box(
                        Modifier.fillMaxWidth().weight(1f).clipToBounds().testTag("typed-note-body"),
                    ) {
                        AndroidView(factory = { canvas() }, modifier = Modifier.fillMaxSize(), update = { editor.view.requestRender() })
                        if (empty && !editor.readOnly && !editor.flowEditingActive) {
                            Text(
                                stringResource(R.string.typed_note_start_template),
                                color = palette.accent.toComposeColor(),
                                fontSize = 14.sp,
                                modifier = Modifier.padding(start = TYPED_NOTE_GUTTER_DP.dp, top = 42.dp)
                                    .clip(CircleShape).clickable(role = Role.Button) { templates = true }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                            )
                        }
                        FlowEditMenu(editor)
                        CommentLayer(editor)
                        SlashMenu(editor)
                        EmojiMenu(editor)
                        FlowTableMenu(editor)
                        TableChrome(editor)
                        TaskChrome(editor)
                        if (editor.searchOpen) Box(
                            Modifier.align(Alignment.TopEnd).widthIn(max = 360.dp).fillMaxWidth()
                                .fillMaxHeight(0.5f).heightIn(max = 200.dp).background(palette.panel.toComposeColor()),
                        ) {
                            SearchTab(editor)
                        } else if (editor.sidebarVisible) {
                            SidePanel(editor, modifier = Modifier.align(Alignment.TopEnd).testTag("typed-side-panel"))
                        }
                        BackHandler(enabled = focused && editor.sidebarVisible) {
                            if (editor.searchOpen) editor.toggleSearch() else editor.sidebarVisible = false
                        }
                    }
                    TypedNoteFormatBar(editor, focused)
                }
                GlassMenuLayer(menus)
            }
        }
        if (templates) SheetDialog(
            title = stringResource(R.string.typed_note_start_template),
            onDismiss = { templates = false },
        ) {
            MarkdownTemplates(MarkdownNoteTemplate.BLANK, showCaption = false) {
                templates = false
                editor.applyTypedNoteTemplate(it)
            }
        }
        if (info) SheetDialog(
            title = stringResource(R.string.markdown_note_info),
            onDismiss = { info = false },
        ) {
            MarkdownNoteInfo(editor, showHeader = false) { info = false }
        }
        if (confirmDraw) SheetDialog(
            title = stringResource(R.string.typed_note_draw),
            text = stringResource(R.string.typed_note_draw_details),
            onDismiss = { confirmDraw = false },
            foot = {
                ConfirmButtons(stringResource(R.string.create), { confirmDraw = false }) {
                    confirmDraw = false
                    drawing = true
                    editor.drawOnTypedNote(onOpenDrawNote) { drawing = false }
                }
            },
        )
    }
}

@Composable
private fun TypedNoteHeader(editor: Editor) {
    val palette = LocalPalette.current
    val doc = editor.state.document
    val version = editor.contentVersion
    val focus = LocalFocusManager.current
    val title = editor.shownTitle
    var draft by remember(title) { mutableStateOf(title) }
    var editing by remember { mutableStateOf(false) }
    val titleLabel = stringResource(R.string.typed_note_title)
    // A full count is a pass over the whole note, so typing waits for a pause before it is redone.
    var words by remember(doc) { mutableStateOf(typedNoteWordCount(doc.flow)) }
    LaunchedEffect(doc, version) {
        delay(300)
        words = typedNoteWordCount(doc.flow)
    }
    val count = pluralStringResource(R.plurals.typed_note_word_count, words, words)
    // A typed note keeps no creation time of its own, so the file's last change stands in, never today.
    val stamp by produceState<Long?>(doc.created, doc, doc.path) {
        val uri = doc.path
        if (value == null && uri != null) value = withContext(Dispatchers.IO) { editor.lastModifiedOf(uri) }
    }
    val date = remember(stamp) { stamp?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) } }
    val titleStyle = TextStyle(color = palette.text.toComposeColor(), fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
    Column(Modifier.fillMaxWidth().padding(horizontal = TYPED_NOTE_GUTTER_DP.dp).padding(top = 8.dp, bottom = 8.dp)) {
        BasicTextField(
            value = draft,
            onValueChange = { draft = it },
            readOnly = editor.readOnly,
            singleLine = true,
            textStyle = titleStyle,
            cursorBrush = SolidColor(palette.accent.toComposeColor()),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            decorationBox = { field ->
                Box {
                    if (draft.isEmpty()) Text(title, style = titleStyle.copy(color = palette.textDim.toComposeColor()))
                    field()
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("typed-note-title").semantics { contentDescription = titleLabel }
                .onFocusChanged { event ->
                    if (event.isFocused && !editing) {
                        editor.flowText.endSession()
                    } else if (!event.isFocused && editing && draft != title) {
                        val next = draft.trim()
                        if (next.isEmpty()) draft = title
                        else editor.renameTypedNote(doc, next) { draft = title }
                    }
                    editing = event.isFocused
                },
        )
        Text(
            if (date == null) count else stringResource(R.string.typed_note_metadata, date, count),
            color = palette.textDim.toComposeColor(),
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 5.dp),
        )
    }
}

/**
 * Renames the typed note [doc] to [next], once its pending save is out. It runs in the editor's own scope, not
 * the header's: leaving the note disposes the header the same frame its title field loses focus, and the
 * rename must not be cancelled with it. A note that is no longer open is renamed by its file. Main thread.
 */
private fun Editor.renameTypedNote(doc: com.xnotes.core.model.Document, next: String, onFailed: () -> Unit) {
    val uri = doc.path
    autosaveScope.launch {
        awaitNoteWrite()
        val ok = when {
            state.document === doc -> renameCurrentDocument(next)
            uri != null && doc.path == uri -> renameDocument(
                uri, com.xnotes.core.util.DocumentKind.withSuffix(
                    com.xnotes.core.util.DocumentKind.stripSuffix(next), com.xnotes.core.util.DocumentKind.MARKDOWN,
                ),
            )
            else -> true
        }
        if (!ok) {
            onFailed()
            say(string(R.string.err_rename_note))
        }
    }
}

/** When the file at [uri] last changed, or null when the provider does not say. IO. */
private fun Editor.lastModifiedOf(uri: String): Long? = runCatching {
    appContext.contentResolver.query(
        android.net.Uri.parse(uri), arrayOf(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null,
    )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it > 0 } else null }
}.getOrNull()
