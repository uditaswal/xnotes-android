package com.xnotes.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.ooxml.ImportKind
import com.xnotes.core.util.Paths
import com.xnotes.platform.OfficeImport
import com.xnotes.platform.OfficeVaultLocked
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Files other apps hand to xnotes ("Open with", "Share"), waiting for Home to import them into the
 * folder it is showing. Home is always composed under every note, so it takes them whenever it can.
 */
internal object ImportFileQueue {
    var pending by mutableStateOf<List<Uri>>(emptyList())
        private set

    fun offer(uri: Uri) { pending = pending + uri }

    fun take(): List<Uri> = pending.also { pending = emptyList() }
}

/**
 * Home, New, Import file…: the system picker for Word, Excel, CSV, PDF, Markdown and pictures, then
 * the import into the folder on screen. A PDF or a lone Markdown file keeps the explorer's own
 * name prompt; everything else is converted at once. One imported file opens when it is done.
 *
 * Nothing is drawn unless an import is running, so this sits in Home permanently.
 */
@Composable
internal fun ImportFileHost(
    editor: Editor,
    tree: String,
    parent: String,
    picking: Boolean,
    onPicked: () -> Unit,
    onImported: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }

    fun run(uris: List<Uri>) {
        if (uris.isEmpty() || busy != null) return
        scope.launch {
            val importer = OfficeImport(context)
            val picks = withContext(Dispatchers.IO) { uris.map { Pick(it, importer.displayName(it), importer.kindOf(it)) } }
            val handed = handOffToExplorer(editor, picks)
            picks.filter { it.kind == ImportKind.UNSUPPORTED }.forEach {
                editor.message = context.getString(R.string.import_file_unsupported, it.name)
            }
            val own = picks.filter { it.uri !in handed && it.kind != ImportKind.UNSUPPORTED && it.kind != ImportKind.PDF }
            if (own.isEmpty()) return@launch
            val made = mutableListOf<String>()
            for (pick in own) {
                busy = pick.name
                val outcome = withContext(Dispatchers.IO) { runCatching { importer.import(pick.uri, tree, parent) } }
                outcome.onSuccess { made += it.uri.toString() }.onFailure { failure ->
                    editor.message = context.getString(
                        if (failure is OfficeVaultLocked) R.string.import_file_locked else R.string.import_file_failed, pick.name,
                    )
                }
            }
            busy = null
            onImported()
            when {
                made.size == 1 -> {
                    editor.message = context.getString(R.string.import_file_done_one, Paths.stem(own.first().name))
                    onOpen(made.single())
                }
                made.size > 1 -> editor.message = context.resources.getQuantityString(R.plurals.import_file_done, made.size, made.size)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        onPicked()
        run(uris)
    }
    LaunchedEffect(picking) { if (picking) picker.launch(ImportKind.pickerTypes) }
    // Something sent from another app: take it once Home is up and not already importing.
    val queued = ImportFileQueue.pending
    LaunchedEffect(queued, busy) {
        if (queued.isNotEmpty() && busy == null) run(ImportFileQueue.take())
    }
    busy?.let { name ->
        ProgressDialog(
            title = stringResource(R.string.import_file_title),
            detail = name,
            onCancel = null,
        )
    }
}

private class Pick(val uri: Uri, val name: String, val kind: ImportKind)

/**
 * Hands PDFs, and a lone Markdown file, to the explorer's own import (its name prompt, its batch
 * dialog), which already knows how to make a note from them. Returns the files it took.
 */
private fun handOffToExplorer(editor: Editor, picks: List<Pick>): Set<Uri> {
    val solo = picks.singleOrNull()
    val pdfs = picks.filter { it.kind == ImportKind.PDF }
    when {
        solo != null && solo.kind == ImportKind.PDF -> editor.requestImport(Paths.stem(solo.name), solo.uri.toString())
        solo != null && solo.kind == ImportKind.MARKDOWN -> {
            editor.requestImport(Paths.stem(solo.name), solo.uri.toString(), markdown = true)
            return setOf(solo.uri)
        }
        pdfs.isNotEmpty() -> editor.requestImports(pdfs.map { PendingImport(Paths.stem(it.name), it.uri.toString()) })
    }
    return pdfs.map { it.uri }.toSet()
}
