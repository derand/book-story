/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.local.dto

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * [sortOrder] is a `LibrarySortOrder` name, converted by the category mapper, so
 * the table does not depend on a type from another layer. An unknown name reads
 * back as `LAST_READ`, the column default.
 */
@Entity
data class CategoryEntity(
    @PrimaryKey(true) val id: Int = 0,
    val title: String,
    val order: Int,
    @ColumnInfo(defaultValue = "LAST_READ") val sortOrder: String,
    @ColumnInfo(defaultValue = "1") val sortOrderDescending: Boolean
)