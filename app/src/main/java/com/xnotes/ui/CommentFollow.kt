package com.xnotes.ui

import android.net.Uri
import com.xnotes.platform.CommentSidecarStore

/**
 * A typed note's comments live in a hidden file named after the note, beside it. A rename, move, trash
 * or restore moves only the note, so these two steps carry the comments along: look the file up before
 * the note goes, and bring it beside the note once it has landed.
 */

/** [noteUri]'s comment file, found before the note is renamed or moved; null when it has none. IO. */
internal fun Editor.commentsOf(noteUri: String): Uri? = CommentSidecarStore(appContext, markdownNotes).locate(noteUri)

/** Brings [sidecar] (from [commentsOf]) beside the note now at [noteUri], under its new name. IO. */
internal fun Editor.carryComments(sidecar: Uri?, noteUri: String) {
    if (sidecar != null) CommentSidecarStore(appContext, markdownNotes).follow(sidecar, noteUri)
}
