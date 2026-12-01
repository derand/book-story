/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.service

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import ua.acclorite.book_story.core.language.Language
import ua.acclorite.book_story.data.settings.SettingsManager
import ua.acclorite.book_story.domain.service.AppLanguage
import javax.inject.Inject

class AppLanguageImpl @Inject constructor(
    private val settings: SettingsManager
) : AppLanguage {

    override fun apply(language: Language) {
        val appLocale = LocaleListCompat.forLanguageTags(language.locale.toLanguageTag())
        AppCompatDelegate.setApplicationLocales(appLocale)
        settings.language.update(language)
    }
}
