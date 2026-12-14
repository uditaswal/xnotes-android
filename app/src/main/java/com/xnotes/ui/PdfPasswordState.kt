package com.xnotes.ui

import com.xnotes.core.model.Document
import com.xnotes.platform.PdfOpenError
import com.xnotes.platform.PdfPasswordStore
import com.xnotes.platform.PdfProtection
import java.util.WeakHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class PdfPasswordEntry(val password: String, val remember: Boolean)

internal class PdfPasswordRequest(
    val failed: Boolean,
    val usesVault: Boolean,
    val answer: CompletableDeferred<PdfPasswordEntry?>,
    val retryRemembered: () -> Unit,
)

internal class PdfPasswordSaveRequest(
    val document: Document,
    val protection: PdfProtection,
    val complete: (PdfProtection?) -> Unit,
    val cancel: () -> Unit,
)

/** Passwords stay with live documents and their save snapshots, outside the serialized note. */
internal object PdfPasswordSessions {
    class Session(val protection: PdfProtection?, val ask: Boolean = false, val remember: Boolean = false)

    private val sessions = WeakHashMap<Document, Session>()

    @Synchronized operator fun get(document: Document): Session? = sessions[document]

    @Synchronized operator fun set(document: Document, session: Session?) {
        if (session == null) sessions.remove(document) else sessions[document] = session
    }

    fun snapshot(document: Document, snapshot: Document): Document =
        snapshot.also { this[it] = this[document] }
}

/** A stored PDF that PDFium could not open. */
internal class PdfUnreadable(val error: PdfOpenError?) : Exception()

internal suspend fun readPdfWithPassword(
    uri: String,
    store: PdfPasswordStore,
    cancelled: () -> Boolean,
    show: (PdfPasswordRequest?) -> Unit,
    onRememberFailed: () -> Unit,
    read: (PdfPasswordEntry) -> Document?,
): Document? = coroutineScope {
    val usesVault = withContext(Dispatchers.IO) { store.usesVault }
    suspend fun remembered() = withContext(Dispatchers.IO) { store.read(uri) }?.let { PdfPasswordEntry(it, true) }
    var cached = remembered()
    var failed = false
    while (!cancelled()) {
        val entry = cached ?: run {
            val answer = CompletableDeferred<PdfPasswordEntry?>()
            show(PdfPasswordRequest(failed, usesVault, answer) {
                launch {
                    remembered()?.let { answer.complete(it) }
                }
            })
            try {
                answer.await()
            } finally {
                show(null)
            } ?: return@coroutineScope null
        }
        try {
            val doc = withContext(Dispatchers.IO) { read(entry) }
            if (doc != null && entry.remember && cached == null && !cancelled()) {
                if (!withContext(Dispatchers.IO) { store.remember(uri, entry.password) }) onRememberFailed()
            }
            return@coroutineScope doc
        } catch (e: PdfUnreadable) {
            if (e.error != PdfOpenError.PASSWORD) throw e
            if (cached != null) withContext(Dispatchers.IO) { store.forget(uri) }
            cached = null
            failed = true
        }
    }
    null
}
