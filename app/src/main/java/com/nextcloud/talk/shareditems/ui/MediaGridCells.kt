/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.shareditems.ui

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp

/**
 * As many columns as fit with each at least [minSize] wide, but never fewer than [minCount], so narrow phones and
 * large display sizes keep the same number of columns as other phones. The columns share the width equally.
 */
data class MediaGridCells(private val minCount: Int, private val minSize: Dp) : GridCells {

    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val fitting = (availableSize + spacing) / (minSize.roundToPx() + spacing)
        val count = maxOf(minCount, fitting)
        val gridSize = availableSize - spacing * (count - 1)
        val cellSize = gridSize / count
        val remaining = gridSize % count
        return List(count) { index -> cellSize + if (index < remaining) 1 else 0 }
    }
}
