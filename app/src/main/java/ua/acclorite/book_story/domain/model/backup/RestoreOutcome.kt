/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.model.backup

/**
 * What a swap at startup did, kept until the user has been told.
 *
 * [failed] means the swap was given up: the library is whatever was in place
 * by then, which may be partly the backup. [sources] are the folders the backup
 * came from — none of them carry over a reinstall, and a Drive book is found
 * only through the very folder it was added from.
 */
data class RestoreOutcome(
    val failed: Boolean,
    val books: Int,
    val sessions: Int,
    val sources: List<BackupManifest.Source>
)
