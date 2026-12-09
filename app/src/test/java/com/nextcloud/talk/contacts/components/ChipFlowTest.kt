/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ChipFlowTest {

    @Test
    fun `items wrap when the next one doesn't fit`() {
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3)), flowLines(listOf(40, 50, 60, 100), 100, 10))
    }

    @Test
    fun `all chips stay visible when they fit`() {
        assertEquals(3, visibleChipCount(listOf(40, 50, 90), 30, 100, 10, 2))
    }

    @Test
    fun `chips that don't fit make room for the indicator`() {
        // Line one holds 40 + 50, line two 60 + the indicator of 30, so the fourth chip is hidden.
        assertEquals(3, visibleChipCount(listOf(40, 50, 60, 40), 30, 100, 10, 2))
        // Here the indicator doesn't fit next to the third chip, which is therefore hidden as well.
        assertEquals(2, visibleChipCount(listOf(40, 50, 80, 40), 30, 100, 10, 2))
    }

    @Test
    fun `only the indicator is left when even the first chip doesn't fit beside it`() {
        assertEquals(0, visibleChipCount(listOf(100, 100, 100), 30, 100, 10, 1))
    }
}
