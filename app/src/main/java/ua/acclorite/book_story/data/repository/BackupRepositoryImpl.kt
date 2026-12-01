/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.repository

import ua.acclorite.book_story.data.backup.BackupWriter
import ua.acclorite.book_story.data.backup.RestoreOutcomeNote
import ua.acclorite.book_story.data.backup.RestoreStaging
import ua.acclorite.book_story.domain.model.backup.BackupManifest
import ua.acclorite.book_story.domain.model.backup.BackupResult
import ua.acclorite.book_story.domain.model.backup.RestoreOutcome
import ua.acclorite.book_story.domain.repository.BackupRepository
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupRepositoryImpl @Inject constructor(
    private val backupWriter: BackupWriter,
    private val restoreStaging: RestoreStaging,
    private val restoreOutcomeNote: RestoreOutcomeNote
) : BackupRepository {

    override fun write(output: OutputStream, sources: List<BackupManifest.Source>): BackupResult =
        backupWriter.write(output, sources)

    override fun stage(input: InputStream): BackupManifest = restoreStaging.stage(input)

    override fun discardStaged() = restoreStaging.discard()

    override fun markStagedPending() = restoreStaging.markPending()

    override fun readRestoreOutcome(): RestoreOutcome? = restoreOutcomeNote.read()

    override fun clearRestoreOutcome() = restoreOutcomeNote.clear()
}
