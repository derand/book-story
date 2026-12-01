/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.model.settings

import androidx.annotation.StringRes
import ua.acclorite.book_story.R

enum class ReaderFontThickness(@StringRes val title: Int) {
    THIN(R.string.font_thickness_thin),
    EXTRA_LIGHT(R.string.font_thickness_extra_light),
    LIGHT(R.string.font_thickness_light),
    NORMAL(R.string.font_thickness_normal),
    MEDIUM(R.string.font_thickness_medium)
}