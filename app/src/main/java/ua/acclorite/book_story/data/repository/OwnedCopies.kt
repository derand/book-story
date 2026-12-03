/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.repository

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ua.acclorite.book_story.core.log.logW
import ua.acclorite.book_story.core.log.messageForLog
import ua.acclorite.book_story.data.cache.ParseCache
import ua.acclorite.book_story.data.model.file.CachedFile
import ua.acclorite.book_story.data.model.file.CachedFileCompat
import ua.acclorite.book_story.data.storage.OwnedBookFiles
import ua.acclorite.book_story.domain.model.library.Book
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "OwnedCopies"

/**
 * The lifecycle of a book's own copy — taking it, taking it again, giving it
 * up — with the parse-cache entry following the bytes each time, so a move
 * between the original and the copy never costs a re-parse.
 *
 * Every function throws on failure and runs on IO.
 */
@Singleton
class OwnedCopies @Inject constructor(
    private val application: Application,
    private val files: BookFileResolver,
    private val ownedBookFiles: OwnedBookFiles,
    private val parseCache: ParseCache
) {

    /** Copies [book]'s file in and returns the copy's path. */
    suspend fun store(book: Book): String = withContext(Dispatchers.IO) {
        val source = files.fileOf(book)
        val sourceKey = source.cacheKey
        val size = source.size
        val lastModified = source.lastModified

        val stored = ownedBookFiles.store(source, book.id)
            ?: throw IllegalStateException("Could not store ${source.name}.")

        // The preview parsed this book a moment ago and cached the result under
        // the path it had then. Moving the entry is what keeps the second open
        // instant; without it the book is parsed again to produce exactly the
        // same text.
        parseCache.rekey(
            fromKey = sourceKey,
            toKey = stored.absolutePath,
            size = size,
            lastModified = lastModified
        )

        stored.absolutePath
    }

    suspend fun delete(bookId: Int) = withContext(Dispatchers.IO) {
        ownedBookFiles.delete(bookId)
    }

    suspend fun keepOnly(bookId: Int, path: String) = withContext(Dispatchers.IO) {
        ownedBookFiles.keepOnly(bookId, path)
    }

    /**
     * Takes the copy again from where it came from, and returns its path.
     *
     * A copy does not notice its original changing, and cannot: once stored,
     * the book is found by a path in the app's own directory and nothing looks
     * at the source again. So this is the only way an edited book reaches a
     * reader who chose to keep a copy — asked for, never guessed at.
     */
    suspend fun refresh(book: Book): String = withContext(Dispatchers.IO) {
        val source = readableOrigin(book)

        // Read before the store: a new copy of the same name replaces the old
        // file, and with it the size and date its cache entry is under.
        val old = copyOf(book)
        val oldKey = old.cacheKey
        val oldSize = old.size
        val oldLastModified = old.lastModified

        val stored = ownedBookFiles.store(source, book.id)
            ?: throw IllegalStateException("Could not store ${source.name}.")

        // The entry of the copy just replaced, dropped explicitly — and only now,
        // so a failed store keeps it. The new copy carries the source's size and
        // date, so it would miss anyway, but a book's worth of parsed text would
        // sit in the cache until eviction got to it.
        val sameKey = oldKey == stored.absolutePath &&
                oldSize == source.size && oldLastModified == source.lastModified
        if (!sameKey) parseCache.remove(oldKey, oldSize, oldLastModified)

        // Whatever the source was parsed into is the new copy's to use: the bytes
        // are the same bytes.
        parseCache.rekey(
            fromKey = source.cacheKey,
            toKey = stored.absolutePath,
            size = source.size,
            lastModified = source.lastModified
        )

        stored.absolutePath
    }

    /**
     * The path to read [book] from once its copy is given up. The other
     * direction of [store], and it asks the same question in reverse: the
     * original has to answer *before* anything else happens, or the book would
     * be left with neither.
     */
    suspend fun origin(book: Book): String = withContext(Dispatchers.IO) {
        readableOrigin(book)

        // The path recorded when the copy was made, not the one the file reports
        // now: a cloud provider's `path` is invented, and asking for it again can
        // answer with the root of the tree rather than the document — which
        // would leave the book pointing at a directory.
        book.originPath!!
    }

    /** Deletes [book]'s copy, moving its parse-cache entry back to the original. */
    suspend fun release(book: Book) = withContext(Dispatchers.IO) {
        // The copy carries the original's size and date, so the parse cache
        // entry moves back exactly as it moved here, and reading in place again
        // costs no re-parse. A cache that cannot follow is a re-parse, never a
        // reason to keep the copy.
        runCatching {
            val copy = copyOf(book)
            parseCache.rekey(
                fromKey = copy.cacheKey,
                toKey = originOf(book).cacheKey,
                size = copy.size,
                lastModified = copy.lastModified
            )
        }.onFailure {
            logW(TAG, "Could not move the cache entry of [${book.id}]: ${it.messageForLog()}")
        }

        ownedBookFiles.delete(book.id)
    }

    /** The copy [book] is read from now, as the parse cache knows it. */
    private fun copyOf(book: Book): CachedFile =
        CachedFileCompat.fromFile(application, java.io.File(book.filePath))

    private suspend fun readableOrigin(book: Book): CachedFile {
        val source = originOf(book)
        if (!source.canAccess()) {
            throw IllegalStateException("${source.name} cannot be read.")
        }
        return source
    }

    /**
     * The original [book]'s copy was made from, resolved through the identity
     * it was copied from — which is what finds a book whose path is a cloud
     * provider's invention.
     */
    private suspend fun originOf(book: Book): CachedFile {
        val originPath = book.originPath
            ?: throw IllegalStateException("${book.title} has no origin.")
        return files.fileOf(
            book.copy(
                filePath = originPath,
                documentAuthority = book.originAuthority,
                documentId = book.originDocumentId
            )
        )
    }
}
