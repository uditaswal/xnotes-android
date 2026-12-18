package com.xnotes.ui

import com.xnotes.core.crypt.VaultJournalVersions
import com.xnotes.core.model.Document
import com.xnotes.core.model.snapshot
import com.xnotes.platform.VaultPdfDocument
import com.xnotes.platform.VaultPdfEditorSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.IdentityHashMap

/**
 * Coalesces editor snapshots while keeping at most one journal write per document.
 * State is owned by the main thread. Workers retain their own vault handle until
 * the last queued write or cleanup has finished.
 */
internal object VaultEditorJournals {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val states = IdentityHashMap<Document, State>()

    private class State(val vault: VaultPdfDocument, var codecForWrites: com.xnotes.format.DocumentCodec?, initialVersion: Long = 0) {
        val versions = VaultJournalVersions(initialVersion)
        var publishedVersion = -1L
        var published: VaultPdfEditorSnapshot? = null
        var latest: Document? = null
        var pending = false
        var retired = false
        var worker: Job? = null
    }

    /** Records the recovered revision so the next successful save can retire it. */
    fun seed(document: Document, snapshot: VaultPdfEditorSnapshot) {
        check(!states.containsKey(document))
        val state = State(checkNotNull(VaultPdfOwners.retain(document)), null, initialVersion = 1)
        state.publishedVersion = 1
        state.published = snapshot
        states[document] = state
    }

    /** Captures page lists on the main thread, as the ordinary save path does. */
    fun changed(document: Document, codec: com.xnotes.format.DocumentCodec) {
        val state = states[document] ?: run {
            val vault = VaultPdfOwners.retain(document) ?: return
            State(vault, codec).also { states[document] = it }
        }
        if (state.retired) return
        state.codecForWrites = codec
        state.versions.changed()
        state.latest = document.snapshot()
        state.pending = true
        start(state, document)
    }

    fun version(document: Document): Long = states[document]?.versions?.current ?: 0L

    /** Called only after the provider accepted the matching editor snapshot. */
    fun saved(document: Document, version: Long) {
        val state = states[document] ?: return
        val newer = state.versions.saved(version)
        if (!newer) {
            state.pending = false
            state.latest = null
        } else if (state.latest != null) {
            // The provider base advanced. Publish the newer editor state against it.
            state.pending = true
        }
        start(state, document)
    }

    /** May be called by a background release. Pending work finishes before the lease closes. */
    fun retire(document: Document) {
        scope.launch {
            val state = states[document] ?: return@launch
            state.retired = true
            start(state, document)
        }
    }

    private fun start(state: State, document: Document) {
        if (state.worker?.isActive == true) return
        // Dispatch before starting so the job is installed before its body can finish.
        state.worker = scope.launch(Dispatchers.Main) {
            try {
                while (true) {
                    val published = state.published
                    if (published != null && state.versions.canDiscard(state.publishedVersion)) {
                        val removed = withContext(Dispatchers.IO) {
                            runCatching { state.vault.discardJournal(published) }.isSuccess
                        }
                        if (removed && state.published === published) state.published = null
                        // A failed cleanup remains on disk for explicit recovery.
                        if (!removed) state.publishedVersion = Long.MAX_VALUE
                        continue
                    }
                    if (!state.pending) break
                    delay(400)
                    val snapshot = state.latest ?: break
                    val version = state.versions.current
                    val epoch = state.versions.baseEpoch
                    val previous = state.published
                    state.pending = false
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val codec = checkNotNull(state.codecForWrites)
                            state.vault.journal(previous, snapshot.pdfRedaction != null) { output ->
                                codec.write(snapshot, output, isCancelled = { !state.vault.isAvailable() })
                            }
                        }
                    }
                    result.onSuccess {
                        state.published = it
                        state.publishedVersion = version
                    }
                    // A save may have advanced the base while this journal was writing.
                    if (state.versions.needsRebase(epoch)) state.pending = true
                }
            } finally {
                state.worker = null
                if (state.retired) {
                    states.remove(document)
                    state.vault.close()
                }
            }
        }
    }
}
