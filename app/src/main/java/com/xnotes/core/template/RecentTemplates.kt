package com.xnotes.core.template

/** The short "recently used" list of the template galleries: newest first, no repeats, capped. */
object RecentTemplates {

    const val LIMIT = 4

    /** [list] with [item] moved to the front, cut to [limit]. */
    fun push(list: List<String>, item: String, limit: Int = LIMIT): List<String> =
        (listOf(item) + list.filterNot { it == item }).take(limit)

    /** The list stored as one string; entries never hold a line break. */
    fun encode(list: List<String>): String = list.joinToString("\n")

    fun decode(text: String?): List<String> = text.orEmpty().lines().filter { it.isNotBlank() }
}
