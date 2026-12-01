/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.common.helpers

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import ua.acclorite.book_story.domain.model.settings.DarkTheme
import ua.acclorite.book_story.domain.model.settings.HorizontalAlignment
import ua.acclorite.book_story.domain.model.settings.ReaderFontThickness
import ua.acclorite.book_story.domain.model.settings.ReaderTextAlignment
import ua.acclorite.book_story.ui.theme.systemInDarkTheme

// Compose values for the setting enums in domain/model/settings, which stay free of Compose.

@Composable
fun DarkTheme.isDark(): Boolean {
    return when (this) {
        // Not isSystemInDarkTheme: its LocalConfiguration goes stale — see #50.
        DarkTheme.FOLLOW_SYSTEM -> systemInDarkTheme()
        DarkTheme.ON -> true
        DarkTheme.OFF -> false
    }
}

val ReaderFontThickness.thickness: FontWeight
    get() = when (this) {
        ReaderFontThickness.THIN -> FontWeight.Thin
        ReaderFontThickness.EXTRA_LIGHT -> FontWeight.ExtraLight
        ReaderFontThickness.LIGHT -> FontWeight.Light
        ReaderFontThickness.NORMAL -> FontWeight.Normal
        ReaderFontThickness.MEDIUM -> FontWeight.Medium
    }

val ReaderTextAlignment.textAlignment: TextAlign
    get() = when (this) {
        ReaderTextAlignment.START -> TextAlign.Start
        ReaderTextAlignment.JUSTIFY -> TextAlign.Justify
        ReaderTextAlignment.CENTER -> TextAlign.Center
        ReaderTextAlignment.END -> TextAlign.End
    }

val HorizontalAlignment.alignment: Alignment
    get() = when (this) {
        HorizontalAlignment.START -> Alignment.CenterStart
        HorizontalAlignment.CENTER -> Alignment.Center
        HorizontalAlignment.END -> Alignment.CenterEnd
    }
