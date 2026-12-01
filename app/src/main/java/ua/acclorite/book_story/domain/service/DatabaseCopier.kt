/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.service

/** Copies the database out where it can be read from outside the app. */
interface DatabaseCopier {

    /** Copies it as one consistent file, on IO, and returns the copy's path. */
    suspend fun copy(): String
}
