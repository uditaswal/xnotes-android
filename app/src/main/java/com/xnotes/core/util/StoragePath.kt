package com.xnotes.core.util

/** Internal document IDs use literal path segments beneath the private notes directory. */
internal object StoragePath {
    fun validName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\u0000' !in name

    fun validId(id: String): Boolean =
        id == "root" || (id.startsWith("root/") && id.substring(5).split('/').all(::validName))
}
