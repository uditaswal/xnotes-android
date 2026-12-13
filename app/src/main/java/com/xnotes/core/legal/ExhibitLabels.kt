package com.xnotes.core.legal

/** Numeric and alphabetic exhibit series, both starting at one. */
enum class ExhibitSeries {
    LETTERS, NUMBERS;

    fun suffix(number: Int): String {
        require(number > 0)
        if (this == NUMBERS) return number.toString()
        var value = number
        return buildString {
            while (value > 0) {
                value--
                append('A' + value % 26)
                value /= 26
            }
            reverse()
        }
    }

    fun number(suffix: String): Int? {
        if (this == NUMBERS) return suffix.toIntOrNull()?.takeIf { it > 0 && it.toString() == suffix }
        var value = 0L
        for (letter in suffix) {
            if (letter !in 'A'..'Z') return null
            value = value * 26 + (letter - 'A' + 1)
            if (value > Int.MAX_VALUE) return null
        }
        return value.toInt().takeIf { it > 0 }
    }

    /** The first number after the largest existing label in this series. */
    fun next(labels: Sequence<String>, prefix: String): Int? {
        val last = labels.filter { it.startsWith(prefix) }
            .mapNotNull { number(it.removePrefix(prefix)) }
            .maxOrNull() ?: 0
        return if (last == Int.MAX_VALUE) null else last + 1
    }
}
