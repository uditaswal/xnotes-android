package com.xnotes.platform

import android.content.Context
import com.xnotes.core.handwriting.InkStroke
import kotlinx.coroutines.flow.Flow

/**
 * Turns handwriting into text. Only the `full` flavour has an engine; the offline `foss` build
 * returns none, and the "Convert to text" action is hidden there.
 */
interface HandwritingEngine {
    /** True once the language model is on the device, so recognising needs no network. */
    suspend fun isReady(): Boolean

    /** Whether a Wi-Fi network currently has a validated Internet connection. */
    fun downloadWifiAvailable(): Flow<Boolean>

    /** Downloads the language model, once. Wi-Fi only. */
    suspend fun prepare()

    /** Recognises one line of strokes, left to right, and returns its text. */
    suspend fun recognizeLine(line: List<InkStroke>): String

    /** Releases any recognition session held by the engine. */
    fun close() = Unit
}

// `HandwritingProvider.create(context)` is declared once per flavour (src/foss, src/full), so the
// shared code can ask for an engine without knowing whether ML Kit is in the build.
