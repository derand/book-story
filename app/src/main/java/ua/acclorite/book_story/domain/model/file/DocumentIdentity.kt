/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.model.file

/**
 * What a provider calls a document: its authority and the id it issued, either
 * null when the file is not behind a provider. See [File.documentId].
 */
data class DocumentIdentity(
    val authority: String?,
    val documentId: String?
)
