/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.model.backup

/**
 * Why a backup was refused. Every one of them leaves the library as it was.
 */
class RestoreException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason {
        /** No manifest, or one this app did not write. */
        NOT_A_BACKUP,

        /** The archive's layout or the database is newer than this app. */
        TOO_NEW,

        /** Unreadable, an entry that should not be there, or a bad database. */
        DAMAGED
    }
}
