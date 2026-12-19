/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ChipPlacementTest {
    @Test
    fun `chips fill the available width row by row`() {
        assertEquals(
            listOf(ChipPlacement(0, 0), ChipPlacement(0, 50), ChipPlacement(1, 0), ChipPlacement(1, 60)),
            placeChips(listOf(40, 40, 50, 30), availableWidth = 100, spacing = 10, maxRows = 3)
        )
    }

    @Test
    fun `a chip goes back to an earlier row with room left`() {
        assertEquals(
            listOf(ChipPlacement(0, 0), ChipPlacement(1, 0), ChipPlacement(0, 70)),
            placeChips(listOf(60, 60, 20), availableWidth = 100, spacing = 10, maxRows = 3)
        )
    }

    @Test
    fun `once all rows are full chips go to the shortest row beyond the available width`() {
        assertEquals(
            listOf(
                ChipPlacement(0, 0),
                ChipPlacement(1, 0),
                ChipPlacement(2, 0),
                ChipPlacement(2, 90),
                ChipPlacement(1, 100)
            ),
            placeChips(listOf(100, 90, 80, 40, 40), availableWidth = 100, spacing = 10, maxRows = 3)
        )
    }
}
