package com.xnotes.ui

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Flush the whole replacement before publishing it. Call under the PDF write lock. */
internal inline fun stagePdfFile(file: File, fill: (FileOutputStream) -> Unit): Boolean {
    val staged = File(file.parentFile, file.name + ".edit")
    var published = false
    try {
        FileOutputStream(staged).use { out ->
            fill(out)
            out.fd.sync()
        }
        published = staged.renameTo(file)
        return published
    } catch (_: IOException) {
        return false
    } finally {
        if (!published) staged.delete()
    }
}
