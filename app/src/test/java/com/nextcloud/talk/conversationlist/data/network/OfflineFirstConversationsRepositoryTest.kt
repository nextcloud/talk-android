/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.conversationlist.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.os.PowerManager
import com.nextcloud.talk.arbitrarystorage.ArbitraryStorageManager
import com.nextcloud.talk.chat.data.network.ChatMessageSyncer
import com.nextcloud.talk.chat.data.network.ChatNetworkDataSource
import com.nextcloud.talk.conversationlist.data.OfflineConversationsRepository
import com.nextcloud.talk.data.database.dao.ConversationsDao
import com.nextcloud.talk.data.database.mappers.asEntity
import com.nextcloud.talk.data.database.model.ConversationEntity
import com.nextcloud.talk.data.network.NetworkMonitor
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.logger.Logger
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.capabilities.CapabilitiesDto
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.conversations.ConversationDto
import com.nextcloud.talk.utils.SpreedFeatures
import io.reactivex.Maybe
import io.reactivex.Observable
import io.reactivex.android.plugins.RxAndroidPlugins
import io.reactivex.schedulers.Schedulers
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.after
import org.mockito.Mockito.timeout
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyBlocking
import org.mockito.kotlin.wheneverBlocking
import org.mockito.kotlin.whenever
import retrofit2.HttpException
import retrofit2.Response

/**
 * Covers [OfflineFirstConversationsRepository] at the unit level, with all collaborators mocked.
 *
 * The background message catch-up spawned from [OfflineFirstConversationsRepository.getRooms]
 * runs on its own internal [kotlinx.coroutines.CoroutineScope] (fire-and-forget, not a child of the
 * returned [kotlinx.coroutines.Job]), so `getRooms(user).join()` does not wait for it. Assertions
 * about the catch-up therefore poll with a real timeout ([AWAIT_TIMEOUT_MILLIS]) rather than just
 * asserting right after `join()`; skip assertions instead wait a fixed delay
 * ([AFTER_DELAY_MILLIS]) and check nothing arrived. [getRoom]'s emission to
 * [OfflineFirstConversationsRepository.conversationFlow] has the same race, since that flow has no
 * replay buffer and drops emissions with no subscriber yet.
 */
@Suppress("TooManyFunctions")
class OfflineFirstConversationsRepositoryTest {

    private val dao: ConversationsDao = mock()
    private val network: ConversationsNetworkDataSource = mock()
    private val chatNetworkDataSource: ChatNetworkDataSource = mock()
    private val networkMonitor: NetworkMonitor = mock()
    private val chatMessageSyncer: ChatMessageSyncer = mock()
    private val conversationListUpdater: ConversationListUpdater = mock()
    private val context: Context = mock()
    private val powerManager: PowerManager = mock()
    private val connectivityManager: ConnectivityManager = mock()

    private val arbitraryStorageManager: ArbitraryStorageManager = mock()

    private lateinit var repository: OfflineFirstConversationsRepository

    @Before
    fun setUp() {
        RxAndroidPlugins.setInitMainThreadSchedulerHandler { Schedulers.trampoline() }
        RxAndroidPlugins.setMainThreadSchedulerHandler { Schedulers.trampoline() }

        whenever(networkMonitor.isOnline).thenReturn(MutableStateFlow(true))
        whenever(context.getSystemService(Context.POWER_SERVICE)).thenReturn(powerManager)
        whenever(context.getSystemService(Context.CONNECTIVITY_SERVICE)).thenReturn(connectivityManager)
        whenever(powerManager.isPowerSaveMode).thenReturn(false)
        whenever(connectivityManager.isActiveNetworkMetered).thenReturn(false)
        whenever(connectivityManager.restrictBackgroundStatus)
            .thenReturn(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)

        // every sync reads the stored ids before its request, for whichever account it syncs
        wheneverBlocking { dao.getConversationIdsForUser(any()) }.thenReturn(emptyList())
        stubStoredConversations()
        // a sync that held a room back requests it again, in the background
        whenever(dao.getConversationForUser(any(), any())).thenReturn(flowOf(null))
        wheneverBlocking { chatNetworkDataSource.getRoom(any(), any()) }.thenThrow(IllegalStateException("offline"))
        whenever(arbitraryStorageManager.getStorageSetting(any(), any(), any()))
            .thenReturn(Maybe.empty())
        wheneverBlocking { conversationListUpdater.preservePendingLocalState(any(), any(), any(), any()) }
            .thenAnswer { invocation -> invocation.getArgument<List<ConversationEntity>>(1) }
        wheneverBlocking { conversationListUpdater.withServerWriteLock<Any?>(any(), any()) }
            .doSuspendableAnswer { invocation -> invocation.getArgument<suspend () -> Any?>(1).invoke() }

        repository = OfflineFirstConversationsRepository(
            dao,
            network,
            chatNetworkDataSource,
            networkMonitor,
            chatMessageSyncer,
            conversationListUpdater,
            arbitraryStorageManager,
            context,
            mock<Logger>()
        )
    }

    @After
    fun tearDown() {
        RxAndroidPlugins.reset()
    }

    @Test
    fun `getRooms does not fetch from the server while offline`() =
        runBlocking {
            whenever(networkMonitor.isOnline).thenReturn(MutableStateFlow(false))

            repository.getRooms(user()).join()

            verifyBlocking(network, never()) { getRooms(any(), any(), any(), anyOrNull()) }
        }

    @Test
    fun `syncRooms tries the server even when the device is not known to be online`() =
        runBlocking {
            whenever(networkMonitor.isOnline).thenReturn(MutableStateFlow(false))
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))

            val roomsWithNewMessages = repository.syncRooms(user())

            assertEquals(listOf(ROOM_TOKEN), roomsWithNewMessages?.map { it.token })
        }

    @Test
    fun `getRooms fetches conversations from the server and syncs them locally when online`() =
        runBlocking {
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))

            repository.getRooms(user()).join()

            val entityCaptor = argumentCaptor<List<ConversationEntity>>()
            verifyBlocking(dao) { syncConversationsForUser(eq(ACCOUNT_ID), entityCaptor.capture(), eq(emptyList())) }
            assertEquals(1, entityCaptor.firstValue.size)
            assertEquals(ROOM_TOKEN, entityCaptor.firstValue.first().token)
        }

    @Test
    fun `syncRooms reports a sync whose database write failed as failed`() =
        runBlocking {
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))
            wheneverBlocking { dao.syncConversationsForUser(any(), any(), any()) }
                .thenThrow(IllegalStateException("database is gone"))

            assertNull(repository.syncRooms(user()))
        }

    @Test
    fun `syncRooms does its blocking work off the caller's thread`() =
        runBlocking {
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0)
            var requestThread: Thread? = null
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenAnswer {
                requestThread = Thread.currentThread()
                roomList(listOf(room))
            }

            repository.syncRooms(user())

            assertTrue(requestThread != null && requestThread != Thread.currentThread())
        }

    @Test
    fun `getRooms reports a failed sync of an account without cached conversations`() =
        runBlocking {
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))
            wheneverBlocking { dao.syncConversationsForUser(any(), any(), any()) }
                .thenThrow(IllegalStateException("database is gone"))
            val errors = mutableListOf<OfflineConversationsRepository.SyncError>()
            val collector = launch(Dispatchers.Unconfined) { repository.syncErrorFlow.collect { errors += it } }

            repository.getRooms(user()).join()

            awaitUntil { errors.isNotEmpty() }
            collector.cancel()
        }

    @Test
    fun `syncRooms keeps a failed sync off the conversation list's error flow`() =
        runBlocking {
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))
            wheneverBlocking { dao.syncConversationsForUser(any(), any(), any()) }
                .thenThrow(IllegalStateException("database is gone"))
            val errors = mutableListOf<OfflineConversationsRepository.SyncError>()
            val collector = launch(Dispatchers.Unconfined) { repository.syncErrorFlow.collect { errors += it } }

            repository.syncRooms(user())

            collector.cancel()
            assertEquals(emptyList<OfflineConversationsRepository.SyncError>(), errors)
        }

    @Test
    fun `syncRooms reports a room list sync that runs out of its time budget as failed`() =
        runTest {
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 2)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))
            // a write already under way is not interrupted by the budget, so the sync is held before it
            whenever(dao.getConversationsForUser(ACCOUNT_ID)).thenReturn(flow { awaitCancellation() })

            assertNull(repository.syncRooms(user(), roomListTimeoutMillis = ROOM_LIST_TIMEOUT_MILLIS))
            verifyBlocking(chatMessageSyncer, never()) { catchUpRoom(any(), any(), anyOrNull(), any()) }
        }

    @Test
    fun `syncRooms hands the rooms with new messages back instead of catching them up`() =
        runBlocking {
            stubCatchUpRoom()
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 2)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))

            val roomsWithNewMessages = repository.syncRooms(user())

            assertEquals(listOf(ROOM_TOKEN), roomsWithNewMessages?.map { it.token })
            verifyBlocking(chatMessageSyncer, after(AFTER_DELAY_MILLIS).never()) {
                catchUpRoom(any(), any(), anyOrNull(), any())
            }
        }

    @Test
    fun `catchUpRooms prefetches the messages of the rooms syncRooms handed back`() =
        runBlocking {
            stubCatchUpRoom()
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 2)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))
            val roomsWithNewMessages = repository.syncRooms(user())!!

            repository.catchUpRooms(user(), roomsWithNewMessages)

            val targetCaptor = argumentCaptor<ChatMessageSyncer.SyncTarget>()
            verifyBlocking(chatMessageSyncer) { catchUpRoom(targetCaptor.capture(), any(), anyOrNull(), any()) }
            assertEquals(ROOM_TOKEN, targetCaptor.firstValue.roomToken)
        }

    @Test
    fun `getRooms skips deleting local conversations when the server returns an empty list`() =
        runBlocking {
            val previous = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0).asEntity(ACCOUNT_ID)
            stubStoredConversations(previous)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf()))

            repository.getRooms(user()).join()

            // a sync response with no conversations at all is treated as broken/partial, so the
            // previously cached conversation must not be deleted
            verifyBlocking(dao) { syncConversationsForUser(eq(ACCOUNT_ID), eq(emptyList()), eq(emptyList())) }
        }

    @Test
    fun `getRooms deletes conversations that are no longer present on the server`() =
        runBlocking {
            val staying = conversation(token = "roomA", lastActivity = 5, unreadMessages = 0).asEntity(ACCOUNT_ID)
            val leaving = conversation(token = "roomB", lastActivity = 5, unreadMessages = 0).asEntity(ACCOUNT_ID)
            stubStoredConversations(staying, leaving)
            val stayingRoom = conversation(token = "roomA", lastActivity = 5, unreadMessages = 0)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(stayingRoom)))

            repository.getRooms(user()).join()

            verifyBlocking(dao) {
                syncConversationsForUser(eq(ACCOUNT_ID), any(), eq(listOf(leaving.internalId)))
            }
        }

    @Test
    fun `a full sync waits for a running delta sync, so the delta cannot bring back what it deletes`() =
        runBlocking {
            val staying = conversation(token = "roomA", lastActivity = 5, unreadMessages = 0)
            val leaving = conversation(token = "roomB", lastActivity = 5, unreadMessages = 0)
            stubStoredConversations(staying.asEntity(ACCOUNT_ID), leaving.asEntity(ACCOUNT_ID))
            val deltaResponseHeld = CountDownLatch(1)
            val deltaResponse = Observable.fromCallable {
                deltaResponseHeld.await()
                RoomListResult(listOf(staying, leaving), modifiedBefore = null, wasDelta = true)
            }
            whenever(network.getRooms(any(), any(), any(), anyOrNull()))
                .thenReturn(deltaResponse, roomList(listOf(staying)))

            try {
                val deltaSync = repository.getRooms(user())
                verify(network, timeout(AWAIT_TIMEOUT_MILLIS).times(1)).getRooms(any(), any(), any(), anyOrNull())
                val fullSync = repository.getRooms(user(), forceFullSync = true)

                verify(network, after(AFTER_DELAY_MILLIS).times(1)).getRooms(any(), any(), any(), anyOrNull())

                deltaResponseHeld.countDown()
                deltaSync.join()
                fullSync.join()
            } finally {
                deltaResponseHeld.countDown()
            }

            val deletedIds = argumentCaptor<List<String>>()
            verifyBlocking(dao, times(2)) {
                syncConversationsForUser(eq(ACCOUNT_ID), any(), deletedIds.capture())
            }
            assertEquals(
                listOf(emptyList(), listOf(leaving.asEntity(ACCOUNT_ID).internalId)),
                deletedIds.allValues
            )
        }

    @Test
    fun `a sync of one account does not wait for a running sync of another`() =
        runBlocking<Unit> {
            val otherUser = user().copy(id = OTHER_ACCOUNT_ID)
            whenever(dao.getConversationsForUser(OTHER_ACCOUNT_ID)).thenReturn(flowOf(emptyList()))
            val firstResponseHeld = CountDownLatch(1)
            val heldResponse = Observable.fromCallable {
                firstResponseHeld.await()
                RoomListResult(emptyList(), modifiedBefore = null, wasDelta = false)
            }
            whenever(network.getRooms(eq(user()), any(), any(), anyOrNull())).thenReturn(heldResponse)
            whenever(network.getRooms(eq(otherUser), any(), any(), anyOrNull())).thenReturn(roomList(emptyList()))

            try {
                repository.getRooms(user())
                verify(network, timeout(AWAIT_TIMEOUT_MILLIS)).getRooms(eq(user()), any(), any(), anyOrNull())

                repository.getRooms(otherUser).join()

                verify(network).getRooms(eq(otherUser), any(), any(), anyOrNull())
            } finally {
                firstResponseHeld.countDown()
            }
        }

    @Test
    fun `getRooms merges the server response through the conversation list updater`() =
        runBlocking {
            val previous = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0).asEntity(ACCOUNT_ID)
            stubStoredConversations(previous)
            val serverRoom = conversation(token = ROOM_TOKEN, lastActivity = 6, unreadMessages = 1)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(serverRoom)))

            repository.getRooms(user()).join()

            val previousCaptor = argumentCaptor<Map<String, ConversationEntity>>()
            val serverCaptor = argumentCaptor<List<ConversationEntity>>()
            verifyBlocking(conversationListUpdater) {
                preservePendingLocalState(previousCaptor.capture(), serverCaptor.capture(), any(), any())
            }
            assertEquals(mapOf(previous.internalId to previous), previousCaptor.firstValue)
            assertEquals(6L, serverCaptor.firstValue.first().lastActivity)
        }

    @Test
    fun `background message catch-up is skipped when the server lacks the chat-keep-notifications capability`() =
        runBlocking {
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 2)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))

            repository.getRooms(user(withKeepNotificationsCapability = false)).join()

            verifyBlocking(chatMessageSyncer, after(AFTER_DELAY_MILLIS).never()) {
                catchUpRoom(any(), any(), anyOrNull(), any())
            }
        }

    @Test
    fun `background message catch-up is skipped in battery saver mode`() =
        runBlocking {
            whenever(powerManager.isPowerSaveMode).thenReturn(true)
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 2)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))

            repository.getRooms(user()).join()

            verifyBlocking(chatMessageSyncer, after(AFTER_DELAY_MILLIS).never()) {
                catchUpRoom(any(), any(), anyOrNull(), any())
            }
        }

    @Test
    fun `background message catch-up is skipped when background data is restricted on a metered network`() =
        runBlocking {
            whenever(connectivityManager.isActiveNetworkMetered).thenReturn(true)
            whenever(connectivityManager.restrictBackgroundStatus)
                .thenReturn(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 2)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))

            repository.getRooms(user()).join()

            verifyBlocking(chatMessageSyncer, after(AFTER_DELAY_MILLIS).never()) {
                catchUpRoom(any(), any(), anyOrNull(), any())
            }
        }

    @Test
    fun `background message catch-up runs when the network is metered but not restricted`() =
        runBlocking {
            whenever(connectivityManager.isActiveNetworkMetered).thenReturn(true)
            whenever(connectivityManager.restrictBackgroundStatus)
                .thenReturn(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 2)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(room)))
            stubCatchUpRoom()

            repository.getRooms(user()).join()

            verifyBlocking(chatMessageSyncer, timeout(AWAIT_TIMEOUT_MILLIS)) {
                catchUpRoom(any(), any(), anyOrNull(), any())
            }
        }

    @Test
    fun `background catch-up only targets rooms with advanced activity or unread rooms without a cached block`() =
        runBlocking {
            val previousUnchanged =
                conversation(token = "unchanged", lastActivity = 10, unreadMessages = 0).asEntity(ACCOUNT_ID)
            val previousNoBlock =
                conversation(token = "noBlockUnread", lastActivity = 10, unreadMessages = 3).asEntity(ACCOUNT_ID)
            stubStoredConversations(previousUnchanged, previousNoBlock)

            val unchangedRoom = conversation(token = "unchanged", lastActivity = 10, unreadMessages = 0)
            val noBlockRoom = conversation(token = "noBlockUnread", lastActivity = 10, unreadMessages = 3)
            whenever(network.getRooms(any(), any(), any(), anyOrNull()))
                .thenReturn(roomList(listOf(unchangedRoom, noBlockRoom)))

            whenever(chatMessageSyncer.hasLocalChatBlock("$ACCOUNT_ID@unchanged", null)).thenReturn(true)
            whenever(chatMessageSyncer.hasLocalChatBlock("$ACCOUNT_ID@noBlockUnread", null)).thenReturn(false)
            stubCatchUpRoom()

            repository.getRooms(user()).join()

            val targetCaptor = argumentCaptor<ChatMessageSyncer.SyncTarget>()
            verifyBlocking(chatMessageSyncer, timeout(AWAIT_TIMEOUT_MILLIS).times(1)) {
                catchUpRoom(targetCaptor.capture(), any(), anyOrNull(), any())
            }
            assertEquals(listOf("noBlockUnread"), targetCaptor.allValues.map { it.roomToken })
        }

    @Test
    fun `background catch-up is capped to the 20 most recently active rooms`() =
        runBlocking {
            val rooms = (0 until 25).map { i ->
                conversation(token = "room$i", lastActivity = i.toLong(), unreadMessages = 0)
            }
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(rooms))
            stubCatchUpRoom()

            repository.getRooms(user()).join()

            val targetCaptor = argumentCaptor<ChatMessageSyncer.SyncTarget>()
            verifyBlocking(chatMessageSyncer, timeout(AWAIT_TIMEOUT_MILLIS).times(20)) {
                catchUpRoom(targetCaptor.capture(), any(), anyOrNull(), any())
            }
            val expectedTokens = (5 until 25).map { "room$it" }.toSet()
            assertEquals(expectedTokens, targetCaptor.allValues.map { it.roomToken }.toSet())
        }

    @Test
    fun `updateConversation persists the model as an entity`() =
        runTest {
            val model = ConversationModel.mapToConversationModel(
                conversation(token = ROOM_TOKEN, lastActivity = 9, unreadMessages = 1),
                user()
            )

            repository.updateConversation(model)

            val captor = argumentCaptor<ConversationEntity>()
            verify(dao).updateConversation(captor.capture())
            assertEquals(ROOM_TOKEN, captor.firstValue.token)
            assertEquals(9L, captor.firstValue.lastActivity)
        }

    @Test
    fun `getLocallyStoredConversation returns the mapped model when present`() =
        runTest {
            val entity = conversation(token = ROOM_TOKEN, lastActivity = 3, unreadMessages = 0).asEntity(ACCOUNT_ID)
            whenever(dao.getConversationForUser(ACCOUNT_ID, ROOM_TOKEN)).thenReturn(flowOf(entity))

            val result = repository.getLocallyStoredConversation(user(), ROOM_TOKEN)

            assertEquals(entity.internalId, result?.internalId)
        }

    @Test
    fun `getLocallyStoredConversation returns null when the conversation is not cached`() =
        runTest {
            whenever(dao.getConversationForUser(ACCOUNT_ID, ROOM_TOKEN)).thenReturn(flowOf(null))

            val result = repository.getLocallyStoredConversation(user(), ROOM_TOKEN)

            assertNull(result)
        }

    @Test
    fun `observeConversation emits Found when the conversation exists`() =
        runTest {
            val entity = conversation(token = ROOM_TOKEN, lastActivity = 1, unreadMessages = 0).asEntity(ACCOUNT_ID)
            whenever(dao.getConversationForUser(ACCOUNT_ID, ROOM_TOKEN)).thenReturn(flowOf(entity))

            val result = repository.observeConversation(ACCOUNT_ID, ROOM_TOKEN).first()

            assertTrue(result is OfflineFirstConversationsRepository.ConversationResult.Found)
            assertEquals(
                entity.internalId,
                (result as OfflineFirstConversationsRepository.ConversationResult.Found).conversation.internalId
            )
        }

    @Test
    fun `observeConversation emits NotFound when the conversation is missing`() =
        runTest {
            whenever(dao.getConversationForUser(ACCOUNT_ID, ROOM_TOKEN)).thenReturn(flowOf(null))

            val result = repository.observeConversation(ACCOUNT_ID, ROOM_TOKEN).first()

            assertEquals(OfflineFirstConversationsRepository.ConversationResult.NotFound, result)
        }

    @Test
    fun `getRoom persists the fetched conversation, preserving the locally hidden upcoming event`() =
        runBlocking {
            val existing = conversation(token = ROOM_TOKEN, lastActivity = 1, unreadMessages = 0)
                .asEntity(ACCOUNT_ID)
                .copy(hiddenUpcomingEvent = "event-1")
            whenever(dao.getConversationForUser(ACCOUNT_ID, ROOM_TOKEN)).thenReturn(flowOf(existing))
            val fetched = ConversationModel.mapToConversationModel(
                conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 2),
                user()
            )
            wheneverBlocking { chatNetworkDataSource.getRoom(any(), any()) }.thenReturn(fetched)

            repository.getRoom(user(), ROOM_TOKEN).join()

            val captor = argumentCaptor<List<ConversationEntity>>()
            verifyBlocking(dao, timeout(AWAIT_TIMEOUT_MILLIS)) { upsertConversations(eq(ACCOUNT_ID), captor.capture()) }
            assertEquals("event-1", captor.firstValue.first().hiddenUpcomingEvent)
            assertEquals(5L, captor.firstValue.first().lastActivity)
        }

    @Test
    fun `getRoom falls back to the locally stored conversation when the network call fails`() =
        runBlocking {
            val existing = conversation(token = ROOM_TOKEN, lastActivity = 4, unreadMessages = 1).asEntity(ACCOUNT_ID)
            whenever(dao.getConversationForUser(ACCOUNT_ID, ROOM_TOKEN)).thenReturn(flowOf(existing))
            wheneverBlocking { chatNetworkDataSource.getRoom(any(), any()) }
                .thenThrow(RuntimeException("network failure"))

            val emissions = mutableListOf<ConversationModel>()
            val collector = launch(Dispatchers.IO) {
                repository.conversationFlow.collect { emissions.add(it) }
            }
            // conversationFlow has no replay, so the collector must already be subscribed before
            // the fallback emits, otherwise the emission is simply dropped
            delay(COLLECTOR_STARTUP_MILLIS)

            repository.getRoom(user(), ROOM_TOKEN).join()

            awaitUntil { emissions.isNotEmpty() }
            assertEquals(existing.internalId, emissions.first().internalId)
            collector.cancel()
        }

    @Test
    fun `getRooms reports rejected credentials without retrying even when conversations are cached`() =
        runBlocking {
            val cached = conversation(token = ROOM_TOKEN, lastActivity = 1, unreadMessages = 0).asEntity(ACCOUNT_ID)
            whenever(dao.getConversationsForUser(ACCOUNT_ID)).thenReturn(flowOf(listOf(cached)))
            val unauthorized = HttpException(Response.error<Any>(HTTP_UNAUTHORIZED, "".toResponseBody()))
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(Observable.error(unauthorized))

            val errors = mutableListOf<OfflineConversationsRepository.SyncError>()
            val collector = launch(Dispatchers.IO) {
                repository.syncErrorFlow.collect { errors.add(it) }
            }
            // syncErrorFlow has no replay, so the collector must already be subscribed before the error is emitted
            delay(COLLECTOR_STARTUP_MILLIS)

            repository.getRooms(user()).join()

            awaitUntil { errors.isNotEmpty() }
            assertEquals(OfflineConversationsRepository.SyncError(ACCOUNT_ID, unauthorized), errors.first())
            verify(network, times(1)).getRooms(any(), any(), any(), anyOrNull())
            collector.cancel()
        }

    private fun stubCatchUpRoom() {
        wheneverBlocking { chatMessageSyncer.catchUpRoom(any(), any(), anyOrNull(), any()) }
            .thenReturn(ChatMessageSyncer.SyncOutcome(persistedNewMessages = false, newestPersistedMessageId = null))
    }

    private suspend fun awaitUntil(timeoutMillis: Long = AWAIT_TIMEOUT_MILLIS, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition()) {
            if (System.currentTimeMillis() - start > timeoutMillis) {
                throw AssertionError("Condition not met within $timeoutMillis ms")
            }
            delay(POLL_INTERVAL_MILLIS)
        }
    }

    @Test
    fun `a delta that drops a room does not advance the modified-since watermark`() =
        runBlocking {
            val room = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0)
            // a room refresh wrote the entry after the delta was requested, so the merge drops the room
            wheneverBlocking { conversationListUpdater.preservePendingLocalState(any(), any(), any(), any()) }
                .thenReturn(emptyList())
            whenever(network.getRooms(any(), any(), any(), anyOrNull()))
                .thenReturn(Observable.just(RoomListResult(listOf(room), modifiedBefore = 5000, wasDelta = true)))

            repository.syncRooms(user())

            // the dropped room was never written, so the next delta must still cover it
            verify(arbitraryStorageManager, never()).storeStorageSetting(
                eq(ACCOUNT_ID),
                eq("conversation_list_modified_since"),
                any(),
                any()
            )
        }

    @Test
    fun `a full sync whose deletion of a room was suppressed forces the next sync to be full`() =
        runBlocking {
            val stored = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0).asEntity(ACCOUNT_ID)
            stubStoredConversations(stored)
            // the room was refreshed after the sync was requested, so the sync must not delete it
            wheneverBlocking { conversationListUpdater.hasNewerWrite(any(), any()) }.thenReturn(true)
            val otherRoom = conversation(token = "roomB", lastActivity = 5, unreadMessages = 0)
            whenever(network.getRooms(any(), any(), any(), anyOrNull()))
                .thenReturn(Observable.just(RoomListResult(listOf(otherRoom), modifiedBefore = 5000, wasDelta = false)))

            repository.syncRooms(user())

            // the response did not fully land, so the next sync must fetch the whole list again
            verify(arbitraryStorageManager).storeStorageSetting(
                ACCOUNT_ID,
                "conversation_list_modified_since",
                null,
                ""
            )
        }

    @Test
    fun `a room whose response kept the stored preview is requested again`() =
        runBlocking<Unit> {
            val response = conversation(token = ROOM_TOKEN, lastActivity = 9, unreadMessages = 0)
            // the stored preview came from a later write, so the merge keeps it instead of the response's
            wheneverBlocking { conversationListUpdater.preservePendingLocalState(any(), any(), any(), any()) }
                .thenReturn(listOf(response.asEntity(ACCOUNT_ID).copy(lastActivity = 5)))
            whenever(network.getRooms(any(), any(), any(), anyOrNull()))
                .thenReturn(Observable.just(RoomListResult(listOf(response), modifiedBefore = 5000, wasDelta = false)))

            repository.syncRooms(user())

            verify(chatNetworkDataSource, timeout(2000)).getRoom(any(), eq(ROOM_TOKEN))
        }

    @Test
    fun `a response with a lower activity that was applied is not requested again`() =
        runBlocking<Unit> {
            // the last message was deleted: the server's lower activity is legitimate
            val response = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0)
            wheneverBlocking { conversationListUpdater.preservePendingLocalState(any(), any(), any(), any()) }
                .thenReturn(listOf(response.asEntity(ACCOUNT_ID)))
            whenever(network.getRooms(any(), any(), any(), anyOrNull()))
                .thenReturn(Observable.just(RoomListResult(listOf(response), modifiedBefore = 5000, wasDelta = false)))

            repository.syncRooms(user())

            verify(chatNetworkDataSource, after(500).never()).getRoom(any(), any())
        }

    @Test
    fun `a getRoom response that kept the stored preview is requested again`() =
        runBlocking<Unit> {
            val stored = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0).asEntity(ACCOUNT_ID)
            stubStoredConversations(stored)
            val response = conversation(token = ROOM_TOKEN, lastActivity = 9, unreadMessages = 0)
            // the stored preview came from a later write, so the merge keeps it instead of the response's
            wheneverBlocking { conversationListUpdater.preservePendingLocalState(any(), any(), any(), any()) }
                .thenReturn(listOf(response.asEntity(ACCOUNT_ID).copy(lastActivity = 5)))
            wheneverBlocking { chatNetworkDataSource.getRoom(any(), any()) }.thenReturn(
                ConversationModel.mapToConversationModel(response, user())
            )

            repository.getRoom(user(), ROOM_TOKEN).join()

            verify(chatNetworkDataSource, timeout(AWAIT_TIMEOUT_MILLIS).times(2)).getRoom(any(), eq(ROOM_TOKEN))
        }

    @Test
    fun `a getRoom response whose preview was applied is not requested again`() =
        runBlocking<Unit> {
            // the last message was deleted: the server's lower activity is legitimate
            val response = conversation(token = ROOM_TOKEN, lastActivity = 5, unreadMessages = 0)
            wheneverBlocking { conversationListUpdater.preservePendingLocalState(any(), any(), any(), any()) }
                .thenReturn(listOf(response.asEntity(ACCOUNT_ID)))
            wheneverBlocking { chatNetworkDataSource.getRoom(any(), any()) }.thenReturn(
                ConversationModel.mapToConversationModel(response, user())
            )

            repository.getRoom(user(), ROOM_TOKEN).join()

            verify(chatNetworkDataSource, after(500)).getRoom(any(), eq(ROOM_TOKEN))
        }

    @Test
    fun `a conversation that arrives while the request is in flight is not treated as left`() =
        runBlocking {
            val known = conversation(token = "known", lastActivity = 5, unreadMessages = 0).asEntity(ACCOUNT_ID)
            val arrivedDuringRequest =
                conversation(token = "arrived", lastActivity = 5, unreadMessages = 0).asEntity(ACCOUNT_ID)
            wheneverBlocking { dao.getConversationIdsForUser(ACCOUNT_ID) }.thenReturn(listOf(known.internalId))
            whenever(dao.getConversationsForUser(ACCOUNT_ID))
                .thenReturn(flowOf(listOf(known, arrivedDuringRequest)))
            val stillOnServer = conversation(token = "server", lastActivity = 5, unreadMessages = 0)
            whenever(network.getRooms(any(), any(), any(), anyOrNull())).thenReturn(roomList(listOf(stillOnServer)))

            repository.getRooms(user()).join()

            verifyBlocking(dao) { syncConversationsForUser(eq(ACCOUNT_ID), any(), eq(listOf(known.internalId))) }
        }

    /**
     * Stubs both reads the sync makes of the conversations table: the rows it merges against, and
     * the ids it takes before the request to know which conversations the response can speak about.
     */
    private fun stubStoredConversations(vararg stored: ConversationEntity) {
        whenever(dao.getConversationsForUser(ACCOUNT_ID)).thenReturn(flowOf(stored.toList()))
        wheneverBlocking { dao.getConversationIdsForUser(ACCOUNT_ID) }.thenReturn(stored.map { it.internalId })
    }

    private fun user(withKeepNotificationsCapability: Boolean = true): User {
        val features = if (withKeepNotificationsCapability) {
            listOf(SpreedFeatures.CHAT_KEEP_NOTIFICATIONS.value)
        } else {
            emptyList()
        }
        return User(
            id = ACCOUNT_ID,
            userId = "me",
            username = "me",
            baseUrl = BASE_URL,
            token = "app-password",
            capabilities = CapabilitiesDto().apply {
                spreedCapability = SpreedCapabilityDto().apply { this.features = features }
            }
        )
    }

    private fun conversation(
        token: String,
        lastActivity: Long,
        unreadMessages: Int,
        lastReadMessage: Int = 0
    ): ConversationDto =
        ConversationDto(
            token = token,
            lastActivity = lastActivity,
            unreadMessages = unreadMessages,
            lastReadMessage = lastReadMessage
        )

    companion object {
        private const val ACCOUNT_ID = 1L
        private const val OTHER_ACCOUNT_ID = 2L
        private const val BASE_URL = "https://server.example.com"
        private const val ROOM_TOKEN = "room1"
        private const val AFTER_DELAY_MILLIS = 300L
        private const val AWAIT_TIMEOUT_MILLIS = 2000L
        private const val POLL_INTERVAL_MILLIS = 50L
        private const val COLLECTOR_STARTUP_MILLIS = 100L
        private const val ROOM_LIST_TIMEOUT_MILLIS = 1000L
        private const val HTTP_UNAUTHORIZED = 401
    }
}

private fun roomList(conversations: List<ConversationDto>): Observable<RoomListResult> =
    Observable.just(RoomListResult(conversations, modifiedBefore = null, wasDelta = false))
