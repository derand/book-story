/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.model.backup

import androidx.compose.runtime.Immutable

/** What the Library tells the user on the first start after a restore. */
@Immutable
data class RestoreNotice(
    val failed: Boolean,
    val books: Int,
    val sessions: Int,
    /** The backup's folders that are not granted now, in the backup's order. */
    val missingSources: List<BackupManifest.Source>
)
