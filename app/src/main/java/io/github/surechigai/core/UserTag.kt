package io.github.surechigai.core

import java.util.Locale

/**
 * Deterministically derives an 8-character alphanumeric tag (e.g. "7KM94P2W", displayed as "#7KM94P2W")
 * from an author ID. Used as a lightweight anti-impersonation badge so that users can tell
 * distinct authors apart even if they share the same nickname.
 */
object UserTag {

    /** Number of characters in the generated tag (8 chars × 5 bits = 40 bits, >1 trillion values). */
    const val LENGTH = 8

    /**
     * 32 human-friendly characters excluding visually confusing pairs:
     * '0' (zero) and 'O' (oh), '1' (one) and 'I' (eye).
     * 32 chars = exactly 5 bits per character.
     */
    private const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private val EMPTY_TAG = "0".repeat(LENGTH)

    /**
     * Computes an 8-character tag from an [authorId] (16 hex chars).
     * Returns "00000000" if authorId is blank.
     */
    fun fromAuthorId(authorId: String): String {
        val clean = authorId.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return EMPTY_TAG

        // Mix the author ID into a 64-bit seed using a simple 64-bit FNV-1a hash
        var hash = -0x2b4122d4f2cc7d16L // FNV offset basis
        for (i in 0 until clean.length) {
            hash = hash xor clean[i].code.toLong()
            hash *= 0x100000001b3L // FNV prime
        }

        // Avalanche step (splitmix64-like) to ensure full bit dispersion across all 64 bits
        var z = (hash xor (hash ushr 30)) * -0x4650c815c052ec49L
        z = (z xor (z ushr 27)) * -0x6a42b31b299e8f65L
        z = z xor (z ushr 31)

        val sb = StringBuilder(LENGTH)
        var bits = z
        for (i in 0 until LENGTH) {
            val index = (bits and 0x1FL).toInt()
            sb.append(ALPHABET[index])
            bits = bits ushr 5
        }
        return sb.toString()
    }

    /** Formatted representation with a leading hash (e.g. "#7KM94P2W"). */
    fun format(authorId: String): String = "#${fromAuthorId(authorId)}"
}
