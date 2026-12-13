package com.xnotes.platform

import android.content.Context

/** The full build recognises handwriting with ML Kit Digital Ink. */
object HandwritingProvider {
    fun create(context: Context): HandwritingEngine? = MlKitHandwriting(context.applicationContext)
}
