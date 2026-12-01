/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.domain.service

/** The setting the statistics use cases ask before they write anything. */
interface StatisticsSettings {

    /**
     * Whether new sessions and coverage are recorded now. Off stops the writes
     * only; what is already recorded stays.
     */
    val isCollectingStatistics: Boolean
}
