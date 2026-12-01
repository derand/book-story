/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.use_case.book

import ua.acclorite.book_story.core.helpers.mapCatchingCancellable
import ua.acclorite.book_story.core.log.logE
import ua.acclorite.book_story.core.log.logI
import ua.acclorite.book_story.core.log.messageForLog
import ua.acclorite.book_story.domain.model.library.Book
import ua.acclorite.book_story.domain.model.reader.ParsedText
import ua.acclorite.book_story.domain.model.reader.ReaderText
import ua.acclorite.book_story.domain.repository.BookRepository
import javax.inject.Inject

private const val TAG = "GetText"

class GetTextUseCase @Inject constructor(
    private val bookRepository: BookRepository
) {

    suspend operator fun invoke(bookId: Int): ParsedText {
        logI(TAG, "Getting text from: [$bookId].")
        if (bookId == Book.NO_ID) return ParsedText.EMPTY

        bookRepository.getText(bookId).mapCatchingCancellable { parsedText ->
            if (
                parsedText.text.filterIsInstance<ReaderText.Text>().isEmpty() ||
                parsedText.text.filterIsInstance<ReaderText.Chapter>().isEmpty()
            ) {
                throw Exception("ReaderText is empty.")
            }

            parsedText
        }.fold(
            onSuccess = {
                logI(TAG, "Successfully loaded text from [$bookId] with markdown.")
                return it
            },
            onFailure = {
                logE(TAG, "Could not load text with exception: ${it.messageForLog()}")
                return ParsedText.EMPTY
            }
        )
    }
}