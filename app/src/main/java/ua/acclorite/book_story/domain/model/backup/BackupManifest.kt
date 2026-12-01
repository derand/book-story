/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.model.backup

/**
 * What a backup says about itself, written first so a restore can decide
 * whether to go on before reading anything else.
 *
 * [schema] is the one that decides: an older database is migrated by Room on
 * the next start, a newer one cannot be opened by this app at all and has to be
 * refused before anything is replaced. [format] guards the archive's layout the
 * same way. [versionCode] and [applicationId] are for a person reading the
 * file: a backup restores into any variant of the app.
 *
 * [filesDir] is the private directory the backup was taken from. The database
 * holds absolute paths into it — a cover's `file://` URI, the path of a book
 * the app keeps a copy of — and they contain the Android user id, so a restore
 * into a work profile rebases them from this prefix onto its own.
 *
 * [sources] are the folders the user had granted. A grant cannot be carried
 * over, and for a provider such as Google Drive a book's path is counted from
 * the granted folder itself, so only granting *the same* folders again finds
 * the books again. Naming them is what makes the hint after a restore useful.
 */
data class BackupManifest(
    val format: Int,
    val schema: Int,
    val versionCode: Int,
    val versionName: String,
    val applicationId: String,
    val filesDir: String,
    val createdAt: Long,
    val counts: Counts,
    val sources: List<Source>
) {

    /** What the confirmation before a restore lists. */
    data class Counts(
        val books: Int,
        val sessions: Int,
        val covers: Int,
        val ownedBooks: Int
    )

    /** A granted folder, by what a person would recognise it by. */
    data class Source(
        /** The app holding it — "Drive", "External Storage" — if it was known. */
        val provider: String?,
        /** What the provider calls the folder. */
        val name: String?,
        val authority: String?
    )
}
