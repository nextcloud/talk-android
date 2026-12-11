/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.shareditems.ui

import com.nextcloud.talk.shareditems.model.SharedItem
import com.nextcloud.talk.shareditems.model.SharedItemType
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * Consecutive shared items of the same [month], or of no month for a type that is not grouped by month.
 */
data class SharedItemsSection(val month: YearMonth?, val items: List<SharedItem>) {

    /**
     * Key of the section header in a lazy list. Message timestamps need not follow the message order, so a month can
     * have several sections, but each starts with a different message.
     */
    val headerKey: String
        get() = "month-${items.first().messageId}"
}

/**
 * Splits [items], newest first, into sections of consecutive items shared in the same month in [zone]. Pinned
 * messages are ordered by when they were pinned, so months would chop them up: they form a single section without
 * a month.
 */
fun sectionsByMonth(items: List<SharedItem>, type: SharedItemType, zone: ZoneId): List<SharedItemsSection> =
    when {
        items.isEmpty() -> emptyList()
        type == SharedItemType.PINNED -> listOf(SharedItemsSection(null, items))
        else ->
            items
                .groupConsecutiveBy { YearMonth.from(Instant.ofEpochSecond(it.timestamp).atZone(zone)) }
                .map { (month, monthItems) -> SharedItemsSection(month, monthItems) }
    }

private fun <T, K> List<T>.groupConsecutiveBy(keySelector: (T) -> K): List<Pair<K, List<T>>> {
    val groups = mutableListOf<Pair<K, MutableList<T>>>()
    for (element in this) {
        val key = keySelector(element)
        val last = groups.lastOrNull()
        if (last != null && last.first == key) {
            last.second += element
        } else {
            groups += key to mutableListOf(element)
        }
    }
    return groups
}
