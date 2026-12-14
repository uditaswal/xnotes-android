package com.xnotes.canvas

import com.xnotes.core.history.Command

/**
 * Where the note's PDF is changed when an edit of its own text is undone or redone. The calls only
 * ask: each names the length the file has to have, and one that finds it otherwise (the PDF was
 * rewritten another way since) leaves it alone.
 */
interface PdfRevisionFile {
    /** Cut the PDF back to its first [length] bytes, if it is [expected] bytes long now. */
    fun cut(length: Long, expected: Long)

    /** Append [revision] to the PDF, if it is [expected] bytes long now. */
    fun append(revision: ByteArray, expected: Long)
}

/**
 * One in-place edit of a PDF's own text, as one undo step. The edit saved incrementally: the PDF
 * after it is the PDF before ([before] bytes) with one [revision] appended. Undo cuts that
 * revision off and redo appends it again, so a step holds only what the edit wrote, however large
 * the PDF.
 */
class PdfInlineEditCommand(
    private val before: Long,
    private val revision: ByteArray,
    private val file: PdfRevisionFile,
) : Command {
    /** Whether the revision is in the file now. Guards a repeated undo or redo. */
    var applied = true
        private set

    override fun undo() {
        if (!applied) return
        applied = false
        file.cut(before, before + revision.size)
    }

    override fun redo() {
        if (applied) return
        applied = true
        file.append(revision, before)
    }
}
