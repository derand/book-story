/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.common.helpers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ua.acclorite.book_story.data.settings.SettingsManager
import ua.acclorite.book_story.data.settings.model.Setting
import ua.acclorite.book_story.domain.model.settings.ReaderHorizontalGesture
import ua.acclorite.book_story.domain.model.settings.ReaderTapPaging
import ua.acclorite.book_story.domain.model.settings.ReaderVolumePaging
import ua.acclorite.book_story.ui.reader.data.ReaderData
import ua.acclorite.book_story.ui.reader.model.FontWithName

val LocalSettings = staticCompositionLocalOf<SettingsManager> {
    error("No settings provided")
}

@Composable
fun ProvideSettings(settings: SettingsManager, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSettings provides settings) {
        content()
    }
}

/** The setting's value in a composable, which recomposes when it changes. */
val <T> Setting<T, *>.value: T
    @Composable get() = flow.collectAsStateWithLifecycle().value

/** The reader font the stored [SettingsManager.fontId] names. */
val SettingsManager.readerFont: FontWithName
    @Composable get() = ReaderData.font(fontId.value)

/**
 * Whether anything can turn a page. The step and the animation belong to the
 * turn itself rather than to the trigger that asked for it, so any one of
 * the three being on is enough for their settings to matter — and the third
 * is not a gesture at all, which is exactly why it is easy to forget here.
 */
val SettingsManager.pageTurnEnabled: Boolean
    @Composable get() = horizontalGesture.value != ReaderHorizontalGesture.OFF ||
            tapPaging.value != ReaderTapPaging.OFF ||
            volumePaging.value != ReaderVolumePaging.OFF
