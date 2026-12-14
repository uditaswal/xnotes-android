package com.xnotes.core.ooxml

import com.xnotes.core.md.MarkdownSource

/** What a file picked for import is, going by its name first and its media type second. */
enum class ImportKind {
    /** A Word file, read as a typed note. */
    WORD,
    /** An Excel workbook or a comma-separated table, opened as a spreadsheet note. */
    SHEET,
    /** A PDF, which becomes a PDF note through the existing import. */
    PDF,
    /** A Markdown file. */
    MARKDOWN,
    /** A picture, placed in a new typed note. */
    IMAGE,
    UNSUPPORTED;

    companion object {
        val WORD_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        val EXCEL_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

        /** The media types the file picker is limited to. */
        val pickerTypes = arrayOf(
            WORD_MIME, EXCEL_MIME, "text/csv", "text/comma-separated-values", "application/csv",
            "application/pdf", "text/markdown", "text/x-markdown", "text/plain", "image/*",
        )

        /** The media types another app may hand over for xnotes to convert. */
        val officeTypes = setOf(WORD_MIME, EXCEL_MIME, "text/csv", "text/comma-separated-values", "application/csv")

        private val pictures = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")

        fun of(name: String?, mime: String?): ImportKind {
            when (name?.substringAfterLast('.', "")?.lowercase()) {
                "docx" -> return WORD
                "xlsx", "csv", "xsheet" -> return SHEET
                "pdf" -> return PDF
                "md", "markdown" -> return MARKDOWN
                in pictures -> return IMAGE
            }
            val type = mime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            return when {
                type == WORD_MIME -> WORD
                type == EXCEL_MIME || type == "text/csv" || type == "text/comma-separated-values" || type == "application/csv" -> SHEET
                type == "application/pdf" -> PDF
                type == "text/markdown" || type == "text/x-markdown" -> MARKDOWN
                type.startsWith("image/") -> IMAGE
                else -> UNSUPPORTED
            }
        }

        /** Word, Excel and CSV files are the ones another app hands over for xnotes to convert. */
        fun isOffice(name: String?, mime: String?) = of(name, mime).let { it == WORD || it == SHEET }
    }
}

/** The mark a note keeps in its frontmatter to say which Office file it came from. */
object ImportedNote {
    const val KEY = "imported-from"
    const val WORD = "word"

    /** [body] as a note that remembers it was imported from [origin] (for example [WORD]) out of [sourceName]. */
    fun markdown(origin: String, sourceName: String, body: String): String = buildString {
        append("---\nxnotes:\n  $KEY: ").append(origin).append('\n')
        append("  source-name: ").append(MarkdownSource.quoted(sourceName)).append('\n')
        append("---\n\n").append(body.trimEnd()).append('\n')
    }

    /** The origin a note's text says it was imported from, or null for any other note. */
    fun originOf(text: String): String? = MarkdownSource(text).setting(KEY)

    fun sourceNameOf(text: String): String? = MarkdownSource(text).setting("source-name")
}
