/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.repository

import android.app.Application
import androidx.compose.ui.text.AnnotatedString
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import ua.acclorite.book_story.data.cache.ParseCache
import ua.acclorite.book_story.data.local.room.BookDatabase
import ua.acclorite.book_story.data.model.file.CachedFile
import ua.acclorite.book_story.data.model.file.CachedFileCompat
import ua.acclorite.book_story.data.service.FileProvider
import ua.acclorite.book_story.data.storage.OwnedBookFiles
import ua.acclorite.book_story.domain.model.file.BookSource
import ua.acclorite.book_story.domain.model.library.Book
import ua.acclorite.book_story.domain.model.reader.ParsedText
import ua.acclorite.book_story.domain.model.reader.ReaderText
import java.io.File

/** A book's parse-cache entry follows its bytes between the original and the copy. */
@RunWith(RobolectricTestRunner::class)
class OwnedCopiesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var app: Application
    private lateinit var database: BookDatabase
    private lateinit var parseCache: ParseCache
    private lateinit var ownedBookFiles: OwnedBookFiles
    private lateinit var copies: OwnedCopies
    private lateinit var origin: File

    private val text = ParsedText(
        text = listOf(ReaderText.Text(AnnotatedString("Text"))),
        notes = emptyMap()
    )

    /** Every book is a plain file, found where its path says. */
    private val fileProvider = object : FileProvider {
        override suspend fun getFileFromBook(book: Book): Result<CachedFile> =
            Result.success(CachedFileCompat.fromFile(app, File(book.filePath)))

        override suspend fun getStorageFiles(): Result<List<CachedFile>> =
            Result.success(emptyList())

        override suspend fun getStorageSources(): Result<List<BookSource>> =
            Result.success(emptyList())
    }

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        database = Room.inMemoryDatabaseBuilder(app, BookDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        parseCache = ParseCache(app).also { it.clear() }
        ownedBookFiles = OwnedBookFiles(app).also { it.delete(BOOK_ID) }
        copies = OwnedCopies(
            app, BookFileResolver(database, fileProvider), ownedBookFiles, parseCache
        )
        origin = temp.newFile("book.fb2").apply {
            writeText("first")
            setLastModified(1_000_000L)
        }
    }

    @After
    fun tearDown() {
        parseCache.clear()
        ownedBookFiles.delete(BOOK_ID)
        database.close()
    }

    @Test
    fun storeMovesTheOriginalsEntryToTheCopy() = runBlocking {
        cache(origin)

        val path = copies.store(book(filePath = origin.absolutePath))

        assertNotNull(read(path, origin))
        assertNull(read(origin.absolutePath, origin))
    }

    @Test
    fun refreshDropsTheOldCopysEntryAndTakesTheOriginals() = runBlocking {
        val path = copies.store(book(filePath = origin.absolutePath))
        val oldCopy = File(path)
        val oldSize = oldCopy.length()
        val oldLastModified = oldCopy.lastModified()
        parseCache.write(path, oldSize, oldLastModified, text)

        origin.writeText("second, longer")
        origin.setLastModified(2_000_000L)
        cache(origin)

        val refreshed = copies.refresh(ownCopy(path))

        assertEquals(path, refreshed)
        assertEquals("second, longer", File(refreshed).readText())
        assertNull(parseCache.read(path, oldSize, oldLastModified))
        assertNotNull(read(refreshed, origin))
    }

    @Test
    fun aRefreshThatCannotReadTheOriginalKeepsTheCopyAndItsEntry() = runBlocking {
        val path = copies.store(book(filePath = origin.absolutePath))
        val copy = File(path)
        parseCache.write(path, copy.length(), copy.lastModified(), text)
        origin.delete()

        val failed = runCatching { copies.refresh(ownCopy(path)) }

        assertTrue(failed.isFailure)
        assertEquals("first", copy.readText())
        assertNotNull(parseCache.read(path, copy.length(), copy.lastModified()))
    }

    @Test
    fun releaseMovesTheEntryBackAndDeletesTheCopy() = runBlocking {
        val path = copies.store(book(filePath = origin.absolutePath))
        val copy = File(path)
        parseCache.write(path, copy.length(), copy.lastModified(), text)

        assertEquals(origin.absolutePath, copies.origin(ownCopy(path)))
        copies.release(ownCopy(path))

        assertFalse(copy.exists())
        assertNotNull(read(origin.absolutePath, origin))
    }

    private fun cache(file: File) =
        parseCache.write(file.absolutePath, file.length(), file.lastModified(), text)

    /** The entry under [key] for a file the size and date of [like]. */
    private fun read(key: String, like: File) =
        parseCache.read(key, like.length(), like.lastModified())

    private fun book(filePath: String) = Book.default.copy(id = BOOK_ID, filePath = filePath)

    private fun ownCopy(path: String) =
        book(filePath = path).copy(originPath = origin.absolutePath)

    private companion object {
        const val BOOK_ID = 4343
    }
}
