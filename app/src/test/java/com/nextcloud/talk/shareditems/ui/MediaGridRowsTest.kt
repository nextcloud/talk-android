/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.shareditems.ui

import com.nextcloud.talk.shareditems.model.SharedFileItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun media(id: Int, width: Int? = null, height: Int? = null) =
    SharedFileItem(
        id = "$id",
        name = "$id.jpg",
        actorId = "alice",
        actorName = "Alice",
        dateTime = "",
        fileSize = 1L,
        path = "",
        link = "",
        mimeType = "image/jpeg",
        previewLink = "",
        messageId = id.toLong(),
        referenceId = null,
        timestamp = 0L,
        width = width,
        height = height
    )

private fun square(id: Int) = media(id, 100, 100)
private fun landscape(id: Int) = media(id, 200, 100)
private fun portrait(id: Int) = media(id, 100, 200)

private fun List<MediaGridRow>.ids() = map { row -> row.items.map { it.id.toInt() } }

class MediaGridRowsTest {

    @Test
    fun `phones target three square cells per row`() {
        listOf(360f, 393f, 412f, 448f).forEach { width ->
            assertEquals("width $width", 3f, targetRowAspectRatio(width, minCellSize = 120f, minColumns = 3))
        }
    }

    @Test
    fun `narrow screens still target three square cells per row`() {
        assertEquals(3f, targetRowAspectRatio(300f, minCellSize = 120f, minColumns = 3))
    }

    @Test
    fun `wider screens target more cells per row`() {
        assertEquals(5f, targetRowAspectRatio(600f, minCellSize = 120f, minColumns = 3))
        assertEquals(10f, targetRowAspectRatio(1280f, minCellSize = 120f, minColumns = 3))
    }

    @Test
    fun `squares form rows like a grid`() {
        val rows = justifiedRows((1..7).map(::square), targetAspectRatio = 3f)

        assertEquals(listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7)), rows.ids())
        assertEquals(listOf(true, true, false), rows.map { it.fillsWidth })
    }

    @Test
    fun `media keeps its aspect ratio`() {
        val rows = justifiedRows(listOf(landscape(1), square(2), portrait(3)), targetAspectRatio = 3.5f)

        assertEquals(listOf(2f, 1f, 0.5f), rows.single().aspectRatios)
        assertEquals(3.5f, rows.single().aspectRatio)
    }

    @Test
    fun `a wide item starts the next row when it would shrink the row more than leaving it out stretches it`() {
        val rows = justifiedRows(listOf(square(1), square(2), landscape(3), square(4)), targetAspectRatio = 2.5f)

        assertEquals(listOf(listOf(1, 2), listOf(3, 4)), rows.ids())
        assertTrue(rows.all { it.fillsWidth })
    }

    @Test
    fun `an item joins the row when it shrinks the row less than leaving it out stretches it`() {
        val rows = justifiedRows(listOf(square(1), square(2), square(3)), targetAspectRatio = 2.6f)

        assertEquals(listOf(listOf(1, 2, 3)), rows.ids())
    }

    @Test
    fun `media of unknown size is square`() {
        assertEquals(1f, media(1).gridAspectRatio())
        assertEquals(1f, media(1, width = 0, height = 100).gridAspectRatio())
    }

    @Test
    fun `extreme aspect ratios are limited`() {
        assertEquals(2f, media(1, width = 4000, height = 500).gridAspectRatio())
        assertEquals(0.5f, media(1, width = 500, height = 4000).gridAspectRatio())
    }

    @Test
    fun `the order of the items is kept`() {
        val items = listOf(portrait(1), landscape(2), square(3), portrait(4), landscape(5), square(6))

        val rows = justifiedRows(items, targetAspectRatio = 3f)

        assertEquals((1..6).toList(), rows.ids().flatten())
    }

    @Test
    fun `no items give no rows`() {
        assertTrue(justifiedRows(emptyList(), targetAspectRatio = 3f).isEmpty())
    }

    @Test
    fun `a single item is a row that does not fill the width`() {
        assertFalse(justifiedRows(listOf(square(1)), targetAspectRatio = 3f).single().fillsWidth)
    }
}
