package com.xnotes.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.R
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Locks, or removes the lock from, the picked notes and folders. A folder is marked so notes saved
 * in it are sealed from then on, and every note already under it is sealed or opened now. PDFs are
 * left as they are: a locked PDF could not be read by anything else.
 *
 * With no vault yet this asks the user to set one up, and with it locked to open it, then goes
 * ahead on its own.
 */
internal fun lockEntries(
    editor: Editor,
    context: Context,
    scope: CoroutineScope,
    entries: List<BrowseEntry>,
    lock: Boolean,
    onDone: () -> Unit = {},
) {
    val tree = editor.browseRoot ?: return
    scope.launch {
        if (VaultSession.get() == null) {
            val again = { lockEntries(editor, context, scope, entries, lock, onDone) }
            val keys = withContext(Dispatchers.IO) { VaultFiles.readKeyFile(context, tree) }
            editor.vaultPrompt = if (keys == null) VaultPrompt.Setup(again) else VaultPrompt.Unlock(null, null, again)
            return@launch
        }
        val changed = withContext(Dispatchers.IO) {
            var n = 0
            fun note(uri: String, name: String) {
                if (DocumentKind.ofName(name) == DocumentKind.PDF) return
                if (if (lock) editor.lockNote(uri) else editor.unlockNote(uri)) n++
            }
            for (e in entries) {
                if (!e.isDir) {
                    note(e.documentUri, e.name)
                    continue
                }
                val docId = DocumentsContract.getDocumentId(Uri.parse(e.documentUri))
                VaultFiles.setFolderLocked(context, tree, docId, lock)
                editor.filesUnder(tree, docId, recursive = true).files.forEach { note(it.documentUri, it.name) }
            }
            n
        }
        editor.say(context.getString(if (changed == 0) R.string.vault_failed_message else if (lock) R.string.vault_locked_message else R.string.vault_unlocked_message))
        onDone()
    }
}
