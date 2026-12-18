package com.xnotes.core.crypt

/**
 * Tracks editor changes and successful provider saves on the editor thread.
 * A journal may be removed only when its version has reached the provider.
 */
internal class VaultJournalVersions(initialVersion: Long = 0) {
    var current = initialVersion
        private set
    var saved = -1L
        private set
    var baseEpoch = 0L
        private set

    fun changed(): Long {
        current = Math.incrementExact(current)
        return current
    }

    /** Returns whether edits newer than this save still need a journal. */
    fun saved(version: Long): Boolean {
        require(version in 0..current)
        saved = maxOf(saved, version)
        baseEpoch = Math.incrementExact(baseEpoch)
        return current > saved
    }

    fun canDiscard(publishedVersion: Long): Boolean = publishedVersion <= saved

    /** A write started before a provider save may need to be published again. */
    fun needsRebase(startEpoch: Long): Boolean = baseEpoch != startEpoch && current > saved
}
