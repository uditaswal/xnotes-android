package com.xnotes.core.util

/** A dragged entry identified independently of its provider URI. */
internal data class ExplorerMoveSource(val id: String, val parent: String, val folder: Boolean)

internal fun canDropExplorerEntries(
    sources: List<ExplorerMoveSource>,
    destination: String,
    ancestors: Set<String> = emptySet(),
): Boolean = sources.any { it.parent != destination } && sources.none {
    it.folder && (DocKeys.within(destination, it.id) || it.id in ancestors)
}
