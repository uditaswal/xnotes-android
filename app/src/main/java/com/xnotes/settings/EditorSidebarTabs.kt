package com.xnotes.settings

/** Stable names for the editor's optional side panel tabs. */
object EditorSidebarTabs {
    val ALL = listOf("pages", "contents", "bookmarks", "annotations", "comments", "tasks", "notes", "time")
    val DEFAULT = ALL.toSet()

    /** Ignore unknown names and retain a usable panel when settings are malformed. */
    fun parse(names: List<String>): Set<String> = names.filter { it in ALL }.toSet().ifEmpty { DEFAULT }

    /** Keep at least one tab available for typed notes. */
    fun toggle(current: Set<String>, name: String): Set<String> {
        if (name !in ALL) return current
        val next = if (name in current) current - name else current + name
        return if (next.any { it != "pages" && it != "annotations" }) next else current
    }
}
