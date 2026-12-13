package com.xnotes.ui

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.R
import com.xnotes.core.util.DocKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val explorerMoves = Mutex()

internal suspend fun moveExplorerEntries(
    editor: Editor,
    context: Context,
    root: String,
    entries: List<BrowseEntry>,
    target: String,
): Int {
    val receipts = mutableListOf<Pair<BrowseEntry, BrowseEntry>>()
    val count = explorerMoves.withLock {
        withContext(Dispatchers.IO) {
            val tree = Uri.parse(root)
            val ids = entries.associateWith { editor.browseDocId(it.documentUri) }
            val folders = entries.filter { it.isDir }
            val resolver = context.contentResolver
            val destination = DocumentsContract.buildDocumentUriUsingTree(tree, target)
            if (folders.any { resolver.isAtOrBelow(tree, destination, ids.getValue(it)) != false }) {
                return@withContext 0
            }
            val carried = mutableListOf<BrowseEntry>()
            for (entry in entries) {
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, entry.parentDocId)
                val covered = folders.filterNot { it == entry }.any {
                    resolver.isAtOrBelow(tree, parent, ids.getValue(it)) ?: return@withContext 0
                }
                if (!covered) carried.add(entry)
            }
            val moved = editor.moveEntriesInto(root, carried, target) { before, after ->
                receipts.add(before to after)
            }
            if (moved == carried.size) entries.size else moved
        }
    }
    if (receipts.isNotEmpty()) {
        editor.treeVersion++
        editor.say(
            context.resources.getQuantityString(R.plurals.explorer_items_moved, receipts.size, receipts.size),
            context.getString(R.string.undo) to {
                editor.launchExplorerMove {
                    val complete = explorerMoves.withLock {
                        withContext(Dispatchers.IO) {
                            var restored = 0
                            val tree = Uri.parse(root)
                            for ((before, after) in receipts.asReversed()) {
                                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, before.parentDocId)
                                if (!after.isDir || context.contentResolver.isAtOrBelow(
                                        tree, parent, editor.browseDocId(after.documentUri),
                                    ) == false
                                ) {
                                    restored += editor.restoreMovedEntry(root, before, after)
                                }
                            }
                            restored == receipts.size
                        }
                    }
                    editor.treeVersion++
                    if (!complete) editor.say(context.getString(R.string.explorer_undo_move_failed))
                }
            },
        )
    }
    return count
}

/** Providers can use opaque IDs. Verify ancestry against their path or directory listings. */
private suspend fun ContentResolver.isAtOrBelow(tree: Uri, document: Uri, ancestor: String): Boolean? {
    val id = DocumentsContract.getDocumentId(document)
    if (DocKeys.within(id, ancestor)) return true
    if (id == DocumentsContract.getTreeDocumentId(tree)) return false
    val path = runCatching { DocumentsContract.findDocumentPath(this, document)?.path }.getOrNull()
    if (path != null && path.firstOrNull() == DocumentsContract.getTreeDocumentId(tree) && path.lastOrNull() == id) {
        return ancestor in path
    }

    val pending = ArrayDeque<String>()
    val visited = HashSet<String>()
    pending.add(ancestor)
    val column = DocumentsContract.Document.COLUMN_DOCUMENT_ID
    val mime = DocumentsContract.Document.COLUMN_MIME_TYPE
    while (pending.isNotEmpty()) {
        kotlin.coroutines.coroutineContext.ensureActive()
        val parent = pending.removeFirst()
        if (!visited.add(parent)) continue
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val found = runCatching {
            query(children, arrayOf(column, mime), null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val child = cursor.getString(0) ?: continue
                    if (child == id) return@use true
                    if (cursor.getString(1) == DocumentsContract.Document.MIME_TYPE_DIR) pending.add(child)
                }
                false
            }
        }.getOrNull() ?: return null
        if (found) return true
    }
    return false
}
