package com.xnotes.platform

/** A replacement for one original PDF paragraph, including its number of search matches. */
data class PdfSearchEdit(val page: Int, val block: PdfInlineBlock, val replacement: String, val count: Int)

/** The number of matches changed or skipped, with reasons for skipped matches. */
data class PdfSearchReplaceReport(val replaced: Int, val skipped: Int, val reasons: List<String>)
