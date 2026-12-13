package com.xnotes.core.util

internal data class ExplorerTreeRow<T>(
    val value: T,
    val id: String,
    val folder: Boolean,
    val ancestors: List<String>,
)

/** Flattens loaded branches in display order. Closed and unloaded branches have no visible children. */
internal fun <T> flattenExplorerTree(
    root: String,
    expanded: Set<String>,
    children: Map<String, List<T>>,
    idOf: (T) -> String,
    isFolder: (T) -> Boolean,
): List<ExplorerTreeRow<T>> = buildList {
    val seen = hashSetOf(root)
    fun append(parent: String, ancestors: List<String>) {
        for (entry in children[parent].orEmpty()) {
            val id = idOf(entry)
            if (!seen.add(id)) continue
            val folder = isFolder(entry)
            add(ExplorerTreeRow(entry, id, folder, ancestors))
            if (folder && id in expanded) append(id, ancestors + id)
        }
    }
    append(root, listOf(root))
}
