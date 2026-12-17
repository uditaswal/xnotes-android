package com.xnotes.ui

import com.xnotes.core.model.Document
import com.xnotes.platform.PdfOpenError
import com.xnotes.platform.PdfPasswordStore
import com.xnotes.platform.PdfProtection
import java.util.WeakHashMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
) {
    var verifying by mutableStateOf(false)
        private set

    /** Keep the prompt visible until the submitted password has been checked. */
    fun submit(entry: PdfPasswordEntry) {
        if (answer.complete(entry)) verifying = true
    }
}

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
        val request = if (cached == null) {
            val answer = CompletableDeferred<PdfPasswordEntry?>()
            lateinit var prompt: PdfPasswordRequest
            prompt = PdfPasswordRequest(failed, usesVault, answer) {
                launch {
                    remembered()?.let { prompt.submit(it) }
                }
            }
            show(prompt)
            prompt
        } else null
        try {
            val entry = cached ?: requireNotNull(request).answer.await() ?: return@coroutineScope null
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
        } finally {
            if (request != null) show(null)
        }
    }
    null
}
