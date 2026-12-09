/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.shareditems.ui

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaGridCellsTest {

    private val cells = MediaGridCells(minCount = 3, minSize = 120.dp)

    private fun cellSizes(widthDp: Int, density: Float = 1f): List<Int> =
        with(cells) { Density(density).calculateCrossAxisCellSizes(availableSize = widthDp, spacing = 0) }

    @Test
    fun `phones show three columns`() {
        listOf(360, 393, 412, 448).forEach { width ->
            assertEquals("width $width", 3, cellSizes(width).size)
        }
    }

    @Test
    fun `narrow screens still show three columns`() {
        assertEquals(3, cellSizes(300).size)
    }

    @Test
    fun `wider screens show more columns`() {
        assertEquals(5, cellSizes(600).size)
        assertEquals(6, cellSizes(800).size)
        assertEquals(10, cellSizes(1280).size)
    }

    @Test
    fun `columns share the whole width`() {
        val sizes = cellSizes(412)

        assertEquals(listOf(138, 137, 137), sizes)
    }

    @Test
    fun `minimum size scales with the density`() {
        assertEquals(3, with(cells) { Density(2.625f).calculateCrossAxisCellSizes(1080, 0) }.size)
    }

    @Test
    fun `spacing is left between the columns`() {
        val sizes = with(cells) { Density(1f).calculateCrossAxisCellSizes(availableSize = 364, spacing = 2) }

        assertEquals(364, sizes.sum() + 2 * (sizes.size - 1))
    }
}
