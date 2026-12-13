package com.xnotes.platform

import android.content.Context

/** The offline build has no handwriting recogniser. */
object HandwritingProvider {
    @Suppress("UNUSED_PARAMETER")
    fun create(context: Context): HandwritingEngine? = null
}
