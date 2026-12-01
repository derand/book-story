/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.model.backup

/** What a finished backup holds, and how large it came out. */
data class BackupResult(
    val manifest: BackupManifest,
    val bytes: Long
)
