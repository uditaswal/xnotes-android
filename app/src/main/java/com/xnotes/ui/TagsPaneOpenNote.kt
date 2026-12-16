package com.xnotes.ui

/**
 * A tag rename writes notes behind the editor's back. When one of them is the typed note open here, the
 * editor still holds the old body as its base, so its next save would see a change it did not make and
 * fork the note into a copy. These two steps keep the editor and the file in step around the rename.
 */

/**
 * The open typed note's uri when [uris] names it, after its unsaved edits have been written, so the rename
 * is planned over what the user sees. Null when the rename does not touch the open note. Main thread.
 */
internal suspend fun Editor.settleOpenNoteFor(uris: List<String>): String? {
    if (!openIsMarkdown) return null
    val path = state.document.path ?: return null
    if (uris.none { isSameDocument(it, path) }) return null
    flowText.flushBurst()
    flushAutosave()
    awaitNoteWrite()
    return state.document.path
}

/**
 * Reads [uri] again when it is still the open typed note, so the editor's base is the file the rename
 * wrote. Left alone when edits were typed meanwhile; their save then keeps them beside the note. Main thread.
 */
internal suspend fun Editor.reloadOpenNote(uri: String?) {
    if (uri == null || !openIsMarkdown || state.document.dirty) return
    val path = state.document.path ?: return
    if (!isSameDocument(path, uri)) return
    openAsync(path)
}
