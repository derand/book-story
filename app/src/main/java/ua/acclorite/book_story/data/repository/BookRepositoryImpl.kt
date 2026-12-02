/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.repository

import android.net.Uri
import androidx.core.net.toUri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import ua.acclorite.book_story.core.CoverImage
import ua.acclorite.book_story.core.helpers.mapCatchingCancellable
import ua.acclorite.book_story.core.helpers.runCatchingCancellable
import ua.acclorite.book_story.core.log.BOOK_TIMING
import ua.acclorite.book_story.core.log.bookTimingNote
import ua.acclorite.book_story.core.log.logE
import ua.acclorite.book_story.core.log.logW
import ua.acclorite.book_story.core.log.messageForLog
import ua.acclorite.book_story.core.log.timed
import ua.acclorite.book_story.data.cache.ParseCache
import ua.acclorite.book_story.data.cache.ReaderImageFiles
import ua.acclorite.book_story.data.converter.CategoryConverter
import ua.acclorite.book_story.data.local.room.BookDatabase
import ua.acclorite.book_story.data.mapper.book.BookMapper
import ua.acclorite.book_story.data.mapper.file.FileMapper
import ua.acclorite.book_story.data.model.file.CachedFile
import ua.acclorite.book_story.data.parser.cover.CoverParser
import ua.acclorite.book_story.data.parser.text.TextParser
import ua.acclorite.book_story.data.service.FileProvider
import ua.acclorite.book_story.data.settings.SettingsManager
import ua.acclorite.book_story.data.storage.OwnedBookFiles
import ua.acclorite.book_story.domain.model.file.File
import ua.acclorite.book_story.domain.model.library.Book
import ua.acclorite.book_story.domain.model.library.findForFile
import ua.acclorite.book_story.domain.model.reader.BookImage
import ua.acclorite.book_story.domain.model.reader.ParsedText
import ua.acclorite.book_story.domain.model.reader.ReaderText
import ua.acclorite.book_story.domain.repository.BookRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

private const val TAG = "BookRepository"

@Singleton
class BookRepositoryImpl @Inject constructor(
    private val database: BookDatabase,
    private val bookMapper: BookMapper,
    private val fileMapper: FileMapper,
    private val coverParser: CoverParser,
    private val textParser: TextParser,
    private val fileProvider: FileProvider,
    private val parseCache: ParseCache,
    private val readerImageFiles: ReaderImageFiles,
    private val ownedBookFiles: OwnedBookFiles,
    private val imagePass: ImagePass,
    private val settings: SettingsManager
) : BookRepository {

    /** The book, and the file [getText] resolved for it. */
    private data class OpenedBookFile(val bookId: Int, val file: CachedFile)

    /**
     * What the last [getText] resolved. [loadBookImages] runs a moment later for
     * the same book, and resolving it again is not free: [FileProvider] finds a
     * book by walking every persisted SAF tree, a ContentResolver query per
     * directory and the largest named step of an open, and for EPUB a second
     * [CachedFile] means a second copy of the whole book, since
     * [CachedFile.rawFile] is a per-instance `lazy`.
     *
     * Deliberately one entry rather than a cache keyed by path. It is read only by
     * the image pass that follows the open that wrote it, so it cannot serve a
     * stale grant or a path the user has since edited — the next open overwrites
     * it, and every other caller still asks [FileProvider].
     *
     * It also owns the book copy: the entry it replaces gives its copy up (see
     * [rememberOpenedFile]), and the last one goes when the app is left.
     */
    @Volatile
    private var lastOpenedFile: OpenedBookFile? = null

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
    private suspend fun fileOf(book: Book): CachedFile {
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

    override fun observeLibraryBooks(): Flow<List<Book>> =
        database.bookDao.observeLibraryBooks().map { rows ->
            rows.map { row -> bookMapper.toBook(row.book).copy(lastOpened = row.lastOpened) }
        }

    override suspend fun getBook(bookId: Int): Result<Book> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            database.bookDao.findBookById(bookId).let {
                if (it == null) throw NoSuchElementException("Couldn't get book [$bookId].")
                else bookMapper.toBook(it)
            }
        }
    }

    override suspend fun getText(bookId: Int): Result<ParsedText> {
        return withContext(Dispatchers.IO) {
            timed("  open: book row") { getBook(bookId) }
                .mapCatchingCancellable { book ->
                    // Walks every persisted SAF tree looking for the book's path,
                    // a ContentResolver query per directory — hence timed on its own.
                    timed("  open: find file") {
                        fileOf(book)
                    }.also { rememberOpenedFile(bookId, it) }
                        .let { book to it }
                }
                .mapCatchingCancellable { (book, cachedFile) ->
                    // A size-cap of 0 means the parse cache is disabled entirely.
                    val capMb = settings.parseCacheSizeMb.lastValue
                    // A source that reports neither its size nor its modification
                    // time cannot be cached against: the two exist to notice the
                    // file changing, and an entry that can never go stale can
                    // never be invalidated either.
                    val cachingEnabled = capMb > 0 && cachedFile.hasKnownMetadata
                    val maxBytes = capMb.toLong() * 1024 * 1024

                    // The parse-cache key, resolved before the cache is consulted
                    // so its cost is not counted as cache time. Each of the three
                    // is a lazy property that may be a ContentResolver round-trip
                    // against the document URI; `size` and `lastModified` share
                    // one query, so whichever is asked for first pays for both.
                    val key = timed("  open: key") { cachedFile.cacheKey }
                    val size = timed("  open: key size") { cachedFile.size }
                    val lastModified = timed("  open: key modified") {
                        cachedFile.lastModified
                    }

                    // The book has just learned its identity, so the entry
                    // written under the old one is moved rather than left to be
                    // parsed again into the very same text.
                    if (cachingEnabled && book.documentId == null &&
                        cachedFile.documentId != null
                    ) {
                        parseCache.rekey(
                            fromKey = cachedFile.legacyCacheKey,
                            toKey = key,
                            size = size,
                            lastModified = lastModified
                        )
                    }

                    timed("getText", describe = { it.describeForTiming() }) {
                        val cached = if (cachingEnabled) parseCache.read(
                            key, size, lastModified
                        ) else null

                        bookTimingNote {
                            val state = when {
                                capMb <= 0 -> "cache off"
                                !cachedFile.hasKnownMetadata ->
                                    "cache skipped — the provider reports no size or date"
                                cached != null -> "cache HIT"
                                else -> "cache MISS"
                            }
                            "$state — ${cachedFile.name}, ${size / 1024} KB"
                        }

                        if (cached != null) {
                            // Hit: the stored text carries image metadata only. Its
                            // bytes are loaded in the background (see [loadBookImages])
                            // so the reader can show the text right away; the layout
                            // is unaffected, image slots are sized from the cached
                            // width/height.
                            cached
                        } else {
                            // With images off the reader never renders them, so the
                            // parse keeps their size (the cached text is the same
                            // either way) but not their bytes — on an image-heavy
                            // book that is tens of MB held for the whole session.
                            timed("  parse", describe = { it.describeForTiming() }) {
                                textParser.parse(
                                    cachedFile,
                                    keepImageBytes = settings.images.lastValue
                                )
                            }.also { fresh ->
                                // Best-effort caching; skip empty/failed parses.
                                if (cachingEnabled && fresh.text.isNotEmpty()) {
                                    timed("  cache write") {
                                        parseCache.write(
                                            key,
                                            size,
                                            lastModified,
                                            fresh,
                                            maxBytes = maxBytes,
                                            // The parse read these bytes and the
                                            // pass is about to write them out
                                            // anyway; written here they are
                                            // written once, and to the entry that
                                            // outlives the process.
                                            images = fresh.collectImageBytes()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
        }
    }

    /**
     * Resolves [srcs] through [ImagePass], reporting each through [onImage] as
     * soon as it is available.
     *
     * Runs off the reader's critical path — the text is already on screen.
     */
    override suspend fun loadBookImages(
        bookId: Int,
        srcs: Set<String>,
        parsed: Map<String, ByteArray>,
        onImage: (src: String, image: BookImage.Ready) -> Unit
    ): Result<Unit> {
        if (srcs.isEmpty()) return Result.success(Unit)
        return withContext(Dispatchers.IO) {
            val pass = coroutineContext.job
            // Measured from here, before the file is resolved.
            val passStart = if (BOOK_TIMING) System.nanoTime() else 0L
            resolveOpenedFile(bookId)
                .mapCatchingCancellable { cachedFile ->
                    imagePass.run(
                        bookId = bookId,
                        file = cachedFile,
                        srcs = srcs,
                        parsed = parsed,
                        capMb = settings.parseCacheSizeMb.lastValue,
                        startedAt = passStart,
                        isActive = { pass.isActive },
                        onImage = onImage
                    )
                }
        }
    }

    /**
     * The book's file for the image pass: the one the open resolved a moment ago
     * when it is the same book, and the ordinary walk otherwise — the reader can be
     * entered by a restored back stack, which this process never opened.
     */
    private suspend fun resolveOpenedFile(bookId: Int): Result<CachedFile> {
        lastOpenedFile?.takeIf { it.bookId == bookId }?.let { opened ->
            bookTimingNote { "images: reused the file the open resolved" }
            return Result.success(opened.file)
        }
        return getBook(bookId).mapCatchingCancellable {
            timed("  images: find file") { fileOf(it) }
        }.onSuccess { rememberOpenedFile(bookId, it) }
    }

    /**
     * Makes [file] the [lastOpenedFile], and releases the copy of the one it
     * replaces: that copy was kept only for its own image pass, so a session
     * holds one book copy at a time rather than one per open.
     */
    private fun rememberOpenedFile(bookId: Int, file: CachedFile) {
        val previous = lastOpenedFile
        lastOpenedFile = OpenedBookFile(bookId, file)
        if (previous != null && previous.file !== file) previous.file.releaseRawFile()
    }

    override suspend fun keepOnlyBookImages(bookId: Int): Result<Unit> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            readerImageFiles.keepOnly(bookId)
        }
    }

    override suspend fun dropBookImages(bookId: Int): Result<Unit> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            readerImageFiles.drop(bookId)
        }
    }

    override suspend fun storeBookFile(book: Book): Result<String> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            val source = fileOf(book)
            val sourceKey = source.cacheKey
            val size = source.size
            val lastModified = source.lastModified

            val stored = ownedBookFiles.store(source, book.id)
                ?: throw IllegalStateException("Could not store ${source.name}.")

            // The preview parsed this book a moment ago and cached the result
            // under the path it had then. Moving the entry is what keeps the
            // second open instant; without it the book is parsed again to
            // produce exactly the same text.
            parseCache.rekey(
                fromKey = sourceKey,
                toKey = stored.absolutePath,
                size = size,
                lastModified = lastModified
            )

            stored.absolutePath
        }
    }

    override suspend fun deleteBookFile(bookId: Int): Result<Unit> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            ownedBookFiles.delete(bookId)
        }
    }

    override suspend fun keepOnlyBookFile(bookId: Int, path: String): Result<Unit> =
        runCatchingCancellable {
            withContext(Dispatchers.IO) {
                ownedBookFiles.keepOnly(bookId, path)
            }
        }

    /**
     * Takes the copy again from where it came from.
     *
     * A copy does not notice its original changing, and cannot: once stored,
     * the book is found by a path in the app's own directory and nothing looks
     * at the source again. So this is the only way an edited book reaches a
     * reader who chose to keep a copy — asked for, never guessed at.
     */
    override suspend fun refreshBookFile(book: Book): Result<String> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            val source = originOf(book)
            if (!source.canAccess()) {
                throw IllegalStateException("${source.name} cannot be read.")
            }

            // Read before the store: a new copy of the same name replaces the
            // old file, and with it the size and date its cache entry is under.
            val old = java.io.File(book.filePath)
            val oldSize = old.length()
            val oldLastModified = old.lastModified()

            val stored = ownedBookFiles.store(source, book.id)
                ?: throw IllegalStateException("Could not store ${source.name}.")

            // The entry of the copy just replaced, dropped explicitly — and only
            // now, so a failed store keeps it. The new copy carries the source's
            // size and date, so it would miss anyway, but a book's worth of
            // parsed text would sit in the cache until eviction got to it.
            val sameKey = book.filePath == stored.absolutePath &&
                    oldSize == source.size && oldLastModified == source.lastModified
            if (!sameKey) parseCache.remove(book.filePath, oldSize, oldLastModified)

            // Whatever the source was parsed into is the new copy's to use: the
            // bytes are the same bytes.
            parseCache.rekey(
                fromKey = source.cacheKey,
                toKey = stored.absolutePath,
                size = source.size,
                lastModified = source.lastModified
            )

            stored.absolutePath
        }
    }

    /**
     * The other direction of [storeBookFile], and it asks the same question in
     * reverse: the original has to answer *before* anything else happens, or
     * the book would be left with neither.
     */
    override suspend fun resolveBookOrigin(book: Book): Result<String> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            val source = originOf(book)
            if (!source.canAccess()) {
                throw IllegalStateException("${source.name} cannot be read.")
            }

            // The path recorded when the copy was made, not the one the file
            // reports now: a cloud provider's `path` is invented, and asking
            // for it again can answer with the root of the tree rather than
            // the document — which would leave the book pointing at a
            // directory.
            book.originPath!!
        }
    }

    override suspend fun releaseBookFile(book: Book): Result<Unit> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            // The copy carries the original's size and date, so the parse cache
            // entry moves back exactly as it moved here, and reading in place
            // again costs no re-parse. A cache that cannot follow is a re-parse,
            // never a reason to keep the copy.
            runCatching {
                val copy = java.io.File(book.filePath)
                parseCache.rekey(
                    fromKey = book.filePath,
                    toKey = originOf(book).cacheKey,
                    size = copy.length(),
                    lastModified = copy.lastModified()
                )
            }.onFailure {
                logW(TAG, "Could not move the cache entry of [${book.id}]: ${it.messageForLog()}")
            }

            ownedBookFiles.delete(book.id)
        }
    }

    /**
     * The original [book]'s copy was made from, resolved through the identity
     * it was copied from — which is what finds a book whose path is a cloud
     * provider's invention.
     */
    private suspend fun originOf(book: Book): CachedFile {
        val originPath = book.originPath
            ?: throw IllegalStateException("${book.title} has no origin.")
        return fileOf(
            book.copy(
                filePath = originPath,
                documentAuthority = book.originAuthority,
                documentId = book.originDocumentId
            )
        )
    }

    /** What the timing log says about a parsed book: how much text, how many images. */
    private fun ParsedText.describeForTiming(): String {
        val images = text.filterIsInstance<ReaderText.Image>()
        val chars = text.filterIsInstance<ReaderText.Text>().sumOf { it.line.length }
        return "chars=$chars images=${images.size} " +
                "imageBytes=${images.sumOf { it.image.bytes.size } / 1024} KB"
    }

    /** Encoded bytes of every image that has them, keyed by src. */
    private fun ParsedText.collectImageBytes(): Map<String, ByteArray> =
        text.asSequence()
            .filterIsInstance<ReaderText.Image>()
            .map { it.image }
            .filter { it.bytes.isNotEmpty() }
            .associate { it.src to it.bytes }

    override suspend fun getFileFromBook(bookId: Int): Result<File> {
        return withContext(Dispatchers.IO) {
            getBook(bookId)
                .mapCatchingCancellable { fileOf(it) }
                .mapCatchingCancellable { fileMapper.toFile(it) }
        }
    }

    override suspend fun addBook(book: Book): Result<Int> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            database.bookDao.insertBook(bookMapper.toBookEntity(book)).toInt()
        }
    }

    override suspend fun findLibraryBookForFile(
        filePath: String,
        fileName: String,
        documentAuthority: String?,
        documentId: String?
    ): Result<Book?> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            // Matched in Kotlin rather than in SQL: a LIKE over the path would
            // treat '%' and '_' in a file name as wildcards, and the library is
            // the same handful of rows every other screen already reads whole.
            database.bookDao.getLibraryBooks()
                .map(bookMapper::toBook)
                .findForFile(
                    filePath = filePath,
                    fileName = fileName,
                    documentAuthority = documentAuthority,
                    documentId = documentId
                )
        }
    }

    override suspend fun findPreviews(): Result<List<Book>> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            database.bookDao.findPreviews().map(bookMapper::toBook)
        }
    }

    override suspend fun updatePosition(
        bookId: Int,
        scrollIndex: Int,
        scrollOffset: Int,
        progress: Float
    ): Result<Unit> = updateRow(bookId) {
        database.bookDao.updatePosition(bookId, scrollIndex, scrollOffset, progress)
    }

    override suspend fun updateTitle(bookId: Int, title: String): Result<Unit> =
        updateRow(bookId) { database.bookDao.updateTitle(bookId, title) }

    override suspend fun updateAuthor(bookId: Int, author: String): Result<Unit> =
        updateRow(bookId) { database.bookDao.updateAuthor(bookId, author) }

    override suspend fun updateDescription(bookId: Int, description: String?): Result<Unit> =
        updateRow(bookId) { database.bookDao.updateDescription(bookId, description) }

    override suspend fun updateCoverImage(bookId: Int, coverImage: Uri?): Result<Unit> =
        updateRow(bookId) { database.bookDao.updateImage(bookId, coverImage?.toString()) }

    override suspend fun updateCategories(
        bookIds: List<Int>,
        categories: List<Int>
    ): Result<Unit> = updateRow(bookIds.joinToString()) {
        database.bookDao.updateCategories(
            ids = bookIds,
            categories = CategoryConverter().fromCategoryList(categories)
        )
    }

    override suspend fun updateFilePath(bookId: Int, filePath: String): Result<Unit> =
        updateRow(bookId) { database.bookDao.updateFilePath(bookId, filePath) }

    override suspend fun updateLocation(book: Book): Result<Unit> = updateRow(book.id) {
        database.bookDao.updateLocation(
            id = book.id,
            filePath = book.filePath,
            inLibrary = book.inLibrary,
            previewUri = book.previewUri,
            documentAuthority = book.documentAuthority,
            documentId = book.documentId,
            originAuthority = book.originAuthority,
            originDocumentId = book.originDocumentId,
            originPath = book.originPath
        )
    }

    /** Runs one narrow update; no row changed means there was no such book. */
    private suspend fun updateRow(
        bookIds: Any,
        update: suspend () -> Int
    ): Result<Unit> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            if (update() == 0) throw NoSuchElementException("No book [$bookIds] to update.")
        }
    }

    override suspend fun deleteBookRecords(bookId: Int): Result<Uri?> = runCatchingCancellable {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val row = database.bookDao.findBookById(bookId)
                    ?: throw NoSuchElementException("No book [$bookId] to delete.")

                database.statisticsDao.anonymiseBookSessions(bookId = bookId)
                database.statisticsDao.deleteCoverage(bookId = bookId)
                database.statisticsDao.unlinkReadBook(bookId = bookId)

                if (database.bookDao.deleteBook(row) == 0) {
                    throw Exception("Could not delete book [$bookId] in database.")
                }

                row.image?.toUri()
            }
        }
    }

    override suspend fun getDefaultCover(book: Book): Result<CoverImage?> = runCatchingCancellable {
        return withContext(Dispatchers.IO) {
            runCatchingCancellable {
                val file = fileOf(book)
                try {
                    coverParser.parse(file)
                } finally {
                    file.releaseRawFile()
                }
            }
        }
    }
}