package com.xnotes.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.tags.TagParser
import com.xnotes.platform.NoteSearchIndexer
import com.xnotes.platform.NoteTagRenamer
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Renames [tag] in every note that carries it. As the new name is typed it lists the notes that will be
 * rewritten and how many tags change in each; Rename writes them all as one batch, and the message that
 * follows has an Undo that puts every note back.
 */
@Composable
internal fun TagRenameSheet(editor: Editor, root: String, tag: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val renamer = remember(context) {
        NoteTagRenamer(editor.markdownNotes, NoteSearchIndexer.get(context), editor.appContext)
    }
    var name by remember { mutableStateOf(TextFieldValue(tag, TextRange(tag.length))) }
    val target = TagParser.normalize(name.text)
    var plan by remember { mutableStateOf<NoteTagRenamer.Plan?>(null) }
    LaunchedEffect(target) {
        plan = null
        if (target != null && target != tag) {
            delay(250)
            plan = withContext(Dispatchers.IO) { runCatching { renamer.plan(root, tag, target) }.getOrNull() }
        }
    }
    val error = when {
        name.text.isBlank() -> null
        target == null -> stringResource(R.string.tags_rename_invalid)
        target == tag -> stringResource(R.string.tags_rename_same)
        else -> null
    }
    val current = plan
    val ready = target != null && target != tag && current != null && current.changes.isNotEmpty()
    val renamedMessage = current?.let { stringResource(R.string.tags_renamed, tag, it.changes.size) }
    val undoneMessage = stringResource(R.string.tags_undone)
    val undoFailed = stringResource(R.string.tags_undo_failed)
    val failedMessage = stringResource(R.string.tags_rename_failed)
    val undoLabel = stringResource(R.string.undo)

    SheetDialog(
        title = stringResource(R.string.tags_rename), onDismiss = onDismiss, width = 420.dp,
        foot = {
            ConfirmButtons(stringResource(R.string.tags_rename_apply), onDismiss, enabled = ready) {
                val planned = current ?: return@ConfirmButtons
                onDismiss()
                editor.autosaveScope.launch {
                    // The open note's unsaved edits go out first, and the plan is made again over them.
                    val open = editor.settleOpenNoteFor(planned.changes.map { it.uri })
                    val batch = if (open == null) planned else withContext(Dispatchers.IO) {
                        runCatching { renamer.plan(root, planned.from, planned.to) }.getOrNull()
                    }
                    val ok = batch != null &&
                        withContext(Dispatchers.IO) { runCatching { synchronized(editor.saveLock) { renamer.apply(batch) } }.getOrDefault(false) }
                    editor.reloadOpenNote(open)
                    editor.invalidateExplorerTree()
                    if (!ok || batch == null) editor.say(failedMessage) else editor.say(renamedMessage.orEmpty(), undoLabel to {
                        editor.autosaveScope.launch {
                            val reopen = editor.settleOpenNoteFor(batch.changes.map { it.uri })
                            val back = withContext(Dispatchers.IO) { runCatching { synchronized(editor.saveLock) { renamer.undo(batch) } }.getOrDefault(false) }
                            editor.reloadOpenNote(reopen)
                            editor.invalidateExplorerTree()
                            editor.say(if (back) undoneMessage else undoFailed)
                        }
                    })
                }
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().testTag("tag-rename-sheet")) {
            Box {
                DialogField(name, { name = it }, label = "#$tag", placeholder = stringResource(R.string.tags_rename_hint), error = error, autoFocus = true)
            }
            if (current != null) {
                val dim = palette.textDim.toComposeColor()
                Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp)) {
                    if (current.changes.isEmpty()) Text(stringResource(R.string.tags_rename_nothing), color = dim, fontSize = 13.sp)
                    else {
                        Text(
                            stringResource(R.string.tags_rename_preview, current.tagCount, current.changes.size),
                            color = palette.text.toComposeColor(), fontSize = 13.sp,
                        )
                        for (change in current.changes.take(12)) {
                            Text("${change.name}  ·  ${change.count}", color = dim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                        if (current.changes.size > 12) {
                            Text(stringResource(R.string.tags_rename_more, current.changes.size - 12), color = dim, fontSize = 12.sp)
                        }
                    }
                    if (current.skipped.isNotEmpty()) {
                        Text(
                            stringResource(R.string.tags_rename_skipped, current.skipped.take(6).joinToString(", ")),
                            color = dim, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }
    }
}
