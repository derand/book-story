/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.mapper.category

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.acclorite.book_story.data.local.dto.CategoryEntity
import ua.acclorite.book_story.domain.model.library.Category
import ua.acclorite.book_story.domain.model.settings.LibrarySortOrder

class CategoryMapperImplTest {

    private val mapper = CategoryMapperImpl()

    @Test
    fun `every sort order is stored by name and read back`() {
        LibrarySortOrder.entries.forEach { sortOrder ->
            val category = Category(
                id = 3, title = "Shelf", order = 1,
                sortOrder = sortOrder, sortOrderDescending = false
            )
            val entity = mapper.toCategoryEntity(category)

            assertEquals(sortOrder.name, entity.sortOrder)
            assertEquals(category, mapper.toCategory(entity))
        }
    }

    @Test
    fun `an unknown stored name reads back as LAST_READ`() {
        val entity = CategoryEntity(
            id = 3, title = "Shelf", order = 1,
            sortOrder = "NO_SUCH_ORDER", sortOrderDescending = true
        )

        assertEquals(LibrarySortOrder.LAST_READ, mapper.toCategory(entity).sortOrder)
    }
}
