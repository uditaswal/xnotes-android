package com.xnotes.platform

import java.io.Closeable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates live PDF consumers with envelope conversion. Admission never waits for
 * IO. A conversion excludes new consumers until its provider transaction finishes.
 */
internal object VaultPdfConsumers {
    private val readers = mutableMapOf<String, Int>()
    private val converting = mutableSetOf<String>()
    private val mutableChanges = MutableStateFlow(0L)
    val changes = mutableChanges.asStateFlow()

    @Synchronized
    fun isConverting(uri: String): Boolean = PdfExports.keyOf(uri) in converting

    @Synchronized
    fun acquire(uri: String): Closeable {
        val key = PdfExports.keyOf(uri)
        check(key !in converting) { "The PDF protection is changing." }
        readers[key] = (readers[key] ?: 0) + 1
        return token {
            val count = checkNotNull(readers[key])
            if (count == 1) readers.remove(key) else readers[key] = count - 1
        }
    }

    @Synchronized
    fun conversion(uri: String): Closeable {
        val key = PdfExports.keyOf(uri)
        check(key !in converting && key !in readers) { "The PDF is in use." }
        converting.add(key)
        mutableChanges.value++
        return token {
            converting.remove(key)
            mutableChanges.value++
        }
    }

    private fun token(release: () -> Unit): Closeable = object : Closeable {
        private var closed = false
        override fun close() = synchronized(this@VaultPdfConsumers) {
            if (!closed) {
                closed = true
                release()
            }
            Unit
        }
    }
}
