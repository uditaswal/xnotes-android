package com.xnotes.core.sync

/**
 * Recognises the copies a file-sync app leaves when two devices changed the same note.
 *
 * Syncthing writes `name.sync-conflict-20240101-120000-ABC.ext`, Dropbox `name (conflicted copy).ext`
 * or `name (John's conflicted copy 2024-01-01).ext`, Nextcloud `name (conflicted copy 2024-01-01 120000).ext`,
 * and Google Drive sync tools commonly `name (1).ext`-style copies, which are not treated as conflicts
 * here because that pattern also names ordinary notes.
 */
object ConflictNames {
    private val syncthing = Regex("""^(.*)\.sync-conflict-\d{8}-\d{6}(?:-[A-Z0-9]+)?(\.[^.]*)?$""")
    private val conflicted = Regex("""^(.*?) \((?:[^()]*'s )?(?:conflicted copy|conflict)[^()]*\)(\.[^.]*)?$""", RegexOption.IGNORE_CASE)

    /** True when [fileName] looks like a sync conflict copy. */
    fun isConflict(fileName: String): Boolean = originalName(fileName) != null

    /** The name of the file this is a conflict copy of, or null when it is not one. */
    fun originalName(fileName: String): String? {
        syncthing.matchEntire(fileName)?.let { return it.groupValues[1] + it.groupValues[2] }
        conflicted.matchEntire(fileName)?.let { return it.groupValues[1] + it.groupValues[2] }
        return null
    }

    /** Names in [all] that have a conflict copy beside them, so the explorer can badge the pair. */
    fun withConflicts(all: Collection<String>): Set<String> {
        val names = all.toSet()
        return all.mapNotNull { originalName(it) }.filter { it in names }.toSet()
    }
}
