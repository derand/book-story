/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.service

/**
 * The parse cache as Settings sees it: how much it holds, and a way to empty
 * it. Both walk the cache directory and block; call them on IO.
 */
interface ParseCacheStorage {

    /** Total size in bytes of every cached book (text + image blobs). */
    fun totalSizeBytes(): Long

    /** Deletes every cached book. */
    fun clear()
}
