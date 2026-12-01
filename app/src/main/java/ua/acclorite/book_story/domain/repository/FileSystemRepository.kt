/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.repository

import ua.acclorite.book_story.core.CoverImage
import ua.acclorite.book_story.domain.model.file.BookSource
import ua.acclorite.book_story.domain.model.file.DocumentIdentity
import ua.acclorite.book_story.domain.model.file.File
import ua.acclorite.book_story.domain.model.library.Book

interface FileSystemRepository {
    /**
     * Every file in a format the app reads, under every granted folder: a full
     * walk, one query per directory, and cancellable between them. What the
     * library already holds is not taken out here — that changes far more often
     * than the folders do.
     */
    suspend fun listBookFiles(): Result<List<File>>

    suspend fun getBookFromFile(
        file: File
    ): Result<Pair<Book, CoverImage?>>

    /**
     * The file behind a URI handed over by another app. Its [File.path] is empty
     * when the providing app exposes no real path — which is not a failure, only
     * a file that cannot be matched against the library or added to it.
     */
    suspend fun getFileFromUri(
        uri: String
    ): Result<File>

    /**
     * Where [book]'s path leads through the granted folders now, or a failure
     * when nothing reaches it. Asked of the book as given: pass it without its
     * preview URI to ask whether a grant alone reaches it.
     */
    suspend fun findBookDocument(book: Book): Result<DocumentIdentity>

    /**
     * Every place the user granted, whether or not it answers — unlike
     * [listBookFiles], where a source that says nothing is indistinguishable
     * from an empty folder.
     */
    suspend fun getStorageSources(): Result<List<BookSource>>
}