package com.xnotes.platform

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.xnotes.core.crypt.Vault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** An in-memory key scoped to the library that was authenticated. */
object VaultSession {
    enum class AutoLock(val idleMs: Long?) {
        IMMEDIATELY(null), ONE_MINUTE(60_000), FIVE_MINUTES(300_000),
        FIFTEEN_MINUTES(900_000), LEAVING_APP(null),
    }

    private val handler = Handler(Looper.getMainLooper())
    private val expiry = Runnable { lock() }
    private val mutableRoot = MutableStateFlow<String?>(null)
    val unlockedRoot = mutableRoot.asStateFlow()
    private val mutableGeneration = MutableStateFlow(0L)
    /** Changes on every lock and authentication, including authentication of the same root. */
    internal val sessionGeneration = mutableGeneration.asStateFlow()
    private var vault: Vault? = null
    private var activityAt = 0L
    private var policy = AutoLock.LEAVING_APP
    private var generation = 0L
    private val revocationListeners = mutableListOf<() -> Unit>()

    /** Runs on the main thread after a generation is invalidated. */
    @Synchronized
    internal fun onRevoked(listener: () -> Unit) {
        revocationListeners.add(listener)
    }

    private fun notifyRevoked() {
        // Run outside the session monitor. Lease owners may acquire their own locks.
        handler.post {
            PdfiumDocument.closeRevokedVaultDocuments()
            val listeners = synchronized(this) { revocationListeners.toList() }
            listeners.forEach { it() }
        }
    }

    @Synchronized
    fun get(root: String?): Vault? =
        vault.takeIf { root != null && root == mutableRoot.value }

    /** An independent key for an already authorized file update, including its rollback. */
    @Synchronized
    internal fun borrow(root: String): Vault? {
        val bytes = get(root)?.exportKey() ?: return null
        return try {
            Vault.fromKey(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    /** A key and generation captured together for a scoped PDF opening. */
    @Synchronized
    internal fun borrowSnapshot(root: String): Pair<Long, Vault>? =
        borrow(root)?.let { generation to it }

    @Synchronized
    internal fun isCurrent(root: String, ticket: Long): Boolean =
        generation == ticket && get(root) != null

    @Synchronized
    internal fun ticket(): Long = generation

    /** Installs the result only if no lock or newer authentication superseded it. */
    @Synchronized
    internal fun unlocked(root: String, v: Vault, ticket: Long): Boolean {
        if (ticket != generation) {
            v.close()
            return false
        }
        generation++
        vault?.close()
        vault = v
        mutableRoot.value = root
        mutableGeneration.value = generation
        notifyRevoked()
        activity()
        return true
    }

    @Synchronized
    fun configure(value: AutoLock) {
        policy = value
        schedule()
    }

    @Synchronized
    fun activity() {
        activityAt = SystemClock.elapsedRealtime()
        schedule()
    }

    @Synchronized
    private fun schedule() {
        handler.removeCallbacks(expiry)
        val delay = policy.idleMs ?: return
        if (vault != null) handler.postDelayed(expiry, (activityAt + delay - SystemClock.elapsedRealtime()).coerceAtLeast(0))
    }

    @Synchronized
    fun leavingNote() {
        if (policy == AutoLock.IMMEDIATELY && vault != null) lock()
    }

    @Synchronized
    fun leavingApp() {
        if (policy.idleMs == null || vault == null) lock()
    }

    @Synchronized
    fun returnedToApp() {
        val idle = policy.idleMs ?: return
        if (vault != null && SystemClock.elapsedRealtime() - activityAt >= idle) lock()
    }

    @Synchronized
    fun lock() {
        generation++
        handler.removeCallbacks(expiry)
        vault?.close()
        vault = null
        mutableRoot.value = null
        mutableGeneration.value = generation
        notifyRevoked()
    }
}
