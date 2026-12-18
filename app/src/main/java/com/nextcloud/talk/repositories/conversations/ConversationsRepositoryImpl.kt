/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Tim Krüger <t@timkrueger.me>
 * SPDX-FileCopyrightText: 2022 Nextcloud GmbH
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.repositories.conversations

import com.nextcloud.talk.api.NcApi
import com.nextcloud.talk.api.NcApiCoroutines
import com.nextcloud.talk.conversationinfo.CreateRoomRequestDto
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.json.conversations.RoomOverall
import com.nextcloud.talk.models.json.generic.GenericOverall
import com.nextcloud.talk.models.json.participants.TalkBanDto
import com.nextcloud.talk.models.json.profile.ProfileDto
import com.nextcloud.talk.repositories.conversations.ConversationsRepository.ResendInvitationsResult
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.SpreedFeatures
import io.reactivex.Observable
import retrofit2.HttpException

class ConversationsRepositoryImpl(private val api: NcApi, private val coroutineApi: NcApiCoroutines) :
    ConversationsRepository {
    override suspend fun allowGuests(
        user: User,
        url: String,
        token: String,
        allow: Boolean,
        password: String
    ): GenericOverall {
        val credentials = ApiUtils.getCredentials(user.username, user.token)!!
        val sendsPassword = password.isNotEmpty() &&
            CapabilitiesUtil.hasSpreedFeatureCapability(
                user.capabilities?.spreedCapability,
                SpreedFeatures.CONVERSATION_CREATION_PASSWORD
            )
        val result: GenericOverall = when {
            allow && sendsPassword -> coroutineApi.makeRoomPublicWithPassword(
                credentials,
                url,
                password
            )
            allow -> coroutineApi.makeRoomPublic(
                credentials,
                url
            )
            else -> coroutineApi.makeRoomPrivate(
                credentials,
                url
            )
        }
        return result
    }

    override fun resendInvitations(user: User, url: String): Observable<ResendInvitationsResult> {
        val credentials = ApiUtils.getCredentials(user.username, user.token)!!
        val apiObservable = api.resendParticipantInvitations(
            credentials,
            url
        )
        return apiObservable.map {
            ResendInvitationsResult(true)
        }
    }

    override suspend fun archiveConversation(credentials: String, url: String): GenericOverall =
        coroutineApi.archiveConversation(credentials, url)

    override suspend fun unarchiveConversation(credentials: String, url: String): GenericOverall =
        coroutineApi.unarchiveConversation(credentials, url)

    override suspend fun setConversationReadOnly(user: User, url: String, state: Int): GenericOverall {
        val credentials = ApiUtils.getCredentials(user.username, user.token)!!
        val result = coroutineApi.setConversationReadOnly(
            credentials,
            url,
            state
        )
        return result
    }

    override suspend fun setListableScope(user: User, url: String, scope: Int): GenericOverall =
        coroutineApi.openConversation(ApiUtils.getCredentials(user.username, user.token)!!, url, scope)

    override suspend fun setMentionPermissions(user: User, url: String, mentionPermissions: Int): GenericOverall =
        coroutineApi.setMentionPermissions(
            ApiUtils.getCredentials(user.username, user.token)!!,
            url,
            mentionPermissions
        )

    override suspend fun setSipState(user: User, url: String, state: Int): GenericOverall =
        coroutineApi.setSipState(ApiUtils.getCredentials(user.username, user.token)!!, url, state)

    override suspend fun getSipDialInInfo(user: User, url: String): String? =
        coroutineApi.getSignalingSettings(ApiUtils.getCredentials(user.username, user.token)!!, url)
            .ocs?.settings?.sipDialinInfo

    override suspend fun setPassword(user: User, url: String, password: String): GenericOverall {
        val credentials = ApiUtils.getCredentials(user.username, user.token)!!
        val result = coroutineApi.setPassword(
            credentials,
            url,
            password
        )
        return result
    }

    override suspend fun clearChatHistory(user: User, url: String): GenericOverall {
        val credentials = ApiUtils.getCredentials(user.username, user.token)!!
        val result = coroutineApi.clearChatHistory(
            credentials,
            url
        )
        return result
    }

    override suspend fun createRoom(credentials: String, url: String, body: CreateRoomRequestDto): RoomOverall {
        val response = coroutineApi.createRoomWithBody(
            credentials,
            url,
            body
        )
        return response
    }

    override suspend fun getProfile(credentials: String, url: String): ProfileDto? =
        coroutineApi.getProfile(credentials, url).ocs?.data

    override suspend fun markConversationAsSensitive(
        credentials: String,
        baseUrl: String,
        roomToken: String
    ): GenericOverall {
        val url = ApiUtils.getUrlForSensitiveConversation(baseUrl, roomToken)
        return coroutineApi.markConversationAsSensitive(credentials, url)
    }

    override suspend fun markConversationAsInsensitive(
        credentials: String,
        baseUrl: String,
        roomToken: String
    ): GenericOverall {
        val url = ApiUtils.getUrlForSensitiveConversation(baseUrl, roomToken)
        return coroutineApi.markConversationAsInsensitive(credentials, url)
    }

    override suspend fun markConversationAsImportant(
        credentials: String,
        baseUrl: String,
        roomToken: String
    ): GenericOverall {
        val url = ApiUtils.getUrlForImportantConversation(baseUrl, roomToken)
        return coroutineApi.markConversationAsImportant(credentials, url)
    }

    override suspend fun markConversationAsUnImportant(
        credentials: String,
        baseUrl: String,
        roomToken: String
    ): GenericOverall {
        val url = ApiUtils.getUrlForImportantConversation(baseUrl, roomToken)
        return coroutineApi.markConversationAsUnimportant(credentials, url)
    }

    override suspend fun banActor(
        credentials: String,
        url: String,
        actorType: String,
        actorId: String,
        internalNote: String
    ): TalkBanDto = coroutineApi.banActor(credentials, url, actorType, actorId, internalNote)

    override suspend fun listBans(credentials: String, url: String): List<TalkBanDto> {
        val talkBanOverall = coroutineApi.listBans(credentials, url)
        return talkBanOverall.ocs?.data!!
    }

    override suspend fun unbanActor(credentials: String, url: String): GenericOverall =
        coroutineApi.unbanActor(credentials, url)

    override suspend fun removeAttendeeFromConversation(
        credentials: String,
        url: String,
        attendeeId: Long
    ): GenericOverall = coroutineApi.removeAttendeeFromConversation(credentials, url, attendeeId)

    override suspend fun sendCallNotification(credentials: String, url: String): GenericOverall =
        coroutineApi.sendCallNotification(credentials, url)

    override suspend fun markConversationAsRead(credentials: String, url: String, messageId: Int?): GenericOverall {
        val response = coroutineApi.setChatReadMarker(credentials, url, messageId)
        if (!response.isSuccessful) {
            throw HttpException(response)
        }
        return response.body()!!
    }

    override suspend fun markConversationAsUnread(credentials: String, url: String): GenericOverall =
        coroutineApi.markRoomAsUnread(credentials, url)

    override suspend fun addConversationToFavorites(credentials: String, url: String): GenericOverall =
        coroutineApi.addConversationToFavorites(credentials, url)

    override suspend fun removeConversationFromFavorites(credentials: String, url: String): GenericOverall =
        coroutineApi.removeConversationFromFavorites(credentials, url)

    companion object {
        const val STATUS_CODE_OK = 200
    }
}
