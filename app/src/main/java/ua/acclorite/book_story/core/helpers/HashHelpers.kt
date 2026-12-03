/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.core.helpers

import java.security.MessageDigest

private val HEX_DIGITS = "0123456789abcdef".toCharArray()

/**
 * SHA-256 of [value]'s UTF-8 bytes, as 64 lower-case hex digits.
 *
 * Names files on disk (parse-cache entries and blobs, the reader's image
 * files), so its output must never change: a different spelling of the same
 * hash would orphan every file already written. `HexFormat` would do the same
 * but needs API 34.
 */
fun sha256Hex(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    val hex = CharArray(digest.size * 2)
    digest.forEachIndexed { i, byte ->
        val b = byte.toInt() and 0xff
        hex[i * 2] = HEX_DIGITS[b ushr 4]
        hex[i * 2 + 1] = HEX_DIGITS[b and 0x0f]
    }
    return String(hex)
}
