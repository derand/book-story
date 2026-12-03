/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.core.helpers

import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest

/** [sha256Hex] names files on disk, so its spelling must not drift. */
class HashHelpersTest {

    @Test
    fun matchesKnownVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha256Hex("")
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex("abc")
        )
    }

    @Test
    fun spellsEveryHashAsTheFormerPerByteFormatDid() {
        listOf(
            "images/cover.jpg",
            "15|/storage/emulated/0/Download/книга.fb2|33824181|1754000000000",
            "com.android.providers.downloads.documents|msf:1000006841",
            "#img_0001.png"
        ).forEach { value ->
            assertEquals(formerSha256Hex(value), sha256Hex(value))
        }
    }

    /** What ParseCache and ReaderImageFiles each had before the helper. */
    private fun formerSha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
}
