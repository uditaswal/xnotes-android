package com.xnotes.wiring

import java.io.File

/**
 * Source-scan helpers for reachability tests. A feature whose entry point is never called from
 * production code is invisible on the phone, which is what went wrong in round 1. These tests are
 * cheap (they only read text) and fail while that is true.
 */
object Reachability {
    internal fun root(): File = root

    private val root: File = listOf(File("src/main/java"), File("app/src/main/java")).first { it.exists() }

    private fun mainFiles(): List<File> = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    /** True when [symbol] (a function or class name) is referenced in a main source file other than [definedIn]. */
    fun isUsedOutside(symbol: String, definedIn: String): Boolean {
        val word = Regex("\\b" + Regex.escape(symbol) + "\\b")
        return mainFiles().any { it.name != definedIn && word.containsMatchIn(it.readText()) }
    }

    /** True when the source file mentions [text]. Use a path relative to [root] for shared filenames. */
    fun mentions(file: String, text: String): Boolean {
        val source = if ('/' in file) {
            root.resolve(file).takeIf { it.isFile }
        } else {
            val matches = mainFiles().filter { it.name == file }
            check(matches.size <= 1) { "Multiple source files named $file. Use a path relative to $root." }
            matches.singleOrNull()
        }
        return source?.readText()?.contains(text) == true
    }

    /** Fails with a readable message listing each [symbols] entry that nothing outside [definedIn] uses. */
    fun assertAllUsed(definedIn: String, vararg symbols: String) {
        val missing = symbols.filterNot { isUsedOutside(it, definedIn) }
        check(missing.isEmpty()) { "Not reachable from production code ($definedIn): $missing" }
    }
}
