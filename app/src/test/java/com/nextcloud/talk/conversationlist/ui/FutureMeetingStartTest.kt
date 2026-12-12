/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.conversationlist.ui

import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

/** Tests for [futureMeetingStart]. */
class FutureMeetingStartTest {

    @Test
    fun `a meeting starting later has its start`() {
        val start = futureMeetingStart(meeting("${NOW + HOUR}#${NOW + 2 * HOUR}"), NOW)

        assertEquals(NOW + HOUR, start?.toEpochSecond())
    }

    @Test
    fun `a meeting that has started has no start`() {
        assertNull(futureMeetingStart(meeting("${NOW - HOUR}#${NOW + HOUR}"), NOW))
    }

    @Test
    fun `a conversation that is not a meeting has no start`() {
        val conversation = mock<ConversationModel> {
            on { objectType } doReturn ConversationEnums.ObjectType.DEFAULT
            on { objectId } doReturn "${NOW + HOUR}#${NOW + 2 * HOUR}"
        }

        assertNull(futureMeetingStart(conversation, NOW))
    }

    @Test
    fun `a meeting without a valid start has no start`() {
        assertNull(futureMeetingStart(meeting("invalid"), NOW))
    }

    private fun meeting(id: String) =
        mock<ConversationModel> {
            on { objectType } doReturn ConversationEnums.ObjectType.EVENT
            on { objectId } doReturn id
        }

    companion object {
        private const val NOW = 1_800_000_000L
        private const val HOUR = 3_600L
    }
}
