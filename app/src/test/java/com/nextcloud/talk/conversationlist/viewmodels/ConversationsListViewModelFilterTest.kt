/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.conversationlist.viewmodels

import android.app.Application
import com.nextcloud.talk.arbitrarystorage.ArbitraryStorageManager
import com.nextcloud.talk.contacts.ContactsRepository
import com.nextcloud.talk.conversationlist.data.OfflineConversationsRepository
import com.nextcloud.talk.conversationlist.data.network.ConversationListUpdater
import com.nextcloud.talk.conversationlist.ui.ConversationListEntry
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.invitation.data.InvitationsRepository
import com.nextcloud.talk.jobs.ConversationActionScheduler
import com.nextcloud.talk.logger.Logger
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.models.json.participants.ParticipantDto
import com.nextcloud.talk.openconversations.data.OpenConversationsRepository
import com.nextcloud.talk.repositories.unifiedsearch.UnifiedSearchRepository
import com.nextcloud.talk.threadsoverview.data.ThreadsRepository
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.ARCHIVE
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.DEFAULT
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.EVENT
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.MENTION
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.UNREAD
import com.nextcloud.talk.users.UserManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests for the "Meetings" filter of [ConversationsListViewModel.conversationListEntriesFlow].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class ConversationsListViewModelFilterTest {

    private val repository: OfflineConversationsRepository = mock()

    private lateinit var viewModel: ConversationsListViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        whenever(repository.roomListFlow(any())).thenReturn(
            MutableStateFlow(listOf(GROUP, MEETING_SOON, MEETING_NEXT_WEEK, ARCHIVED_MEETING))
        )
        whenever(repository.syncErrorFlow).thenReturn(emptyFlow())

        viewModel = ConversationsListViewModel(
            repository,
            mock<ThreadsRepository>(),
            mock<OpenConversationsRepository>(),
            mock<ContactsRepository>(),
            mock<UnifiedSearchRepository>(),
            mock<InvitationsRepository>(),
            mock<ArbitraryStorageManager>(),
            mock<UserManager>(),
            mock<ConversationListUpdater>(),
            mock<ConversationActionScheduler>(),
            mock<Logger>(),
            USER
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `without a filter, meetings more than 16 hours ahead are hidden`() {
        assertEquals(listOf(GROUP.token, MEETING_SOON.token), listedTokens())
    }

    @Test
    fun `the meetings filter lists every meeting that is not archived, including future ones`() {
        viewModel.applyFilter(filterState(event = true))

        assertEquals(listOf(MEETING_SOON.token, MEETING_NEXT_WEEK.token), listedTokens())
    }

    @Test
    fun `the meetings filter combined with archived lists archived meetings`() {
        viewModel.applyFilter(filterState(event = true, archive = true))

        assertEquals(listOf(ARCHIVED_MEETING.token), listedTokens())
    }

    private fun listedTokens(): List<String> =
        viewModel.conversationListEntriesFlow.value
            .filterIsInstance<ConversationListEntry.ConversationEntry>()
            .map { it.model.token }
            .sorted()

    private fun filterState(event: Boolean, archive: Boolean = false) =
        mapOf(MENTION to false, UNREAD to false, ARCHIVE to archive, EVENT to event, DEFAULT to true)

    companion object {
        private const val HOUR_IN_SECONDS = 3_600L
        private const val MEETING_DURATION_SECONDS = HOUR_IN_SECONDS
        private const val NEXT_WEEK_IN_HOURS = 24L * 7

        private val USER = User(
            id = 1,
            userId = "me",
            username = "me",
            token = "app-password",
            baseUrl = "https://server.example.com"
        )

        private val GROUP = conversation("a-group", ConversationEnums.ObjectType.DEFAULT)
        private val MEETING_SOON = meeting("b-meeting-soon", startInHours = 1)
        private val MEETING_NEXT_WEEK = meeting("c-meeting-next-week", startInHours = NEXT_WEEK_IN_HOURS)
        private val ARCHIVED_MEETING = meeting("d-archived-meeting", startInHours = 1).copy(hasArchived = true)

        private fun meeting(token: String, startInHours: Long): ConversationModel {
            val start = System.currentTimeMillis() / 1_000 + startInHours * HOUR_IN_SECONDS
            return conversation(token, ConversationEnums.ObjectType.EVENT)
                .copy(objectId = "$start#${start + MEETING_DURATION_SECONDS}")
        }

        private fun conversation(token: String, objectType: ConversationEnums.ObjectType) =
            ConversationModel(
                internalId = "1@$token",
                accountId = 1L,
                token = token,
                name = token,
                displayName = token,
                description = "",
                type = ConversationEnums.ConversationType.ROOM_GROUP_CALL,
                participantType = ParticipantDto.ParticipantType.USER,
                sessionId = "",
                actorId = "me",
                actorType = "users",
                objectType = objectType,
                notificationLevel = ConversationEnums.NotificationLevel.DEFAULT,
                conversationReadOnlyState = ConversationEnums.ConversationReadOnlyState.CONVERSATION_READ_WRITE,
                lobbyState = ConversationEnums.LobbyState.LOBBY_STATE_ALL_PARTICIPANTS,
                lobbyTimer = 0L,
                canLeaveConversation = true,
                canDeleteConversation = true,
                unreadMentionDirect = false,
                notificationCalls = 0,
                avatarVersion = "",
                hasCustomAvatar = false,
                callStartTime = 0L
            )
    }
}
