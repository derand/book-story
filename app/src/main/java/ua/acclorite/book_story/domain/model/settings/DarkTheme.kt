/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.model.settings

import androidx.annotation.StringRes
import ua.acclorite.book_story.R

enum class DarkTheme(@StringRes val title: Int) {
    FOLLOW_SYSTEM(R.string.dark_theme_follow_system),
    OFF(R.string.dark_theme_light),
    ON(R.string.dark_theme_dark)
}
