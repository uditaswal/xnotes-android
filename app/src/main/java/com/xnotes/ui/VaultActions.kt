package com.xnotes.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import com.xnotes.R
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultSession
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun vaultCanLock(entry: BrowseEntry): Boolean =
    entry.isDir || DocumentKind.ofName(entry.name)?.let {
        it != DocumentKind.PDF || com.xnotes.platform.VaultPdfProtection.explorerEnabled()
    } == true

private val vaultEntryWrites = Mutex()

/** Seals either the selected note or the notes under the selected folder. */
internal fun lockEntries(
    editor: Editor,
    context: Context,
    scope: CoroutineScope,
    entries: List<BrowseEntry>,
    lock: Boolean,
    confirmedFolderRemoval: Boolean = false,
    onDone: () -> Unit = {},
) {
    val tree = editor.browseRoot ?: return
    // Only PDFs chosen: they take a PDF password instead, so say where rather than "failed".
    if (entries.isNotEmpty() && entries.none(::vaultCanLock)) {
        editor.say(context.getString(R.string.ux_vault_pdf_use_protect))
        onDone()
        return
    }
    scope.launch {
        if (VaultSession.get(tree) == null) {
            val again = { lockEntries(editor, context, scope, entries, lock, confirmedFolderRemoval, onDone) }
            val existing = withContext(Dispatchers.IO) { VaultFiles.hasKeyFile(context, tree) }
            if (editor.browseRoot != tree) return@launch
            editor.vaultPrompt = if (lock && !existing) VaultPrompt.Setup(again)
                else VaultPrompt.Unlock(null, entries.singleOrNull()?.name, again)
            return@launch
        }
        if (!lock && !confirmedFolderRemoval && entries.any { it.isDir }) {
            editor.vaultPrompt = VaultPrompt.RemoveFolderLock {
                if (editor.browseRoot == tree) {
                    lockEntries(editor, context, scope, entries, lock = false, confirmedFolderRemoval = true, onDone = onDone)
                }
            }
            return@launch
        }
        var inherited = false
        val generation = VaultSession.ticket()
        var plainPdf = false
        val changed = withContext(Dispatchers.IO) {
            vaultEntryWrites.withLock {
                val vault = VaultSession.borrow(tree) ?: return@withLock false
                vault.use {
                    val supported = entries.filter(::vaultCanLock)
                    val sidecars = com.xnotes.platform.CommentSidecarStore(context, editor.markdownNotes)
                    fun rewriteWithComments(entry: BrowseEntry, seal: Boolean): Boolean {
                        fun change(protect: Boolean): Boolean {
                            if (DocumentKind.ofName(entry.name) == DocumentKind.PDF) {
                                if (!com.xnotes.platform.VaultPdfProtection.explorerEnabled()) return false
                                return runCatching {
                                    com.xnotes.platform.VaultPdfProtection.change(
                                        context, entry.documentUri, protect, generation,
                                    ) { true }
                                    true
                                }.getOrDefault(false)
                            }
                            return editor.rewriteNoteLock(entry.documentUri, vault, protect)
                        }
                        return if (DocumentKind.ofName(entry.name) == DocumentKind.MARKDOWN)
                            sidecars.changeProtection(entry.documentUri, vault, seal, ::change)
                        else change(seal)
                    }
                    fun rewrite(entry: BrowseEntry) = rewriteWithComments(entry, lock)
                    var ok = supported.isNotEmpty()
                    for (entry in supported) {
                        val document = Uri.parse(entry.documentUri)
                        if (VaultFiles.treeOf(document) != tree) {
                            ok = false
                            continue
                        }
                        if (!lock && VaultFiles.ancestors(context, tree, document).any {
                            VaultFiles.folderIsLocked(context, tree, it)
                        }) {
                            inherited = true
                            ok = false
                            continue
                        }
                        val done = if (entry.isDir) {
                            val id = editor.browseDocId(entry.documentUri)
                            if (lock) {
                                val check = VaultFiles.markFolderSafely(context, tree, id)
                                if (check == VaultFiles.FolderCheck.CONTAINS_PLAIN_PDF) plainPdf = true
                                val marked = check == VaultFiles.FolderCheck.MARKED
                                var sealed = marked
                                if (marked) {
                                    val notes = editor.filesUnder(tree, id, recursive = true).files.filter(::vaultCanLock)
                                    for (note in notes) if (!rewrite(note)) sealed = false
                                }
                                sealed
                            } else {
                                val notes = editor.filesUnder(tree, id, recursive = true).files.filter(::vaultCanLock)
                                val sealed = notes.filter {
                                    VaultFiles.isLocked(context, it.documentUri) &&
                                        !VaultFiles.folderOrAncestorLocked(context, tree, it.parentDocId, excluding = id)
                                }
                                val opened = sealed.takeWhile(::rewrite)
                                val removed = opened.size == sealed.size && VaultFiles.setFolderLocked(context, tree, id, false)
                                if (!removed) opened.forEach { rewriteWithComments(it, true) }
                                removed
                            }
                        } else rewrite(entry)
                        ok = ok && done
                    }
                    ok
                }
            }
        }
        editor.invalidateExplorerTree()
        editor.say(context.getString(when {
            plainPdf -> R.string.vault_folder_plain_pdf
            inherited -> R.string.vault_remove_parent
            !changed -> R.string.vault_failed_message
            lock && entries.any { it.isDir || DocumentKind.ofName(it.name) == DocumentKind.MARKDOWN } ->
                R.string.vault_locked_attachments_message
            lock -> R.string.vault_locked_message
            else -> R.string.vault_unlocked_message
        }))
        onDone()
    }
}

@Composable
internal fun vaultEntryLocked(editor: Editor, entry: BrowseEntry): Boolean? {
    if (!vaultCanLock(entry) && DocumentKind.ofName(entry.name) != DocumentKind.PDF) return false
    val context = LocalContext.current
    val root = editor.browseRoot
    return key(root, entry.documentUri, entry.modified, editor.treeVersion) {
        val sealed by produceState<Boolean?>(null) {
            value = withContext(Dispatchers.IO) {
                if (entry.isDir) root != null && VaultFiles.folderOrAncestorLocked(context, root, editor.browseDocId(entry.documentUri))
                else VaultFiles.isLocked(context, entry.documentUri) ||
                    DocumentKind.ofName(entry.name) == DocumentKind.PDF && !VaultFiles.plainPdfAllowed(context, entry.documentUri)
            }
        }
        sealed
    }
}

@Composable
internal fun VaultBadge(editor: Editor, entry: BrowseEntry, modifier: Modifier = Modifier) {
    if (!vaultCanLock(entry) || vaultEntryLocked(editor, entry) != true) return
    val root by VaultSession.unlockedRoot.collectAsState()
    val open = root != null && root == VaultFiles.treeOf(Uri.parse(entry.documentUri))
    Icon(
        if (open) XnotesIcons.unlock else XnotesIcons.lock,
        stringResource(if (open) R.string.vault_badge_open else R.string.vault_badge),
        modifier.size(14.dp),
        // Inside the navigation panel (black by default) the theme's dim grey would vanish; use the panel's own.
        tint = (LocalNavColors.current?.textDim ?: LocalPalette.current.textDim).toComposeColor(),
    )
}

@Composable
internal fun VaultEntryMenu(editor: Editor, entry: BrowseEntry, onDismiss: () -> Unit) {
    if (!entry.isDir && DocumentKind.ofName(entry.name) == DocumentKind.PDF) {
        VaultPdfRecoveryMenu(editor, entry, onDismiss)
    }
    if (!vaultCanLock(entry)) {
        // A PDF is protected with its own password; point there instead of leaving Lock out silently.
        if (DocumentKind.ofName(entry.name) == DocumentKind.PDF) {
            val context = LocalContext.current
            val legacy by produceState(false, entry.documentUri) {
                value = withContext(Dispatchers.IO) {
                    !VaultFiles.isLocked(context, entry.documentUri) && !VaultFiles.plainPdfAllowed(context, entry.documentUri)
                }
            }
            MenuItem(stringResource(if (legacy) R.string.vault_legacy_pdf else R.string.ux_vault_pdf_lock_hint),
                XnotesIcons.lock, enabled = false, onClick = {})
        }
        return
    }
    // The lock state is read off the main thread; hold its row in place meanwhile so rows don't shift under the finger.
    val locked = vaultEntryLocked(editor, entry)
        ?: return MenuItem(stringResource(R.string.vault_lock_entry), XnotesIcons.lock, enabled = false, onClick = {})
    val context = LocalContext.current
    val root by VaultSession.unlockedRoot.collectAsState()
    if (locked && (root == null || root != editor.browseRoot)) {
        MenuItem(stringResource(R.string.vault_unlock), XnotesIcons.unlock, onClick = {
            onDismiss()
            editor.vaultPrompt = VaultPrompt.Unlock(null, entry.name)
        })
    }
    MenuItem(
        stringResource(if (locked) R.string.vault_unlock_note else R.string.vault_lock_entry),
        if (locked) XnotesIcons.unlock else XnotesIcons.lock,
        onClick = {
            onDismiss()
            lockEntries(editor, context, editor.autosaveScope, listOf(entry), lock = !locked)
        },
    )
}
