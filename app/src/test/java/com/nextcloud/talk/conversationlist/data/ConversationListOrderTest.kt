/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.conversationlist.data

import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.conversations.ConversationEnums.ConversationReadOnlyState
import com.nextcloud.talk.models.json.conversations.ConversationEnums.ConversationType
import com.nextcloud.talk.models.json.conversations.ConversationEnums.LobbyState
import com.nextcloud.talk.models.json.conversations.ConversationEnums.NotificationLevel
import com.nextcloud.talk.models.json.conversations.ConversationEnums.ObjectType
import com.nextcloud.talk.models.json.participants.ParticipantDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationListOrderTest {

    private val bob = conversation("Bob", ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL, lastActivity = 50)
    private val design = conversation("design", ConversationType.ROOM_GROUP_CALL, lastActivity = 40)
    private val alice = conversation("Alice", ConversationType.FORMER_ONE_TO_ONE, lastActivity = 30)
    private val chat = conversation("Chat", ConversationType.ROOM_PUBLIC_CALL, lastActivity = 20)
    private val zoe =
        conversation("Zoe", ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL, lastActivity = 10, favorite = true)
    private val all = listOf(chat, alice, design, bob, zoe)

    @Test
    fun `by default conversations are ordered by activity with favorites first`() {
        assertEquals(listOf(zoe, bob, design, alice, chat), all.sortedWith(ConversationListOrder().comparator()))
    }

    @Test
    fun `alphabetical order ignores case`() {
        val order = ConversationListOrder(sortOrder = ConversationListOrder.SORT_ALPHABETICAL)

        assertEquals(listOf(zoe, alice, bob, chat, design), all.sortedWith(order.comparator()))
    }

    @Test
    fun `private first puts one-to-one conversations before group ones`() {
        val order = ConversationListOrder(groupMode = ConversationListOrder.GROUP_PRIVATE_FIRST)

        assertEquals(listOf(zoe, bob, alice, design, chat), all.sortedWith(order.comparator()))
    }

    @Test
    fun `group first puts group and public conversations before one-to-one ones`() {
        val order = ConversationListOrder(
            sortOrder = ConversationListOrder.SORT_ALPHABETICAL,
            groupMode = ConversationListOrder.GROUP_GROUP_FIRST
        )

        assertEquals(listOf(zoe, chat, design, alice, bob), all.sortedWith(order.comparator()))
    }

    @Test
    fun `the order is read from and stored in the capabilities`() {
        val capability = SpreedCapabilityDto(
            features = emptyList(),
            config = hashMapOf("conversations" to hashMapOf<String, Any>("sort-order" to "activity")),
            version = "24.0.0"
        )

        assertEquals(ConversationListOrder(), ConversationListOrder.from(capability))

        ConversationListOrder.store(capability, ConversationListOrder.SORT_ORDER_KEY, "alphabetical")
        ConversationListOrder.store(capability, ConversationListOrder.GROUP_MODE_KEY, "private-first")

        assertEquals(ConversationListOrder("alphabetical", "private-first"), ConversationListOrder.from(capability))
    }

    @Test
    fun `servers without the preference have no order`() {
        val capability = SpreedCapabilityDto(
            features = emptyList(),
            config = hashMapOf("conversations" to hashMapOf<String, Any>()),
            version = "23.0.0"
        )

        assertNull(ConversationListOrder.from(capability))
    }

    private fun conversation(name: String, type: ConversationType, lastActivity: Long, favorite: Boolean = false) =
        ConversationModel(
            internalId = "1@$name",
            accountId = 1L,
            token = name,
            name = name,
            displayName = name,
            description = "",
            type = type,
            participantType = ParticipantDto.ParticipantType.USER,
            sessionId = "s",
            actorId = "a",
            actorType = "users",
            objectType = ObjectType.DEFAULT,
            notificationLevel = NotificationLevel.DEFAULT,
            conversationReadOnlyState = ConversationReadOnlyState.CONVERSATION_READ_WRITE,
            lobbyState = LobbyState.LOBBY_STATE_ALL_PARTICIPANTS,
            lobbyTimer = 0L,
            canLeaveConversation = true,
            canDeleteConversation = true,
            unreadMentionDirect = false,
            notificationCalls = 0,
            avatarVersion = "",
            hasCustomAvatar = false,
            callStartTime = 0L,
            favorite = favorite,
            lastActivity = lastActivity
        )
}
