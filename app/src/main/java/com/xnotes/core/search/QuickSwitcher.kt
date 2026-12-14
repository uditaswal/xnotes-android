package com.xnotes.core.search

/**
 * One line of the quick switcher: an action to run, a note opened lately, or a note found by name.
 * [id] is what the caller acts on (a document URI, or an action key) and is what equal lines share.
 */
data class QuickItem(val id: String, val title: String, val kind: Kind, val detail: String = "") {
    enum class Kind { ACTION, RECENT, NOTE }
}

/**
 * Ranks the quick switcher's lines against what was typed. Matching reads letters the way search
 * does (case and accents ignored) and every word typed has to match, so "proj plan" finds
 * "Project plan 2024". A title that starts with a word scores above one that merely contains it,
 * and a run of letters above letters picked from here and there.
 */
object QuickSwitcherRanker {
    private const val PREFIX = 1000
    private const val WORD_START = 800
    private const val CONTAINS = 600
    private const val SCATTERED = 300
    private const val RECENT_BONUS = 40
    private const val ACTION_BONUS = 20

    /** The title as it is compared: folded letters only, one space between words. */
    internal fun fold(text: String): String = buildString {
        var space = false
        for (c in text) {
            if (c.isWhitespace()) {
                space = length > 0
                continue
            }
            val f = SearchFold.fold(c, matchCase = false)
            if (f == SearchFold.IGNORE) continue
            if (space) append(' ')
            space = false
            append(f)
        }
    }

    /** How well [word] (already folded) fits the folded [title]; negative when it does not. */
    internal fun scoreWord(word: String, title: String): Int {
        if (word.isEmpty()) return 0
        if (title.startsWith(word)) return PREFIX - (title.length - word.length).coerceAtMost(200)
        var from = 0
        while (true) {
            val at = title.indexOf(word, from)
            if (at < 0) break
            if (title[at - 1].let { !it.isLetterOrDigit() }) return WORD_START - at.coerceAtMost(200)
            from = at + 1
        }
        val inside = title.indexOf(word)
        if (inside >= 0) return CONTAINS - inside.coerceAtMost(200)
        var next = 0
        var gaps = 0
        var last = -1
        for (c in word) {
            val at = title.indexOf(c, next)
            if (at < 0) return -1
            if (last >= 0) gaps += at - last - 1
            last = at
            next = at + 1
        }
        return SCATTERED - gaps.coerceAtMost(250)
    }

    /** How well [query] fits [title]: negative for no match, 0 for an empty query, else higher is better. */
    fun score(query: String, title: String): Int {
        val words = fold(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return 0
        val folded = fold(title)
        var worst = Int.MAX_VALUE
        for (word in words) {
            val s = scoreWord(word, folded)
            if (s < 0) return -1
            worst = minOf(worst, s)
        }
        return worst
    }

    /**
     * The best [limit] of [items] for [query]. An empty query keeps the order given. A note that is both
     * recent and found by name appears once, as the recent.
     */
    fun rank(query: String, items: List<QuickItem>, limit: Int = 30): List<QuickItem> {
        val unique = LinkedHashMap<String, QuickItem>()
        for (item in items) {
            val seen = unique[item.id]
            if (seen == null || rankOf(item.kind) < rankOf(seen.kind)) unique[item.id] = item
        }
        val kept = unique.values
        if (fold(query).isEmpty()) return kept.take(limit)
        return kept.mapNotNull { item ->
            val s = score(query, item.title)
            if (s < 0) null else item to s + when (item.kind) {
                QuickItem.Kind.RECENT -> RECENT_BONUS
                QuickItem.Kind.ACTION -> ACTION_BONUS
                QuickItem.Kind.NOTE -> 0
            }
        }.sortedWith(compareByDescending<Pair<QuickItem, Int>> { it.second }.thenBy { it.first.title.lowercase() })
            .take(limit).map { it.first }
    }

    private fun rankOf(kind: QuickItem.Kind) = when (kind) {
        QuickItem.Kind.RECENT -> 0
        QuickItem.Kind.ACTION -> 1
        QuickItem.Kind.NOTE -> 2
    }
}
