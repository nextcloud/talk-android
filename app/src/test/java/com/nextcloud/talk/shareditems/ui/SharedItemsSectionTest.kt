/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.shareditems.ui

import com.nextcloud.talk.shareditems.model.SharedItemType
import com.nextcloud.talk.shareditems.model.SharedOtherItem
import com.nextcloud.talk.shareditems.model.SharedPinnedItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

class SharedItemsSectionTest {

    private val zone: ZoneId = ZoneOffset.UTC

    private fun item(id: String, dateTime: LocalDateTime) =
        SharedOtherItem(id, "item $id", "actor", "Actor", "", dateTime.toEpochSecond(ZoneOffset.UTC), id.toLong())

    @Test
    fun `consecutive items of a month form one section`() {
        val items = listOf(
            item("4", LocalDateTime.of(2026, 5, 31, 23, 59)),
            item("3", LocalDateTime.of(2026, 5, 1, 0, 0)),
            item("2", LocalDateTime.of(2026, 4, 30, 23, 59)),
            item("1", LocalDateTime.of(2025, 4, 15, 12, 0))
        )

        val sections = sectionsByMonth(items, SharedItemType.OTHER, zone)

        assertEquals(
            listOf(
                SharedItemsSection(YearMonth.of(2026, 5), items.subList(0, 2)),
                SharedItemsSection(YearMonth.of(2026, 4), items.subList(2, 3)),
                SharedItemsSection(YearMonth.of(2025, 4), items.subList(3, 4))
            ),
            sections
        )
    }

    @Test
    fun `a month in several runs gets a section and a header key for each`() {
        val items = listOf(
            item("3", LocalDateTime.of(2026, 5, 2, 12, 0)),
            item("2", LocalDateTime.of(2026, 4, 30, 12, 0)),
            item("1", LocalDateTime.of(2026, 5, 1, 12, 0))
        )

        val sections = sectionsByMonth(items, SharedItemType.OTHER, zone)

        assertEquals(
            listOf(YearMonth.of(2026, 5), YearMonth.of(2026, 4), YearMonth.of(2026, 5)),
            sections.map { it.month }
        )
        assertEquals(sections.size, sections.map { it.headerKey }.toSet().size)
    }

    @Test
    fun `month follows the time zone`() {
        val items = listOf(item("1", LocalDateTime.of(2026, 4, 30, 23, 30)))

        val sections = sectionsByMonth(items, SharedItemType.OTHER, ZoneOffset.ofHours(1))

        assertEquals(YearMonth.of(2026, 5), sections.single().month)
    }

    @Test
    fun `pinned messages are not grouped by month`() {
        val items = listOf(
            SharedPinnedItem("2", "second", "actor", "Actor", "", 0L, 2L),
            SharedPinnedItem("1", "first", "actor", "Actor", "", 1_000_000_000L, 1L)
        )

        val sections = sectionsByMonth(items, SharedItemType.PINNED, zone)

        assertEquals(listOf(SharedItemsSection(null, items)), sections)
    }

    @Test
    fun `no items give no sections`() {
        assertEquals(emptyList<SharedItemsSection>(), sectionsByMonth(emptyList(), SharedItemType.MEDIA, zone))
    }
}
