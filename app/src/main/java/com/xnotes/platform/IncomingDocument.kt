package com.xnotes.platform

import android.content.Context
import android.net.Uri

/** External imports must not read local paths or our private notes on a sender's behalf. */
internal fun Uri.isIncomingDocument(context: Context): Boolean =
    scheme == "content" && !authority.isNullOrBlank() &&
        authority?.substringAfterLast('@') !in setOf("${context.packageName}.documents", "${context.packageName}.fileprovider")
