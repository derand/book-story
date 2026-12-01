/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.model.settings

import androidx.annotation.StringRes
import ua.acclorite.book_story.R

enum class ReaderTextAlignment(@StringRes val title: Int) {
    START(R.string.alignment_start),
    JUSTIFY(R.string.alignment_justify),
    CENTER(R.string.alignment_center),
    END(R.string.alignment_end)
}