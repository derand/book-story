/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ua.acclorite.book_story.data.cache.ParseCache
import ua.acclorite.book_story.data.debug.DatabaseCopierImpl
import ua.acclorite.book_story.data.service.AppLanguageImpl
import ua.acclorite.book_story.data.service.CoverImageHandlerImpl
import ua.acclorite.book_story.data.service.FileProvider
import ua.acclorite.book_story.data.service.FileProviderImpl
import ua.acclorite.book_story.data.settings.SettingsManager
import ua.acclorite.book_story.domain.service.AppLanguage
import ua.acclorite.book_story.domain.service.CoverImageHandler
import ua.acclorite.book_story.domain.service.DatabaseCopier
import ua.acclorite.book_story.domain.service.ParseCacheStorage
import ua.acclorite.book_story.domain.service.StatisticsSettings
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ServiceModule {

    @Binds
    @Singleton
    abstract fun bindFileProvider(
        fileProviderImpl: FileProviderImpl
    ): FileProvider

    @Binds
    @Singleton
    abstract fun bindCoverImageHandler(
        coverImageHandlerImpl: CoverImageHandlerImpl
    ): CoverImageHandler

    @Binds
    abstract fun bindParseCacheStorage(parseCache: ParseCache): ParseCacheStorage

    @Binds
    abstract fun bindDatabaseCopier(databaseCopierImpl: DatabaseCopierImpl): DatabaseCopier

    @Binds
    abstract fun bindStatisticsSettings(settings: SettingsManager): StatisticsSettings

    @Binds
    abstract fun bindAppLanguage(appLanguageImpl: AppLanguageImpl): AppLanguage
}