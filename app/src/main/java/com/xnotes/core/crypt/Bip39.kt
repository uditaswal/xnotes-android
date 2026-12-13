package com.xnotes.core.crypt

import java.security.MessageDigest

/**
 * A 256-bit secret as 24 words from the BIP-39 English list, to be written down: the 24th word
 * carries 8 checksum bits, so a mistyped phrase is caught before it is used.
 */
class Bip39(private val words: List<String>) {
    init {
        require(words.size == 2048) { "the BIP-39 list has 2048 words" }
    }

    private val index: Map<String, Int> = words.withIndex().associate { (i, w) -> w to i }

    /** The 24 words that spell [entropy], 32 bytes. */
    fun encode(entropy: ByteArray): List<String> {
        require(entropy.size == 32) { "a recovery phrase spells 32 bytes" }
        val checksum = MessageDigest.getInstance("SHA-256").digest(entropy)[0]
        val bits = entropy.toList() + checksum
        val out = ArrayList<String>(24)
        var acc = 0
        var have = 0
        for (b in bits) {
            acc = (acc shl 8) or (b.toInt() and 0xFF)
            have += 8
            while (have >= 11) {
                have -= 11
                out += words[(acc shr have) and 0x7FF]
                acc = acc and ((1 shl have) - 1)
            }
        }
        return out
    }

    /** The 32 bytes [phrase] spells, or null when it is not 24 known words with a matching checksum. Case and spacing are forgiven. */
    fun decode(phrase: String): ByteArray? {
        val given = phrase.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (given.size != 24) return null
        var acc = 0
        var have = 0
        val bytes = ArrayList<Byte>(33)
        for (w in given) {
            val v = index[w] ?: return null
            acc = (acc shl 11) or v
            have += 11
            while (have >= 8) {
                have -= 8
                bytes += ((acc shr have) and 0xFF).toByte()
                acc = acc and ((1 shl have) - 1)
            }
        }
        val entropy = bytes.take(32).toByteArray()
        val checksum = MessageDigest.getInstance("SHA-256").digest(entropy)[0]
        return entropy.takeIf { bytes[32] == checksum }
    }
}
