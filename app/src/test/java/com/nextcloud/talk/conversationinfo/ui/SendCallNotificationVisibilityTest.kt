/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.conversationinfo.ui

import com.nextcloud.talk.conversationinfo.model.ParticipantModel
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.conversations.ConversationDto
import com.nextcloud.talk.models.json.participants.ParticipantDto
import com.nextcloud.talk.utils.ParticipantPermissions
import com.nextcloud.talk.utils.ParticipantRole
import com.nextcloud.talk.utils.SpreedFeatures
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendCallNotificationVisibilityTest {

    private val capabilities =
        capabilities(SpreedFeatures.SEND_CALL_NOTIFICATION, SpreedFeatures.CONVERSATION_PERMISSION)

    @Test
    fun `shown for another user who is not in the call the user is in`() {
        assertTrue(canSendCallNotification(participant(), conversation(), capabilities, isSelfInCall = true))
    }

    @Test
    fun `hidden without the capability`() {
        val withoutFeature = capabilities(SpreedFeatures.CONVERSATION_PERMISSION)
        assertFalse(canSendCallNotification(participant(), conversation(), withoutFeature, isSelfInCall = true))
    }

    @Test
    fun `hidden while the user is not in the call`() {
        assertFalse(canSendCallNotification(participant(), conversation(), capabilities, isSelfInCall = false))
    }

    @Test
    fun `hidden without the permission to start calls`() {
        val conversation = conversation(permissions = ParticipantPermissions.JOIN_CALL)
        assertFalse(canSendCallNotification(participant(), conversation, capabilities, isSelfInCall = true))
    }

    @Test
    fun `hidden for a participant already in the call`() {
        val inCall = participant(inCall = ParticipantDto.InCallFlags.IN_CALL.toLong())
        assertFalse(canSendCallNotification(inCall, conversation(), capabilities, isSelfInCall = true))
    }

    @Test
    fun `hidden for the user themselves`() {
        val self = participant(isSelf = true)
        assertFalse(canSendCallNotification(self, conversation(), capabilities, isSelfInCall = true))
    }

    @Test
    fun `hidden for guests`() {
        val guest = participant(actorType = ParticipantDto.ActorType.GUESTS)
        assertFalse(canSendCallNotification(guest, conversation(), capabilities, isSelfInCall = true))
    }

    private fun capabilities(vararg features: SpreedFeatures) =
        SpreedCapabilityDto(features = features.map { it.value }, config = null, version = "")

    private fun participant(
        actorType: ParticipantDto.ActorType = ParticipantDto.ActorType.USERS,
        inCall: Long = ParticipantDto.InCallFlags.DISCONNECTED.toLong(),
        isSelf: Boolean = false
    ) = ParticipantModel(
        participant = ParticipantDto(actorType = actorType, actorId = "bob", inCall = inCall),
        isOnline = true,
        role = ParticipantRole.NONE,
        isSelf = isSelf
    )

    private fun conversation(
        permissions: Int = ParticipantPermissions.START_CALL or ParticipantPermissions.JOIN_CALL
    ): ConversationModel =
        ConversationModel.mapToConversationModel(
            ConversationDto(token = "token", name = "token"),
            User(id = 1L, userId = "me", username = "me", baseUrl = "https://server.example.com")
        ).copy(permissions = permissions)
}
