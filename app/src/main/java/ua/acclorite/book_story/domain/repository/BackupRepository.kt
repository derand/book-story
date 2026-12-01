/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.repository

import ua.acclorite.book_story.domain.model.backup.BackupManifest
import ua.acclorite.book_story.domain.model.backup.BackupResult
import ua.acclorite.book_story.domain.model.backup.RestoreOutcome
import java.io.InputStream
import java.io.OutputStream

/** Backups and restores of the library. Every call blocks; call them on IO. */
interface BackupRepository {

    /** Writes a backup into [output], naming [sources] in its manifest. */
    fun write(output: OutputStream, sources: List<BackupManifest.Source>): BackupResult

    /**
     * Unpacks and checks the backup in [input] and returns its manifest, or
     * throws `RestoreException`. Nothing the library uses is touched.
     */
    fun stage(input: InputStream): BackupManifest

    /** Drops the staged backup. */
    fun discardStaged()

    /** Marks the staged backup to be swapped in on the next start. */
    fun markStagedPending()

    /** What the last swap did, or null when there is nothing to tell. */
    fun readRestoreOutcome(): RestoreOutcome?

    /** Forgets the last swap's outcome. */
    fun clearRestoreOutcome()
}
