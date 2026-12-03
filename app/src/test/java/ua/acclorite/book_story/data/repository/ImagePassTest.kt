/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.repository

import android.app.Application
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.text.AnnotatedString
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import ua.acclorite.book_story.data.cache.ImageMemoryBudget
import ua.acclorite.book_story.data.cache.ParseCache
import ua.acclorite.book_story.data.cache.ReaderImageFiles
import ua.acclorite.book_story.data.model.file.CachedFile
import ua.acclorite.book_story.data.model.file.CachedFileBuilder
import ua.acclorite.book_story.data.parser.image.BookImageLoader
import ua.acclorite.book_story.domain.model.reader.BookImage
import ua.acclorite.book_story.domain.model.reader.ParsedText
import ua.acclorite.book_story.domain.model.reader.ReaderText
import java.io.File

/** Where [ImagePass] takes each image from, and where it puts what it read. */
@RunWith(RobolectricTestRunner::class)
class ImagePassTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var app: Application
    private lateinit var parseCache: ParseCache
    private lateinit var readerImageFiles: ReaderImageFiles
    private lateinit var pass: ImagePass
    private lateinit var book: CachedFile

    private val scanned = byteArrayOf(7, 7, 7, 7)

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        parseCache = ParseCache(app).also { it.clear() }
        readerImageFiles = ReaderImageFiles(app)
        readerImageFiles.drop(BOOK_ID)
        pass = ImagePass(parseCache, readerImageFiles, BookImageLoader())
        book = cachedFile(fb2("scan.jpg" to scanned))
    }

    @After
    fun tearDown() {
        parseCache.clear()
        readerImageFiles.drop(BOOK_ID)
    }

    @Test
    fun eachSourceIsAskedOnlyForWhatTheCheaperOnesLacked() {
        cacheEntry()
        parseCache.writeImageBlob(
            book.cacheKey, book.size, book.lastModified, "blob.jpg", byteArrayOf(1)
        )
        readerImageFiles.write(BOOK_ID, "session.jpg", byteArrayOf(2))

        val got = run(
            srcs = setOf("blob.jpg", "session.jpg", "parsed.jpg", "scan.jpg"),
            parsed = mapOf("parsed.jpg" to byteArrayOf(3), "blob.jpg" to byteArrayOf(9))
        )

        assertEquals(
            listOf("blob.jpg", "session.jpg", "parsed.jpg", "scan.jpg"),
            got.map { it.first }
        )
        assertArrayEquals(byteArrayOf(1), bytesOf(got[0].second))
        assertArrayEquals(byteArrayOf(2), bytesOf(got[1].second))
        assertArrayEquals(byteArrayOf(3), bytesOf(got[2].second))
        assertArrayEquals(scanned, bytesOf(got[3].second))
    }

    @Test
    fun withTheCacheOffNoBlobIsReadOrWritten() {
        cacheEntry()
        parseCache.writeImageBlob(
            book.cacheKey, book.size, book.lastModified, "blob.jpg", byteArrayOf(1)
        )

        val got = run(
            srcs = setOf("blob.jpg", "scan.jpg"),
            parsed = mapOf("blob.jpg" to byteArrayOf(9)),
            capMb = 0
        ).toMap()

        assertArrayEquals(byteArrayOf(9), bytesOf(got.getValue("blob.jpg")))
        assertTrue(got.getValue("scan.jpg") is BookImage.Ready.InMemory)
        assertTrue(
            parseCache.imageBlobFiles(
                book.cacheKey, book.size, book.lastModified, setOf("scan.jpg")
            ).isEmpty()
        )
    }

    @Test
    fun withACacheEntryReadBytesBecomeBlobsTheNextPassFinds() {
        cacheEntry()

        val first = run(
            srcs = setOf("parsed.jpg", "scan.jpg"),
            parsed = mapOf("parsed.jpg" to byteArrayOf(3))
        )
        assertTrue(first.all { it.second is BookImage.Ready.InFile })

        readerImageFiles.drop(BOOK_ID)
        val second = run(srcs = setOf("parsed.jpg", "scan.jpg"))

        assertEquals(setOf("parsed.jpg", "scan.jpg"), second.map { it.first }.toSet())
        assertArrayEquals(scanned, bytesOf(second.first { it.first == "scan.jpg" }.second))
        assertTrue(readerImageFiles.existing(BOOK_ID, setOf("parsed.jpg", "scan.jpg")).isEmpty())
    }

    @Test
    fun withoutACacheEntryMemoryIsUsedWhileTheBudgetLastsThenSessionFiles() {
        val got = run(
            srcs = setOf("a.jpg", "b.jpg"),
            parsed = mapOf("a.jpg" to ByteArray(6), "b.jpg" to ByteArray(6)),
            budget = ImageMemoryBudget(maxBytes = 10)
        ).toMap()

        assertTrue(got.getValue("a.jpg") is BookImage.Ready.InMemory)
        assertTrue(got.getValue("b.jpg") is BookImage.Ready.InFile)
        assertEquals(setOf("b.jpg"), readerImageFiles.existing(BOOK_ID, setOf("a.jpg", "b.jpg")).keys)
    }

    @Test
    fun anInactivePassPublishesAndWritesNothing() {
        cacheEntry()

        val got = run(
            srcs = setOf("parsed.jpg", "scan.jpg"),
            parsed = mapOf("parsed.jpg" to byteArrayOf(3)),
            isActive = false,
            budget = ImageMemoryBudget(maxBytes = 0)
        )

        assertTrue(got.isEmpty())
        assertTrue(
            parseCache.imageBlobFiles(
                book.cacheKey, book.size, book.lastModified, setOf("parsed.jpg", "scan.jpg")
            ).isEmpty()
        )
        assertTrue(readerImageFiles.existing(BOOK_ID, setOf("parsed.jpg", "scan.jpg")).isEmpty())
    }

    private fun run(
        srcs: Set<String>,
        parsed: Map<String, ByteArray> = emptyMap(),
        capMb: Int = 100,
        isActive: Boolean = true,
        budget: ImageMemoryBudget = ImageMemoryBudget()
    ): List<Pair<String, BookImage.Ready>> {
        val got = mutableListOf<Pair<String, BookImage.Ready>>()
        pass.run(
            bookId = BOOK_ID,
            file = book,
            srcs = srcs,
            parsed = parsed,
            capMb = capMb,
            startedAt = 0L,
            isActive = { isActive },
            onImage = { src, image -> got.add(src to image) },
            budget = budget
        )
        return got
    }

    private fun bytesOf(image: BookImage.Ready): ByteArray = when (image) {
        is BookImage.Ready.InFile -> image.file.readBytes()
        is BookImage.Ready.InMemory -> image.bytes
    }

    /** The text entry a blob needs to live in. */
    private fun cacheEntry() = parseCache.write(
        book.cacheKey, book.size, book.lastModified,
        ParsedText(text = listOf(ReaderText.Text(AnnotatedString("Text"))), notes = emptyMap())
    )

    private fun cachedFile(file: File) = CachedFile(
        context = app,
        uri = Uri.fromFile(file),
        builder = CachedFileBuilder(
            name = file.name,
            path = file.path,
            size = file.length(),
            lastModified = file.lastModified(),
            isDirectory = false
        )
    )

    private fun fb2(vararg binaries: Pair<String, ByteArray>): File =
        temp.newFile("book.fb2").apply {
            writeText(
                """<?xml version="1.0" encoding="UTF-8"?>
                <FictionBook>
                    <body><section><p>Text</p></section></body>
                    ${binaries.joinToString("\n") { (id, bytes) ->
                    """<binary id="$id" content-type="image/jpeg">""" +
                        Base64.encodeToString(bytes, Base64.NO_WRAP) + "</binary>"
                }}
                </FictionBook>
                """.trimIndent()
            )
        }

    private companion object {
        const val BOOK_ID = 4242
    }
}
