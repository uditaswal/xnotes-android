package com.xnotes.platform

import android.content.Context
import com.xnotes.R
import java.io.File

/**
 * How large a PDF the native engines take. They hold the whole file in memory, and a failed
 * allocation in native code ends the process, which nothing can catch; a larger PDF is refused
 * with a sentence instead. The Rust side keeps the same bound (`MAX_INPUT_BYTES`).
 */
internal object PdfKitLimits {
    const val MAX_BYTES = 192L * 1024 * 1024

    /** [file]'s bytes for the engine, or a [PdfKitException] saying it is too large. */
    fun read(file: File, context: Context): ByteArray {
        if (file.length() > MAX_BYTES) {
            throw PdfKitException(context.getString(R.string.pdf_too_large_to_edit, (MAX_BYTES shr 20).toInt()))
        }
        return file.readBytes()
    }
}
