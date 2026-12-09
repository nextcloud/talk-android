/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.shareditems.ui

import com.nextcloud.talk.shareditems.model.SharedFileItem

/** Narrower or wider media is cropped to this range, so a single item never takes a whole row or a sliver of one. */
private const val MIN_ASPECT_RATIO = 0.5f
private const val MAX_ASPECT_RATIO = 2f

/** Allows for the rounding of the summed aspect ratios, so that a row of exactly fitting items is complete. */
private const val ROW_TOLERANCE = 0.01f

/**
 * A row of the media grid, whose items are all as high as the row and as wide as their [aspectRatios] make them.
 *
 * @param fillsWidth whether the row is scaled to fill the whole width, which only the last row of a section is not
 */
data class MediaGridRow(val items: List<SharedFileItem>, val aspectRatios: List<Float>, val fillsWidth: Boolean) {
    val aspectRatio: Float
        get() = aspectRatios.sum()
}

/**
 * The aspect ratio of a row of the grid that is [width] wide, so that the rows are as high as the cells of a grid of
 * square cells, each at least [minCellSize] wide, but with never fewer than [minColumns] columns.
 */
fun targetRowAspectRatio(width: Float, minCellSize: Float, minColumns: Int): Float =
    maxOf(minColumns, (width / minCellSize).toInt()).toFloat()

/** Width by height of the media, or square while its size is unknown, like for files without a preview. */
fun SharedFileItem.gridAspectRatio(): Float {
    val width = width ?: 0
    val height = height ?: 0
    return if (width > 0 && height > 0) {
        (width.toFloat() / height).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
    } else {
        1f
    }
}

/**
 * Splits [items] into rows in their order, each as close to [targetAspectRatio] as the items allow, so that the rows,
 * scaled to the same width, are about equally high. The last row keeps the target height instead of being stretched.
 */
fun justifiedRows(items: List<SharedFileItem>, targetAspectRatio: Float): List<MediaGridRow> {
    val rows = mutableListOf<MediaGridRow>()
    var rowItems = mutableListOf<SharedFileItem>()
    var rowRatios = mutableListOf<Float>()

    fun closeRow(fillsWidth: Boolean) {
        rows += MediaGridRow(rowItems, rowRatios, fillsWidth)
        rowItems = mutableListOf()
        rowRatios = mutableListOf()
    }

    for (item in items) {
        val ratio = item.gridAspectRatio()
        val rowRatio = rowRatios.sum()
        // The row ends before the item if the item would shrink the row further below the target height than the
        // row without it is stretched above it.
        if (rowItems.isNotEmpty() && (rowRatio + ratio) / targetAspectRatio > targetAspectRatio / rowRatio) {
            closeRow(fillsWidth = true)
        }
        rowItems += item
        rowRatios += ratio
        if (rowRatios.sum() >= targetAspectRatio - ROW_TOLERANCE) {
            closeRow(fillsWidth = true)
        }
    }
    if (rowItems.isNotEmpty()) {
        closeRow(fillsWidth = false)
    }
    return rows
}
