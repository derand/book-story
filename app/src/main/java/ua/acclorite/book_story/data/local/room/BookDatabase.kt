/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.local.room

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteColumn
import androidx.room.DeleteTable
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import ua.acclorite.book_story.data.local.dto.BookEntity
import ua.acclorite.book_story.data.local.dto.CategoryEntity
import ua.acclorite.book_story.data.local.dto.ColorPresetEntity
import ua.acclorite.book_story.data.local.dto.ReadBookEntity
import ua.acclorite.book_story.data.local.dto.ReadingCoverageEntity
import ua.acclorite.book_story.data.local.dto.ReadingSessionEntity
import ua.acclorite.book_story.domain.model.reader.ColorPreset
import ua.acclorite.book_story.domain.model.reader.ColorPresetType

/**
 * The schema version this build writes and the newest one it can open. A
 * restore compares a backup's against it: an older database is migrated by
 * Room, a newer one would make the app fail on its first start.
 */
const val DATABASE_VERSION = 25

@Database(
    entities = [
        BookEntity::class,
        ColorPresetEntity::class,
        CategoryEntity::class,
        ReadingSessionEntity::class,
        ReadBookEntity::class,
        ReadingCoverageEntity::class
    ],
    version = DATABASE_VERSION,
    autoMigrations = [
        AutoMigration(1, 2),
        AutoMigration(2, 3),
        AutoMigration(3, 4, spec = DatabaseHelper.AUTO_MIGRATION_3_4::class),
        AutoMigration(4, 5),
        AutoMigration(5, 6),
        AutoMigration(6, 7),
        AutoMigration(7, 8, spec = DatabaseHelper.AUTO_MIGRATION_7_8::class),
        AutoMigration(8, 9, spec = DatabaseHelper.AUTO_MIGRATION_8_9::class),
        AutoMigration(9, 10, spec = DatabaseHelper.AUTO_MIGRATION_9_10::class),
        AutoMigration(10, 11),
        AutoMigration(11, 12),
        AutoMigration(12, 13),
        AutoMigration(13, 14),
        AutoMigration(14, 15),
        // Never runs: MANUAL_MIGRATION_15_16 takes precedence. It stays because
        // Room checks the declared chain against the exported schemas.
        AutoMigration(15, 16, spec = DatabaseHelper.AUTO_MIGRATION_15_16::class),
        AutoMigration(16, 17), // ColorPresetEntity.type (default CUSTOM)
        AutoMigration(17, 18), // reading statistics: sessions, read books, coverage
        AutoMigration(18, 19), // ReadingSessionEntity.overlayMs (default 0)
        AutoMigration(19, 20), // ReadingCoverageEntity.wordsBeforeBookmark (nullable)
        AutoMigration(20, 21), // ReadBookEntity.bookId is unique (one record per book)
        AutoMigration(21, 22), // BookEntity.inLibrary (default 1: every existing book)
        AutoMigration(22, 23), // BookEntity.documentAuthority/documentId (both null)
        AutoMigration(23, 24), // BookEntity.origin* (all null: no book is a copy yet)
        AutoMigration(24, 25, spec = DatabaseHelper.AUTO_MIGRATION_24_25::class), // HistoryEntity gone
    ],
    exportSchema = true
)
abstract class BookDatabase : RoomDatabase() {
    abstract val bookDao: BookDao
    abstract val colorPresetDao: ColorPresetDao
    abstract val categoryDao: CategoryDao
    abstract val statisticsDao: StatisticsDao
}

@Suppress("ClassName")
object DatabaseHelper {

    /**
     * Makes sure the default category (id -1) exists, every time the database
     * is opened. Room runs this on the thread that opens it — the first
     * query's, which is never Main — after any migrations, so the open and the
     * migrations no longer happen during the first frame.
     */
    val DEFAULT_CATEGORY_CALLBACK = object : RoomDatabase.Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) {
            db.execSQL(
                "INSERT OR IGNORE INTO CategoryEntity " +
                        "(id, title, `order`, sortOrder, sortOrderDescending) " +
                        "VALUES (-1, '', -1, 'LAST_READ', 1)"
            )
        }
    }

    /**
     * Makes sure the two built-in presets exist, every time the database is
     * opened (same thread and timing as [DEFAULT_CATEGORY_CALLBACK]). Light is
     * added before Dark, so the chips read Light → Dark like the Appearance
     * "Mode" control. On a fresh install Dark is selected: a built-in means
     * "follow the app's theme". A deleted built-in comes back with its factory
     * colours; one that exists is never touched.
     */
    val BUILT_IN_COLOR_PRESETS_CALLBACK = object : RoomDatabase.Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) {
            db.beginTransaction()
            try {
                val wasEmpty = db.query("SELECT COUNT(*) FROM ColorPresetEntity").use {
                    it.moveToFirst() && it.getInt(0) == 0
                }
                insertBuiltIn(db, ColorPreset.builtInLight)
                insertBuiltIn(db, ColorPreset.builtInDark)
                if (wasEmpty) {
                    db.execSQL(
                        "UPDATE ColorPresetEntity SET isSelected = (type = ?)",
                        arrayOf(ColorPresetType.DARK.name)
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }

        /** Adds [preset] after the last one unless a preset of its type exists. */
        private fun insertBuiltIn(db: SupportSQLiteDatabase, preset: ColorPreset) {
            db.execSQL(
                "INSERT INTO ColorPresetEntity " +
                        "(name, backgroundColor, fontColor, isSelected, `order`, type) " +
                        "SELECT '', ?, ?, 0, (SELECT COALESCE(MAX(`order`) + 1, 0) FROM ColorPresetEntity), ? " +
                        "WHERE NOT EXISTS (SELECT 1 FROM ColorPresetEntity WHERE type = ?)",
                arrayOf(
                    preset.backgroundColor.value.toLong(),
                    preset.fontColor.value.toLong(),
                    preset.type.name,
                    preset.type.name
                )
            )
        }
    }

    /**
     * The hand-written migrations, in the order Room needs them. Where one
     * shares its versions with an auto-migration, this one wins. The app and
     * the migration test both open the database with this list.
     */
    val MANUAL_MIGRATIONS: Array<Migration>
        get() = arrayOf(
            MANUAL_MIGRATION_2_3, // creates LanguageHistoryEntity table(if does not exist)
            MANUAL_MIGRATION_4_5, // creates ColorPresetEntity table(if does not exist)
            MANUAL_MIGRATION_5_6, // creates FavoriteDirectoryEntity table(if does not exist)
            MANUAL_MIGRATION_13_14, // remove nullability from ColorPresetEntity
            MANUAL_MIGRATION_14_15, // remove author nullability from BookEntity
            MANUAL_MIGRATION_15_16, // merge CategoryEntity and CategorySortEntity
        )

    val MANUAL_MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `LanguageHistoryEntity` (" +
                        "`languageCode` TEXT NOT NULL," +
                        " `order` INTEGER NOT NULL," +
                        " PRIMARY KEY(`languageCode`)" +
                        ")"
            )
        }
    }

    @DeleteColumn("BookEntity", "enableTranslator")
    @DeleteColumn("BookEntity", "translateFrom")
    @DeleteColumn("BookEntity", "translateTo")
    @DeleteColumn("BookEntity", "doubleClickTranslation")
    @DeleteColumn("BookEntity", "translateWhenOpen")
    @DeleteTable("LanguageHistoryEntity")
    class AUTO_MIGRATION_3_4 : AutoMigrationSpec

    val MANUAL_MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `ColorPresetEntity` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "`name` TEXT, " +
                        "`backgroundColor` INTEGER NOT NULL, " +
                        "`fontColor` INTEGER NOT NULL, " +
                        "`isSelected` INTEGER NOT NULL, " +
                        "`order` INTEGER NOT NULL" +
                        ")"
            )
        }
    }

    val MANUAL_MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `FavoriteDirectoryEntity` (" +
                        "`path` TEXT NOT NULL, " +
                        "PRIMARY KEY(`path`)" +
                        ")"
            )
        }
    }

    @DeleteColumn("BookEntity", "textPath")
    @DeleteColumn("BookEntity", "chapters")
    class AUTO_MIGRATION_7_8 : AutoMigrationSpec

    @DeleteTable("FavoriteDirectoryEntity")
    class AUTO_MIGRATION_8_9 : AutoMigrationSpec

    @DeleteColumn("BookEntity", "category")
    class AUTO_MIGRATION_9_10 : AutoMigrationSpec

    val MANUAL_MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL(
                """
                    CREATE TABLE IF NOT EXISTS ColorPresetEntity_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        name TEXT NOT NULL,
                        backgroundColor INTEGER NOT NULL,
                        fontColor INTEGER NOT NULL,
                        isSelected INTEGER NOT NULL,
                        `order` INTEGER NOT NULL
                    )
                """
            )
            database.execSQL(
                """
                    INSERT INTO ColorPresetEntity_new (id, name, backgroundColor, fontColor, isSelected, `order`)
                    SELECT 
                        id,
                        COALESCE(name, ''),
                        backgroundColor,
                        fontColor,
                        isSelected,
                        `order`
                    FROM ColorPresetEntity
                """
            )
            database.execSQL("DROP TABLE ColorPresetEntity")
            database.execSQL("ALTER TABLE ColorPresetEntity_new RENAME TO ColorPresetEntity")
        }
    }

    val MANUAL_MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL(
                """
                    CREATE TABLE BookEntity_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        author TEXT NOT NULL,
                        description TEXT,
                        filePath TEXT NOT NULL,
                        scrollIndex INTEGER NOT NULL,
                        scrollOffset INTEGER NOT NULL,
                        progress REAL NOT NULL,
                        image TEXT,
                        categories TEXT NOT NULL DEFAULT '[]'
                    )
                """
            )
            database.execSQL(
                """
                    INSERT INTO BookEntity_new (id, title, author, description, filePath, scrollIndex, scrollOffset, progress, image, categories)
                    SELECT id, title, COALESCE(author, ''), description, filePath, scrollIndex, scrollOffset, progress, image, categories
                    FROM BookEntity
                """
            )
            database.execSQL("DROP TABLE BookEntity")
            database.execSQL("ALTER TABLE BookEntity_new RENAME TO BookEntity")
        }
    }

    @DeleteTable("CategorySortEntity")
    class AUTO_MIGRATION_15_16 : AutoMigrationSpec

    /**
     * History is read from the reading sessions now; the table of book opens
     * goes, with nothing carried over (a book opened only before statistics
     * existed has no "last read").
     */
    @DeleteTable("HistoryEntity")
    class AUTO_MIGRATION_24_25 : AutoMigrationSpec

    val MANUAL_MIGRATION_15_16 = object : Migration(15, 16) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL(
                """
                    CREATE TABLE IF NOT EXISTS CategoryEntity_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        `order` INTEGER NOT NULL,
                        sortOrder TEXT NOT NULL DEFAULT 'LAST_READ',
                        sortOrderDescending INTEGER NOT NULL DEFAULT 1
                    )
                """
            )
            database.execSQL(
                """
                    INSERT INTO CategoryEntity_new (id, title, `order`, sortOrder, sortOrderDescending)
                    SELECT 
                        c.id,
                        c.title,
                        c.`order`,
                        COALESCE(cs.sortOrder, 'LAST_READ'),
                        COALESCE(cs.sortOrderDescending, 1)
                    FROM CategoryEntity c
                    LEFT JOIN CategorySortEntity cs
                        ON c.id = cs.categoryId
                """
            )
            database.execSQL(
                """
                    INSERT INTO CategoryEntity_new (id, title, `order`, sortOrder, sortOrderDescending)
                    SELECT 
                        -1,
                        '',
                        -1,
                        COALESCE(cs.sortOrder, 'LAST_READ'),
                        COALESCE(cs.sortOrderDescending, 1)
                    FROM CategorySortEntity cs
                    WHERE cs.categoryId = -1
                      AND NOT EXISTS (
                        SELECT 1 FROM CategoryEntity WHERE id = -1
                      )
                """
            )
            database.execSQL("DROP TABLE CategoryEntity")
            database.execSQL("DROP TABLE CategorySortEntity")
            database.execSQL("ALTER TABLE CategoryEntity_new RENAME TO CategoryEntity")
        }
    }
}