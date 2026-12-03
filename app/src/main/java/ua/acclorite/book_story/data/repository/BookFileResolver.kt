/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.repository

import ua.acclorite.book_story.core.helpers.runCatchingCancellable
import ua.acclorite.book_story.core.log.logE
import ua.acclorite.book_story.core.log.messageForLog
import ua.acclorite.book_story.data.local.room.BookDatabase
import ua.acclorite.book_story.data.model.file.CachedFile
import ua.acclorite.book_story.data.service.FileProvider
import ua.acclorite.book_story.domain.model.library.Book
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "BookFileResolver"

/** Finds a book's file, and remembers the identity the provider gave it. */
@Singleton
class BookFileResolver @Inject constructor(
    private val database: BookDatabase,
    private val fileProvider: FileProvider
) {

    /**
     * The file this book names, and the identity it turned out to have.
     *
     * A row written before a document id was stored — every book already in a
     * library — learns its identity the first time it is resolved, which is the
     * first time anything can know it. Nothing is derived from the path: this is
     * what the provider answered about the file actually found. From then on the
     * book is reached by that id in one query, instead of by descending a tree a
     * listing at a time.
     *
     * The limit is inherited, not introduced: where a path is ambiguous the
     * fallback can find the wrong file, and now it remembers the wrong file. The
     * same open would have shown the same wrong book before, and only a path
     * could ever have been ambiguous.
     */
    suspend fun fileOf(book: Book): CachedFile {
        val file = fileProvider.getFileFromBook(book).getOrThrow()

        val documentId = file.documentId
        if (documentId != null &&
            book.id > 0 &&
            (book.documentId != documentId || book.documentAuthority != file.documentAuthority)
        ) {
            runCatchingCancellable {
                database.bookDao.updateIdentity(
                    id = book.id,
                    documentAuthority = file.documentAuthority,
                    documentId = documentId
                )
            }.onFailure { logE(TAG, "Could not remember the identity: ${it.messageForLog()}") }
        }

        return file
    }
}
