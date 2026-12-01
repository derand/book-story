/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.service

import ua.acclorite.book_story.core.language.Language

/** The app's own language, which may differ from the system's. */
interface AppLanguage {

    /** Switches the app to [language] at once and keeps it for later starts. */
    fun apply(language: Language)
}
