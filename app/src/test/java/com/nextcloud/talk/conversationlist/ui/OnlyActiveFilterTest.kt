/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.conversationlist.ui

import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.ARCHIVE
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.DEFAULT
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.EVENT
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.MENTION
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.UNREAD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests for [onlyActiveFilter]. */
class OnlyActiveFilterTest {

    @Test
    fun `the meetings filter alone is the only active filter`() {
        assertEquals(EVENT, onlyActiveFilter(filters(EVENT), selectedTagId = null))
    }

    @Test
    fun `the archived filter alone is the only active filter`() {
        assertEquals(ARCHIVE, onlyActiveFilter(filters(ARCHIVE), selectedTagId = null))
    }

    @Test
    fun `no filter has no only active filter`() {
        assertNull(onlyActiveFilter(filters(), selectedTagId = null))
    }

    @Test
    fun `meetings combined with another filter has no only active filter`() {
        assertNull(onlyActiveFilter(filters(EVENT, UNREAD), selectedTagId = null))
        assertNull(onlyActiveFilter(filters(EVENT, ARCHIVE), selectedTagId = null))
    }

    @Test
    fun `meetings combined with a tag has no only active filter`() {
        assertNull(onlyActiveFilter(filters(EVENT), selectedTagId = "tag"))
    }

    private fun filters(vararg active: String): Map<String, Boolean> =
        listOf(MENTION, UNREAD, ARCHIVE, EVENT).associateWith { it in active } + (DEFAULT to true)
}
