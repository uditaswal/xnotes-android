package com.xnotes.platform

import com.xnotes.core.crypt.Vault

/**
 * The unlocked vault, held in memory only. It locks itself after [IDLE_MS] of not being used, and
 * the app locks it when it goes to the background for good ([lock]), so a tablet left on a desk
 * does not leave every locked note open.
 */
object VaultSession {
    /** Ten minutes without opening or saving a locked note. */
    const val IDLE_MS = 10 * 60 * 1000L

    @Volatile private var vault: Vault? = null
    @Volatile private var lastUse = 0L

    /** The unlocked vault, or null when it is locked or timed out. Counts as a use. */
    fun get(): Vault? {
        val v = vault ?: return null
        val now = System.currentTimeMillis()
        if (now - lastUse > IDLE_MS) {
            lock()
            return null
        }
        lastUse = now
        return v
    }

    val isUnlocked: Boolean get() = get() != null

    fun unlocked(v: Vault) {
        vault?.close()
        vault = v
        lastUse = System.currentTimeMillis()
    }

    fun lock() {
        vault?.close()
        vault = null
    }
}
