package com.xnotes.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Keep the written revision even if cancellation discards the result of dispatching back to the
 * editor. A write that never reaches the editor's history handoff must be reverted.
 */
internal suspend fun <W : Any, R> handOffPdfSearchWrite(
    write: () -> W,
    accept: (W) -> R,
    abandon: suspend (W) -> Unit,
): R {
    var written: W? = null
    var accepted = false
    try {
        val completed = withContext(Dispatchers.IO) { write().also { written = it } }
        currentCoroutineContext().ensureActive()
        return accept(completed).also { accepted = true }
    } finally {
        if (!accepted) written?.let { revision ->
            withContext(NonCancellable) { abandon(revision) }
        }
    }
}
