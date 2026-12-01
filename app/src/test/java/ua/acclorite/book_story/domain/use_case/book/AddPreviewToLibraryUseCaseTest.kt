/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.use_case.book

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ua.acclorite.book_story.core.CoverImage
import ua.acclorite.book_story.domain.model.file.BookSource
import ua.acclorite.book_story.domain.model.file.DocumentIdentity
import ua.acclorite.book_story.domain.model.file.File
import ua.acclorite.book_story.domain.model.library.Book
import ua.acclorite.book_story.domain.repository.FileSystemRepository

/**
 * Keeping a previewed book. The point of the use case is that a book is never
 * added in a state where it could not be opened again: the grant that reaches
 * its file has to exist *before* the row is promoted, because the grant the file
 * manager handed over dies with the task.
 */
@RunWith(RobolectricTestRunner::class)
class AddPreviewToLibraryUseCaseTest {

    private val preview = Book.default.copy(
        id = 7,
        filePath = "/storage/emulated/0/Download/Solaris.fb2",
        inLibrary = false,
        previewUri = "content://provider/document/7"
    )

    private class FakeFiles(private val reachable: Boolean) : FileSystemRepository {
        override suspend fun findBookDocument(book: Book): Result<DocumentIdentity> =
            if (reachable) {
                Result.success(DocumentIdentity(authority = "test", documentId = "book"))
            } else {
                Result.failure(NoSuchElementException("No grant reaches it."))
            }

        override suspend fun getStorageSources(): Result<List<BookSource>> = Result.success(emptyList())
        override suspend fun listBookFiles(): Result<List<File>> = error("not asked")
        override suspend fun getBookFromFile(file: File): Result<Pair<Book, CoverImage?>> =
            error("not asked")
        override suspend fun getFileFromUri(uri: String): Result<File> = error("not asked")
    }

    @Test
    fun `a reachable book is added`() = runBlocking {
        val repository = FakeBookRepository(previews = listOf(preview))
        val useCase = AddPreviewToLibraryUseCase(repository, FakeFiles(reachable = true))

        val result = useCase(preview)

        assertTrue(result is AddPreviewToLibraryUseCase.Result.Added)
        assertEquals(true, repository.updated?.inLibrary)
        assertEquals(7, repository.updated?.id)
        // What was written comes back, so the reader can adopt it: it opens the
        // book's file from its own copy, which has to name where the book is now.
        assertEquals(repository.updated, (result as AddPreviewToLibraryUseCase.Result.Added).book)
        assertNull(result.book.previewUri)
    }

    @Test
    fun `an unreachable book asks for its folder and is not added`() = runBlocking {
        val repository = FakeBookRepository(previews = listOf(preview))
        val useCase = AddPreviewToLibraryUseCase(repository, FakeFiles(reachable = false))

        val result = useCase(preview)

        assertEquals(
            AddPreviewToLibraryUseCase.Result.NeedsGrant("/storage/emulated/0/Download"),
            result
        )
        // Nothing was written: a row promoted here could never be opened again.
        assertNull(repository.updated)
    }

    @Test
    fun `a book with no path is kept by keeping its file`() = runBlocking {
        val repository = FakeBookRepository(
            previews = listOf(preview.copy(filePath = "")),
            storedPath = "/data/books/7/Solaris.fb2"
        )
        val useCase = AddPreviewToLibraryUseCase(repository, FakeFiles(reachable = true))

        val result = useCase(preview.copy(filePath = ""))

        assertTrue(result is AddPreviewToLibraryUseCase.Result.Added)
        assertEquals(repository.updated, (result as AddPreviewToLibraryUseCase.Result.Added).book)
        // The copy becomes the book's location, and the transient URI goes.
        assertEquals("/data/books/7/Solaris.fb2", repository.updated?.filePath)
        assertEquals(true, repository.updated?.inLibrary)
        assertNull(repository.updated?.previewUri)
        // No grant was asked for: nothing about the copy needs one.
        assertEquals(7, repository.storedFor?.id)
    }

    @Test
    fun `a book whose file cannot be stored is not added`() = runBlocking {
        val repository = FakeBookRepository(previews = listOf(preview.copy(filePath = "")), storedPath = null)
        val useCase = AddPreviewToLibraryUseCase(repository, FakeFiles(reachable = true))

        val result = useCase(preview.copy(filePath = ""))

        assertEquals(AddPreviewToLibraryUseCase.Result.Failed, result)
        assertNull(repository.updated)
    }

    @Test
    fun `a file at the storage root still names a folder`() = runBlocking {
        val repository = FakeBookRepository(previews = listOf(preview.copy(filePath = "/Solaris.fb2")))
        val useCase = AddPreviewToLibraryUseCase(repository, FakeFiles(reachable = false))

        val result = useCase(preview)

        assertTrue(result is AddPreviewToLibraryUseCase.Result.NeedsGrant)
        // No folder above it that can be named, so the picker opens wherever it
        // likes rather than being sent to "".
        assertNull((result as AddPreviewToLibraryUseCase.Result.NeedsGrant).folder)
    }

    @Test
    fun `a second Keep with the same stale preview does not copy the file again`() = runBlocking {
        val stale = preview.copy(filePath = "")
        val repository = FakeBookRepository(
            previews = listOf(stale),
            storedPath = "/data/books/7/Solaris.fb2"
        )
        val useCase = AddPreviewToLibraryUseCase(repository, FakeFiles(reachable = true))

        useCase(stale)
        val second = useCase(stale)

        // Storing again would replace the copy the row already points at, and a
        // failure halfway would leave the kept book with no file at all.
        assertEquals(listOf("store", "update"), repository.copyCalls)
        assertTrue(second is AddPreviewToLibraryUseCase.Result.Added)
        assertEquals(
            "/data/books/7/Solaris.fb2",
            (second as AddPreviewToLibraryUseCase.Result.Added).book.filePath
        )
    }

    @Test
    fun `a preview that is gone is not added`() = runBlocking {
        val repository = FakeBookRepository(storedPath = "/data/books/7/Solaris.fb2")
        val useCase = AddPreviewToLibraryUseCase(repository, FakeFiles(reachable = true))

        val result = useCase(preview.copy(filePath = ""))

        assertEquals(AddPreviewToLibraryUseCase.Result.Failed, result)
        assertTrue(repository.copyCalls.isEmpty())
    }
}
