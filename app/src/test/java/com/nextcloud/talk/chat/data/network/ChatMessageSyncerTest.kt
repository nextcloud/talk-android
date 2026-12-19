/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.data.network

import android.database.sqlite.SQLiteConstraintException
import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.chat.domain.ChatPullResult
import com.nextcloud.talk.conversationlist.data.network.ConversationListUpdater
import com.nextcloud.talk.data.database.dao.ChatBlocksDao
import com.nextcloud.talk.data.database.dao.ChatMessagesDao
import com.nextcloud.talk.data.database.dao.ConversationsDao
import com.nextcloud.talk.data.database.model.ChatBlockEntity
import com.nextcloud.talk.data.database.model.ChatMessageEntity
import com.nextcloud.talk.data.network.NetworkMonitor
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.json.capabilities.CapabilitiesDto
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.chat.ChatMessageDto
import com.nextcloud.talk.models.json.chat.ChatMessageMetaDataDto
import com.nextcloud.talk.models.json.chat.ChatOCS
import com.nextcloud.talk.models.json.chat.ChatOverall
import com.nextcloud.talk.utils.CapabilitiesUtil
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyBlocking
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.mockito.kotlin.wheneverBlocking
import retrofit2.Response

@Suppress("TooManyFunctions", "LargeClass")
class ChatMessageSyncerTest {

    private val chatDao: ChatMessagesDao = mock()
    private val chatBlocksDao: ChatBlocksDao = mock()
    private val conversationsDao: ConversationsDao = mock()
    private val network: ChatNetworkDataSource = mock()
    private val networkMonitor: NetworkMonitor = mock()

    private lateinit var syncer: ChatMessageSyncer

    @Before
    fun setUp() {
        val conversationListUpdater = ConversationListUpdater(chatDao, chatBlocksDao, conversationsDao)
        syncer = ChatMessageSyncer(chatDao, chatBlocksDao, network, networkMonitor, conversationListUpdater)
        whenever(networkMonitor.isOnline).thenReturn(MutableStateFlow(true))
        whenever(conversationsDao.getConversationForUser(any(), any())).thenReturn(flowOf(null))
    }

    @Test
    fun `buildFieldMap keeps push notifications when markNotificationsAsRead is false`() {
        val fieldMap = syncer.buildFieldMap(
            lookIntoFuture = true,
            timeout = 0,
            includeLastKnown = false,
            lastKnown = 42,
            markNotificationsAsRead = false
        )

        assertEquals(0, fieldMap["markNotificationsAsRead"])
        assertEquals(0, fieldMap["setReadMarker"])
        assertEquals(1, fieldMap["lookIntoFuture"])
        assertEquals(42, fieldMap["lastKnownMessageId"])
    }

    @Test
    fun `buildFieldMap omits markNotificationsAsRead by default`() {
        val fieldMap = syncer.buildFieldMap(
            lookIntoFuture = false,
            timeout = 0,
            includeLastKnown = true,
            lastKnown = null
        )

        assertFalse(fieldMap.containsKey("markNotificationsAsRead"))
        assertFalse(fieldMap.containsKey("prefetch"))
        assertFalse(fieldMap.containsKey("lastKnownMessageId"))
        assertEquals(0, fieldMap["setReadMarker"])
        assertEquals(1, fieldMap["includeLastKnown"])
    }

    @Test
    fun `buildFieldMap marks the request as a prefetch when asked`() {
        val fieldMap = syncer.buildFieldMap(
            lookIntoFuture = true,
            timeout = 0,
            includeLastKnown = false,
            lastKnown = 42,
            prefetch = true
        )

        assertEquals(1, fieldMap["prefetch"])
    }

    @Test
    fun `catchUpRoom marks its request as a prefetch`() =
        runTest {
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(42L)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(listOf(block(oldest = 10, newest = 42))))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(43))))

            syncer.catchUpRoom(target())

            val fieldMapCaptor = argumentCaptor<HashMap<String, Int>>()
            verifyBlocking(network) { pullChatMessages(eq(CREDENTIALS), eq(CHAT_URL), fieldMapCaptor.capture()) }
            assertEquals(1, fieldMapCaptor.firstValue["prefetch"])
        }

    @Test
    fun `a fetch for a chat the user is reading is not marked as a prefetch`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(listOf(block(oldest = 10, newest = 42))))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(43))))

            syncer.tryCloseBacklog(target(), fromMessageId = 42L)

            val fieldMapCaptor = argumentCaptor<HashMap<String, Int>>()
            verifyBlocking(network) { pullChatMessages(eq(CREDENTIALS), eq(CHAT_URL), fieldMapCaptor.capture()) }
            assertFalse(fieldMapCaptor.firstValue.containsKey("prefetch"))
        }

    @Test
    fun `catchUpRoom skips when the server turned preloading off`() =
        runTest {
            val outcome = syncer.catchUpRoom(target(user(preloadChat = false)))

            assertFalse(outcome.persistedNewMessages)
            verifyNoInteractions(network)
        }

    @Test
    fun `catchUpRoom preloads when the server does not report the setting`() =
        runTest {
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(42L)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(listOf(block(oldest = 10, newest = 42))))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(43))))

            val outcome = syncer.catchUpRoom(target(user(preloadChat = null)))

            assertTrue(outcome.persistedNewMessages)
        }

    /**
     * Only an explicit false turns preloading off, so a server that says nothing about it allows
     * it. Asserted on the capability itself rather than through [ChatMessageSyncer.catchUpRoom],
     * which skips a user with no capabilities at the earlier `chat-keep-notifications` guard and
     * so never reaches this one.
     */
    @Test
    fun `a server that says nothing about preloading still allows it`() {
        assertTrue(CapabilitiesUtil.isChatPreloadAllowed(null))
        assertTrue(CapabilitiesUtil.isChatPreloadAllowed(SpreedCapabilityDto()))
        assertTrue(CapabilitiesUtil.isChatPreloadAllowed(SpreedCapabilityDto().apply { config = hashMapOf() }))
    }

    @Test
    fun `catchUpRoom preloads when the server allows it explicitly`() =
        runTest {
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(42L)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(listOf(block(oldest = 10, newest = 42))))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(43))))

            val outcome = syncer.catchUpRoom(target(user(preloadChat = true)))

            assertTrue(outcome.persistedNewMessages)
        }

    @Test
    fun `catchUpRoom skips without chat-keep-notifications capability`() =
        runTest {
            val outcome = syncer.catchUpRoom(target(user(withKeepNotificationsCapability = false)))

            assertFalse(outcome.persistedNewMessages)
            // a missing capability is not retryable, so the skip must not count as failure
            assertFalse(outcome.syncFailed)
            verifyNoInteractions(network)
        }

    @Test
    fun `catchUpRoom keeps the requested limit when a pull attempt fails`() =
        runTest {
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(0L)
            var pullCount = 0
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }.doSuspendableAnswer {
                pullCount++
                if (pullCount == 1) throw IOException("connection reset")
                Response.success(overall(message(1), message(2)))
            }

            val outcome = syncer.catchUpRoom(target(), limit = REQUESTED_LIMIT)

            assertTrue(outcome.persistedNewMessages)
            assertEquals(2, pullCount)

            val fieldMapCaptor = argumentCaptor<HashMap<String, Int>>()
            verifyBlocking(network, times(2)) {
                pullChatMessages(eq(CREDENTIALS), eq(CHAT_URL), fieldMapCaptor.capture())
            }
            // a retry must not shrink the page, otherwise a flaky connection leaves a stub block
            assertEquals(REQUESTED_LIMIT, fieldMapCaptor.lastValue["limit"])
        }

    @Test
    fun `pullMessagesFlow does not retry a failed request once retrying is not allowed`() =
        runTest {
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .doSuspendableAnswer { throw IOException("connection reset") }

            val result = syncer.pullMessagesFlow(target(), HashMap(), canRetry = { false }).first()

            assertTrue(result is ChatPullResult.Error)
            verifyBlocking(network, times(1)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `pullMessagesFlow does not retry without backoff when retrying becomes allowed again right away`() =
        runTest {
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .doSuspendableAnswer { throw IOException("connection reset") }
            // not allowed right after the failure, e.g. paused, and allowed again a moment later, e.g. resumed
            val answers = mutableListOf(false, true)

            val result = syncer.pullMessagesFlow(target(), HashMap(), canRetry = { answers.removeAt(0) }).first()

            assertTrue(result is ChatPullResult.Error)
            verifyBlocking(network, times(1)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `pullMessagesFlow does not send the retry when retrying is no longer allowed after the backoff`() =
        runTest {
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .doSuspendableAnswer { throw IOException("connection reset") }
            // allowed right after the failure, no longer allowed once the backoff has passed
            val answers = mutableListOf(true, false)

            val result = syncer.pullMessagesFlow(target(), HashMap(), canRetry = { answers.removeAt(0) }).first()

            assertTrue(result is ChatPullResult.Error)
            verifyBlocking(network, times(1)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `catchUpRoom marks the sync as failed when the server request errors`() =
        runTest {
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(42L)
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.error(HTTP_INTERNAL_SERVER_ERROR, "".toResponseBody()))

            val outcome = syncer.catchUpRoom(target())

            assertFalse(outcome.persistedNewMessages)
            assertTrue(outcome.syncFailed)
        }

    @Test
    fun `catchUpRoom delta-fetches from the newest cached message when a chat block exists`() =
        runTest {
            val existingBlock = block(oldest = 10, newest = 42)
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(42L)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(listOf(existingBlock)))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(43), message(44))))

            val outcome = syncer.catchUpRoom(target())

            assertTrue(outcome.persistedNewMessages)
            assertEquals(44L, outcome.newestPersistedMessageId)
            assertEquals(43L, outcome.oldestPersistedMessageId)
            assertEquals(2, outcome.persistedMessageCount)

            val fieldMapCaptor = argumentCaptor<HashMap<String, Int>>()
            verifyBlocking(network) { pullChatMessages(eq(CREDENTIALS), eq(CHAT_URL), fieldMapCaptor.capture()) }
            assertEquals(1, fieldMapCaptor.firstValue["lookIntoFuture"])
            assertEquals(42, fieldMapCaptor.firstValue["lastKnownMessageId"])
            assertEquals(0, fieldMapCaptor.firstValue["markNotificationsAsRead"])

            val blockCaptor = argumentCaptor<ChatBlockEntity>()
            verifyBlocking(chatBlocksDao) { upsertAndMergeConnectedChatBlocks(blockCaptor.capture()) }
            assertEquals(10L, blockCaptor.firstValue.oldestMessageId)
            assertEquals(44L, blockCaptor.firstValue.newestMessageId)
        }

    @Test
    fun `catchUpRoom fetches the newest messages and creates the first block for a never-opened room`() =
        runTest {
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(0L)
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(1), message(2), message(3))))

            val outcome = syncer.catchUpRoom(target())

            assertTrue(outcome.persistedNewMessages)
            assertEquals(3L, outcome.newestPersistedMessageId)
            assertEquals(1L, outcome.oldestPersistedMessageId)
            assertEquals(3, outcome.persistedMessageCount)

            val fieldMapCaptor = argumentCaptor<HashMap<String, Int>>()
            verifyBlocking(network) { pullChatMessages(eq(CREDENTIALS), eq(CHAT_URL), fieldMapCaptor.capture()) }
            assertEquals(0, fieldMapCaptor.firstValue["lookIntoFuture"])
            assertEquals(1, fieldMapCaptor.firstValue["includeLastKnown"])
            assertFalse(fieldMapCaptor.firstValue.containsKey("lastKnownMessageId"))
            assertEquals(0, fieldMapCaptor.firstValue["markNotificationsAsRead"])

            val blockCaptor = argumentCaptor<ChatBlockEntity>()
            verifyBlocking(chatBlocksDao) { upsertAndMergeConnectedChatBlocks(blockCaptor.capture()) }
            assertEquals(1L, blockCaptor.firstValue.oldestMessageId)
            assertEquals(3L, blockCaptor.firstValue.newestMessageId)
        }

    @Test
    fun `catchUpRoom anchors the initial fetch at the last read message for a large unread backlog`() =
        runTest {
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(0L)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(emptyList()))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(
                    // anchored page including the last read message 10 itself
                    Response.success(overall(message(10), message(11))),
                    // backlog rounds until the server returns fewer messages than the limit
                    Response.success(overall(message(12), message(13))),
                    Response.success(overall(message(14)))
                )

            val outcome = syncer.catchUpRoom(target(), limit = 2, lastReadMessage = 10, unreadMessages = 4)

            assertTrue(outcome.persistedNewMessages)
            assertEquals(5, outcome.persistedMessageCount)
            assertEquals(10L, outcome.oldestPersistedMessageId)
            assertEquals(14L, outcome.newestPersistedMessageId)

            val fieldMapCaptor = argumentCaptor<HashMap<String, Int>>()
            verifyBlocking(network, times(3)) { pullChatMessages(any(), any(), fieldMapCaptor.capture()) }
            val anchoredFieldMap = fieldMapCaptor.firstValue
            assertEquals(1, anchoredFieldMap["lookIntoFuture"])
            assertEquals(1, anchoredFieldMap["includeLastKnown"])
            assertEquals(10, anchoredFieldMap["lastKnownMessageId"])
            assertEquals(0, anchoredFieldMap["markNotificationsAsRead"])
        }

    @Test
    fun `catchUpRoom keeps the newest-messages fetch for a backlog smaller than one page`() =
        runTest {
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(0L)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(emptyList()))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(9), message(10), message(11))))

            syncer.catchUpRoom(target(), limit = 3, lastReadMessage = 10, unreadMessages = 1)

            val fieldMapCaptor = argumentCaptor<HashMap<String, Int>>()
            verifyBlocking(network) { pullChatMessages(any(), any(), fieldMapCaptor.capture()) }
            assertEquals(0, fieldMapCaptor.firstValue["lookIntoFuture"])
            assertEquals(1, fieldMapCaptor.firstValue["includeLastKnown"])
            assertFalse(fieldMapCaptor.firstValue.containsKey("lastKnownMessageId"))
        }

    @Test
    fun `catchUpRoom keeps the newest-messages fetch for a backlog too large to close`() =
        runTest {
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(0L)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(emptyList()))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(999), message(1000))))

            // MAX_BACKLOG_ROUNDS (5) * limit (2) = 10 closable messages, backlog is 11
            syncer.catchUpRoom(target(), limit = 2, lastReadMessage = 10, unreadMessages = 11)

            val fieldMapCaptor = argumentCaptor<HashMap<String, Int>>()
            verifyBlocking(network) { pullChatMessages(any(), any(), fieldMapCaptor.capture()) }
            assertEquals(0, fieldMapCaptor.firstValue["lookIntoFuture"])
            assertFalse(fieldMapCaptor.firstValue.containsKey("lastKnownMessageId"))
        }

    @Test
    fun `catchUpRoom coalesces a burst of calls for the same room into two fetches`() =
        runTest {
            val existingBlock = block(oldest = 10, newest = 42)
            whenever(chatBlocksDao.getNewestMessageIdFromChatBlocks(INTERNAL_CONVERSATION_ID, null))
                .thenReturn(42L)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(listOf(existingBlock)))

            val firstFetchStarted = CompletableDeferred<Unit>()
            val firstFetchReleased = CompletableDeferred<Unit>()
            var pullCount = 0
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }.doSuspendableAnswer {
                pullCount++
                if (pullCount == 1) {
                    firstFetchStarted.complete(Unit)
                    firstFetchReleased.await()
                }
                Response.success(overall(message(43), message(44)))
            }

            val firstCall = launch { syncer.catchUpRoom(target()) }
            firstFetchStarted.await()
            assertEquals("first fetch must be in flight", 1, pullCount)

            // a second and third call while the first fetch is in flight must not fetch in
            // parallel — they only mark a rerun for the running catch-up
            val secondOutcome = syncer.catchUpRoom(target())
            val thirdOutcome = syncer.catchUpRoom(target())
            assertFalse(secondOutcome.persistedNewMessages)
            assertFalse(thirdOutcome.persistedNewMessages)
            assertEquals(1, pullCount)

            firstFetchReleased.complete(Unit)
            firstCall.join()

            // the running catch-up re-fetched exactly once for the whole burst
            verifyBlocking(network, times(2)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `pullAndPersistMessages extends the queried block and delegates the merge to the dao`() =
        runTest {
            val blockOfQueriedMessage = block(oldest = 3, newest = 44)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(listOf(blockOfQueriedMessage)))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(43), message(44))))

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = true,
                timeout = 0,
                includeLastKnown = false,
                lastKnown = 42
            )
            syncer.pullAndPersistMessages(target(), fieldMap)

            // merging with other overlapping blocks happens atomically inside the dao, the syncer
            // only hands over the fetched range extended down to the queried block's oldest id
            val blockCaptor = argumentCaptor<ChatBlockEntity>()
            verifyBlocking(chatBlocksDao) { upsertAndMergeConnectedChatBlocks(blockCaptor.capture()) }
            assertEquals(3L, blockCaptor.firstValue.oldestMessageId)
            assertEquals(44L, blockCaptor.firstValue.newestMessageId)
        }

    @Test
    fun `pullAndPersistMessages still writes the chat block when the caller is cancelled while persisting`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(emptyList()))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(43))))
            val persistStarted = CompletableDeferred<Unit>()
            val finishPersist = CompletableDeferred<Unit>()
            wheneverBlocking { chatDao.upsertChatMessagesAndDeleteTemp(any(), any()) }.doSuspendableAnswer {
                persistStarted.complete(Unit)
                finishPersist.await()
            }

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = true,
                timeout = 0,
                includeLastKnown = false,
                lastKnown = 42
            )
            val pull = launch { syncer.pullAndPersistMessages(target(), fieldMap) }
            persistStarted.await()
            pull.cancel()
            finishPersist.complete(Unit)
            pull.join()

            // persisted messages without a chat block covering them would leave a gap in the chat
            verifyBlocking(chatBlocksDao) { upsertAndMergeConnectedChatBlocks(any()) }
        }

    @Test
    fun `pullAndPersistMessages skips the block update when nothing was persisted`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(emptyList()))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(43))))
            wheneverBlocking { chatDao.upsertChatMessagesAndDeleteTemp(any(), any()) }
                .thenThrow(SQLiteConstraintException())

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = true,
                timeout = 0,
                includeLastKnown = false,
                lastKnown = 42
            )
            val outcome = syncer.pullAndPersistMessages(target(), fieldMap)

            assertFalse(outcome.persistedNewMessages)
            assertNull(outcome.newestPersistedMessageId)
            verifyBlocking(chatBlocksDao, never()) { upsertAndMergeConnectedChatBlocks(any()) }
        }

    @Test
    fun `incoming thread messages are reported`() =
        runTest {
            val events = CountingEvents()
            val threadReply = message(43).apply {
                hasThread = true
                threadId = 40
            }

            syncer.persistChatMessagesAndHandleSystemMessages(
                target(),
                listOf(message(42), threadReply),
                emitOnIncoming = true,
                events = events
            )

            assertEquals(1, events.incomingThreadMessages)
            assertEquals(listOf(43L), events.lastThreadMessages.map { it.id })
        }

    @Test
    fun `the quote of a private reply is stored in the conversation of the reply`() =
        runTest {
            val quote = message(42).apply {
                token = SOURCE_ROOM_TOKEN
                referenceId = "source-reference"
                metaData = ChatMessageMetaDataDto(
                    replyToMessageId = 7,
                    replyToConversationToken = SOURCE_ROOM_TOKEN,
                    replyToConversationName = "Project"
                )
            }
            val reply = message(43).apply { parentMessage = quote }

            syncer.persistChatMessagesAndHandleSystemMessages(target(), listOf(reply))

            val stored = argumentCaptor<ChatMessageEntity>()
            verify(chatDao).upsertChatMessageKeepingThreadData(stored.capture())
            assertEquals("$INTERNAL_CONVERSATION_ID@42", stored.firstValue.internalId)
            assertEquals(INTERNAL_CONVERSATION_ID, stored.firstValue.internalConversationId)
            assertEquals(ROOM_TOKEN, stored.firstValue.token)
            assertNull(stored.firstValue.referenceId)
            assertEquals(SOURCE_ROOM_TOKEN, stored.firstValue.replyToConversationToken)
            assertEquals("Project", stored.firstValue.replyToConversationName)
            assertEquals(7L, stored.firstValue.replyToMessageId)
        }

    @Test
    fun `the quote of a private reply expires with the reply, not with the quoted message`() =
        runTest {
            val quote = message(42).apply {
                token = SOURCE_ROOM_TOKEN
                expirationTimestamp = 1000
                metaData = ChatMessageMetaDataDto(replyToConversationToken = SOURCE_ROOM_TOKEN)
            }
            val reply = message(43).apply {
                parentMessage = quote
                expirationTimestamp = 0
            }

            syncer.persistChatMessagesAndHandleSystemMessages(target(), listOf(reply))

            val stored = argumentCaptor<ChatMessageEntity>()
            verify(chatDao).upsertChatMessageKeepingThreadData(stored.capture())
            assertEquals(0, stored.firstValue.expirationTimestamp)
        }

    @Test
    fun `an incomplete quote of a private reply is skipped without aborting the sync`() =
        runTest {
            val quote = message(42).apply {
                token = SOURCE_ROOM_TOKEN
                actorId = null
                metaData = ChatMessageMetaDataDto(replyToConversationToken = SOURCE_ROOM_TOKEN)
            }
            val reply = message(43).apply { parentMessage = quote }

            val persisted = syncer.persistChatMessagesAndHandleSystemMessages(target(), listOf(reply))

            assertEquals(listOf(43L), persisted.map { it.id })
            verify(chatDao, never()).upsertChatMessageKeepingThreadData(any())
        }

    @Test
    fun `the parent of a reply in the same conversation is not stored with the reply`() =
        runTest {
            val reply = message(43).apply { parentMessage = message(42) }

            syncer.persistChatMessagesAndHandleSystemMessages(target(), listOf(reply))

            verify(chatDao, never()).upsertChatMessageKeepingThreadData(any())
        }

    @Test
    fun `incoming messages outside of threads are not reported as thread messages`() =
        runTest {
            val events = CountingEvents()

            syncer.persistChatMessagesAndHandleSystemMessages(
                target(),
                listOf(message(42), message(43)),
                emitOnIncoming = true,
                events = events
            )

            assertEquals(0, events.incomingThreadMessages)
        }

    @Test
    fun `older thread messages are not reported as incoming`() =
        runTest {
            val events = CountingEvents()
            val threadReply = message(43).apply {
                hasThread = true
                threadId = 40
            }

            syncer.persistChatMessagesAndHandleSystemMessages(
                target(),
                listOf(threadReply),
                emitOnIncoming = false,
                events = events
            )

            assertEquals(0, events.incomingThreadMessages)
        }

    @Test
    fun `pullAndPersistMessages treats not modified as no new messages`() =
        runTest {
            val rawResponse = okhttp3.Response.Builder()
                .request(Request.Builder().url(CHAT_URL).build())
                .protocol(Protocol.HTTP_1_1)
                .code(HTTP_NOT_MODIFIED)
                .message("Not Modified")
                .build()
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.error("".toResponseBody(), rawResponse))
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(emptyList()))

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = true,
                timeout = 0,
                includeLastKnown = false,
                lastKnown = 42
            )
            val outcome = syncer.pullAndPersistMessages(target(), fieldMap)

            assertFalse(outcome.persistedNewMessages)
            verifyBlocking(chatDao, never()) { upsertChatMessagesAndDeleteTemp(any(), any()) }
        }

    @Test
    fun `tryCloseBacklog loops until the server returns fewer messages than the limit`() =
        runTest {
            val existingBlock = block(oldest = 10, newest = 42)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(listOf(existingBlock)))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(
                    Response.success(overall(message(43), message(44))),
                    Response.success(overall(message(45)))
                )

            val outcome = syncer.tryCloseBacklog(target(), fromMessageId = 42, limit = 2)

            assertTrue(outcome.persistedNewMessages)
            assertEquals(3, outcome.persistedMessageCount)
            assertEquals(43L, outcome.oldestPersistedMessageId)
            assertEquals(45L, outcome.newestPersistedMessageId)

            val fieldMapCaptor = argumentCaptor<HashMap<String, Int>>()
            verifyBlocking(network, times(2)) { pullChatMessages(any(), any(), fieldMapCaptor.capture()) }
            assertEquals(42, fieldMapCaptor.firstValue["lastKnownMessageId"])
            assertEquals(44, fieldMapCaptor.secondValue["lastKnownMessageId"])
        }

    @Test
    fun `tryCloseBacklog falls back to the newest messages when the backlog persists`() =
        runTest {
            val existingBlock = block(oldest = 10, newest = 42)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(listOf(existingBlock)))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(
                    Response.success(overall(message(43))),
                    Response.success(overall(message(44))),
                    Response.success(overall(message(45))),
                    Response.success(overall(message(46))),
                    Response.success(overall(message(47))),
                    Response.success(overall(message(100)))
                )

            val outcome = syncer.tryCloseBacklog(target(), fromMessageId = 42, limit = 1)

            // the reported range is the fallback's own — it must not be merged with the backlog
            // rounds' range, since the fallback lands in a separate, disconnected chat block
            assertTrue(outcome.persistedNewMessages)
            assertEquals(1, outcome.persistedMessageCount)
            assertEquals(100L, outcome.oldestPersistedMessageId)
            assertEquals(100L, outcome.newestPersistedMessageId)

            val fieldMapCaptor = argumentCaptor<HashMap<String, Int>>()
            verifyBlocking(network, times(6)) { pullChatMessages(any(), any(), fieldMapCaptor.capture()) }
            // the last request is the fallback: newest messages with includeLastKnown, no anchor
            val fallbackFieldMap = fieldMapCaptor.allValues.last()
            assertEquals(0, fallbackFieldMap["lookIntoFuture"])
            assertEquals(1, fallbackFieldMap["includeLastKnown"])
            assertFalse(fallbackFieldMap.containsKey("lastKnownMessageId"))
        }

    @Test
    fun `http pulls record the insurance anchor but signaling persists do not`() =
        runTest {
            val existingBlock = block(oldest = 10, newest = 42)
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(listOf(existingBlock)))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(message(43), message(44))))

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = true,
                timeout = 0,
                includeLastKnown = false,
                lastKnown = 42
            )
            syncer.pullAndPersistMessages(target(), fieldMap)

            assertEquals(44L, syncer.lastHttpSyncedMessageId(INTERNAL_CONVERSATION_ID, null))

            // a message delivered via signaling must NOT move the anchor: the insurance request
            // has to verify the signaling assumption and needs the last HTTP-synced id for that
            syncer.persistChatMessagesAndHandleSystemMessages(target(), listOf(message(50)))

            assertEquals(44L, syncer.lastHttpSyncedMessageId(INTERNAL_CONVERSATION_ID, null))
        }

    @Test
    fun `an empty lookIntoFuture response confirms the queried anchor`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(emptyList()))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall()))

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = true,
                timeout = 0,
                includeLastKnown = false,
                lastKnown = 42
            )
            syncer.pullAndPersistMessages(target(), fieldMap)

            assertEquals(42L, syncer.lastHttpSyncedMessageId(INTERNAL_CONVERSATION_ID, null))
        }

    @Test
    fun `an empty newest-messages response anchors the insurance requests at 0`() =
        runTest {
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall()))

            syncer.initialCatchUp(target())

            assertEquals(0L, syncer.lastHttpSyncedMessageId(INTERNAL_CONVERSATION_ID, null))
        }

    @Test
    fun `a not modified newest-messages response anchors the insurance requests at 0`() =
        runTest {
            val rawResponse = okhttp3.Response.Builder()
                .request(Request.Builder().url(CHAT_URL).build())
                .protocol(Protocol.HTTP_1_1)
                .code(HTTP_NOT_MODIFIED)
                .message("Not Modified")
                .build()
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.error("".toResponseBody(), rawResponse))

            syncer.initialCatchUp(target())

            assertEquals(0L, syncer.lastHttpSyncedMessageId(INTERNAL_CONVERSATION_ID, null))
        }

    @Test
    fun `an empty response for older history does not anchor the insurance requests`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(INTERNAL_CONVERSATION_ID, null, 42L))
                .thenReturn(flowOf(emptyList()))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall()))

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = false,
                timeout = 0,
                includeLastKnown = false,
                lastKnown = 42
            )
            syncer.pullAndPersistMessages(target(), fieldMap)

            assertNull(syncer.lastHttpSyncedMessageId(INTERNAL_CONVERSATION_ID, null))
        }

    @Test
    fun `pullUntilVisibleMessage returns after the first round when it already has a visible message`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(emptyList()))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(Response.success(overall(reactionMessage(49), message(48))))

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = false,
                timeout = 0,
                includeLastKnown = true,
                lastKnown = 50,
                limit = 2
            )
            val outcome = syncer.pullUntilVisibleMessage(target(), fieldMap)

            assertTrue(outcome.persistedNewMessages)
            assertEquals(48L, outcome.newestPersistedMessage?.id)
            verifyBlocking(network, times(1)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `pullUntilVisibleMessage keeps paging older until a page has a visible message`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(emptyList()))
            // fieldMap is mutated and reused between rounds, so snapshot it per call instead of
            // relying on argumentCaptor, which would otherwise see every round's final mutation
            val requestedFieldMaps = mutableListOf<Map<String, Int>>()
            var pullCount = 0
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }.doSuspendableAnswer {
                requestedFieldMaps.add(HashMap(it.getArgument<HashMap<String, Int>>(2)))
                pullCount++
                if (pullCount == 1) {
                    // a burst of add/remove-reaction system messages, no real message in the page
                    Response.success(overall(reactionMessage(49), reactionMessage(48)))
                } else {
                    Response.success(overall(message(47)))
                }
            }

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = false,
                timeout = 0,
                includeLastKnown = true,
                lastKnown = 50,
                limit = 2
            )
            val outcome = syncer.pullUntilVisibleMessage(target(), fieldMap)

            assertTrue(outcome.persistedNewMessages)
            assertEquals(3, outcome.persistedMessageCount)
            assertEquals(49L, outcome.newestPersistedMessageId)
            assertEquals(47L, outcome.oldestPersistedMessageId)
            assertEquals(47L, outcome.newestPersistedMessage?.id)

            assertEquals(2, requestedFieldMaps.size)
            assertEquals(50, requestedFieldMaps[0]["lastKnownMessageId"])
            assertEquals(48, requestedFieldMaps[1]["lastKnownMessageId"])
            assertEquals(0, requestedFieldMaps[1]["includeLastKnown"])
        }

    @Test
    fun `pullUntilVisibleMessage keeps paging through a page hidden by non-reaction system messages`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(emptyList()))
            var pullCount = 0
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }.doSuspendableAnswer {
                pullCount++
                if (pullCount == 1) {
                    // THREAD_CREATED is a valid conversation-preview text (unlike reactions), but it
                    // still never gets its own bubble in the main channel view — a page made up
                    // entirely of these must not be mistaken for "found a visible message" either
                    Response.success(overall(threadCreatedMessage(49), threadCreatedMessage(48)))
                } else {
                    Response.success(overall(message(47)))
                }
            }

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = false,
                timeout = 0,
                includeLastKnown = true,
                lastKnown = 50,
                limit = 2
            )
            val outcome = syncer.pullUntilVisibleMessage(target(), fieldMap)

            assertTrue(outcome.persistedNewMessages)
            assertEquals(47L, outcome.newestPersistedMessage?.id)
            verifyBlocking(network, times(2)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `pullUntilVisibleMessage keeps paging through a page of thread replies in the main channel`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(emptyList()))
            var pullCount = 0
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }.doSuspendableAnswer {
                pullCount++
                if (pullCount == 1) {
                    // real, non-system messages, but they are replies in some other thread - a
                    // very active thread can crowd out the main channel view the same way a burst
                    // of reactions or THREAD_CREATED messages does
                    Response.success(
                        overall(threadReplyMessage(49, threadId = 10), threadReplyMessage(48, threadId = 10))
                    )
                } else {
                    Response.success(overall(message(47)))
                }
            }

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = false,
                timeout = 0,
                includeLastKnown = true,
                lastKnown = 50,
                limit = 2
            )
            // threadId = null: syncing the main channel, not a specific thread
            val outcome = syncer.pullUntilVisibleMessage(target(threadId = null), fieldMap)

            assertTrue(outcome.persistedNewMessages)
            assertEquals(47L, outcome.newestPersistedMessage?.id)
            verifyBlocking(network, times(2)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `pullUntilVisibleMessage accepts thread replies right away when syncing that thread`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(10L), any()))
                .thenReturn(flowOf(emptyList()))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(
                    Response.success(
                        overall(threadReplyMessage(49, threadId = 10), threadReplyMessage(48, threadId = 10))
                    )
                )

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = false,
                timeout = 0,
                includeLastKnown = true,
                lastKnown = 50,
                limit = 2
            )
            // threadId = 10: syncing that specific thread, so its replies are the visible content
            val outcome = syncer.pullUntilVisibleMessage(target(threadId = 10L), fieldMap)

            assertTrue(outcome.persistedNewMessages)
            assertEquals(49L, outcome.newestPersistedMessage?.id)
            verifyBlocking(network, times(1)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `pullUntilVisibleMessage does not mistake the re-fetched anchor for a newly visible message`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(emptyList()))
            // round 1 re-fetches the anchor (50, itself a real, heavily-reacted message) together
            // with a wall of reaction-only messages below it and no other real message
            var pullCount = 0
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }.doSuspendableAnswer {
                pullCount++
                if (pullCount == 1) {
                    Response.success(overall(message(50), reactionMessage(49), reactionMessage(48)))
                } else {
                    Response.success(overall(message(47)))
                }
            }

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = false,
                timeout = 0,
                includeLastKnown = true,
                lastKnown = 50,
                limit = 3
            )
            val outcome = syncer.pullUntilVisibleMessage(target(), fieldMap)

            assertTrue(outcome.persistedNewMessages)
            assertEquals(47L, outcome.newestPersistedMessage?.id)
            verifyBlocking(network, times(2)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `pullUntilVisibleMessage stops once history is exhausted even without a visible message`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(emptyList()))
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }
                .thenReturn(
                    Response.success(overall(reactionMessage(49), reactionMessage(48))),
                    Response.success(overall())
                )

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = false,
                timeout = 0,
                includeLastKnown = true,
                lastKnown = 50,
                limit = 2
            )
            val outcome = syncer.pullUntilVisibleMessage(target(), fieldMap)

            assertTrue(outcome.persistedNewMessages)
            assertEquals(2, outcome.persistedMessageCount)
            assertNull(outcome.newestPersistedMessage)
            verifyBlocking(network, times(2)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `pullUntilVisibleMessage gives up after MAX_VISIBLE_MESSAGE_ROUNDS rounds`() =
        runTest {
            whenever(chatBlocksDao.getChatBlocksContainingMessageId(eq(INTERNAL_CONVERSATION_ID), eq(null), any()))
                .thenReturn(flowOf(emptyList()))
            // An endless wall of reaction spam: every round returns another page of it, so the
            // only thing that can stop the loop is the round budget itself. Must be kept in sync
            // with MAX_VISIBLE_MESSAGE_ROUNDS (private, so not referenced directly here).
            val expectedRounds = 25
            var pullCount = 0
            wheneverBlocking { network.pullChatMessages(any(), any(), any()) }.doSuspendableAnswer {
                pullCount++
                val newest = 50L - 2 * (pullCount - 1)
                Response.success(overall(reactionMessage(newest - 1), reactionMessage(newest - 2)))
            }

            val fieldMap = syncer.buildFieldMap(
                lookIntoFuture = false,
                timeout = 0,
                includeLastKnown = true,
                lastKnown = 50,
                limit = 2
            )
            val outcome = syncer.pullUntilVisibleMessage(target(), fieldMap)

            assertTrue(outcome.persistedNewMessages)
            assertNull(outcome.newestPersistedMessage)
            assertEquals(expectedRounds * 2, outcome.persistedMessageCount)
            verifyBlocking(network, times(expectedRounds)) { pullChatMessages(any(), any(), any()) }
        }

    @Test
    fun `cleanupExpiredMessages trims block boundaries and deletes empty blocks`() =
        runTest {
            val partiallyExpiredBlock = block(oldest = 1, newest = 10)
            val fullyExpiredBlock = block(oldest = 20, newest = 30)
            wheneverBlocking { chatDao.deleteExpiredMessages(eq(INTERNAL_CONVERSATION_ID), any()) }
                .thenReturn(2)
            wheneverBlocking { chatBlocksDao.getChatBlocksForConversation(INTERNAL_CONVERSATION_ID) }
                .thenReturn(listOf(partiallyExpiredBlock, fullyExpiredBlock))
            wheneverBlocking { chatDao.getNewestMessageIdInRange(INTERNAL_CONVERSATION_ID, null, 1L, 10L) }
                .thenReturn(8L)
            wheneverBlocking { chatDao.getOldestMessageIdInRange(INTERNAL_CONVERSATION_ID, null, 1L, 10L) }
                .thenReturn(2L)
            wheneverBlocking { chatDao.getNewestMessageIdInRange(INTERNAL_CONVERSATION_ID, null, 20L, 30L) }
                .thenReturn(null)

            syncer.cleanupExpiredMessages(INTERNAL_CONVERSATION_ID)

            val blockCaptor = argumentCaptor<ChatBlockEntity>()
            verifyBlocking(chatBlocksDao) { upsertChatBlock(blockCaptor.capture()) }
            assertEquals(2L, blockCaptor.firstValue.oldestMessageId)
            assertEquals(8L, blockCaptor.firstValue.newestMessageId)

            verify(chatBlocksDao).deleteChatBlocks(listOf(fullyExpiredBlock))
        }

    @Test
    fun `cleanupExpiredMessages leaves blocks untouched when nothing expired`() =
        runTest {
            wheneverBlocking { chatDao.deleteExpiredMessages(eq(INTERNAL_CONVERSATION_ID), any()) }
                .thenReturn(0)

            syncer.cleanupExpiredMessages(INTERNAL_CONVERSATION_ID)

            verifyNoInteractions(chatBlocksDao)
        }

    private fun user(withKeepNotificationsCapability: Boolean = true, preloadChat: Boolean? = null): User {
        val features = if (withKeepNotificationsCapability) {
            listOf("chat-keep-notifications")
        } else {
            emptyList()
        }
        val chatConfig = preloadChat?.let { hashMapOf<String, Any>("mobile-preload-chat" to it) }
        return User(
            id = ACCOUNT_ID,
            userId = "me",
            username = "me",
            baseUrl = "https://server.example.com",
            capabilities = CapabilitiesDto().apply {
                spreedCapability = SpreedCapabilityDto().apply {
                    this.features = features
                    this.config = chatConfig?.let { hashMapOf("chat" to it) }
                }
            }
        )
    }

    private class CountingEvents : ChatMessageSyncer.Events {
        var incomingThreadMessages = 0
        var lastThreadMessages: List<ChatMessageDto> = emptyList()

        override suspend fun onIncomingThreadMessages(messages: List<ChatMessageDto>) {
            incomingThreadMessages++
            lastThreadMessages = messages
        }
    }

    private fun target(user: User = user(), threadId: Long? = null): ChatMessageSyncer.SyncTarget =
        ChatMessageSyncer.SyncTarget(
            user = user,
            roomToken = ROOM_TOKEN,
            threadId = threadId,
            credentials = CREDENTIALS,
            urlForChatting = CHAT_URL
        )

    private fun block(oldest: Long, newest: Long): ChatBlockEntity =
        ChatBlockEntity(
            internalConversationId = INTERNAL_CONVERSATION_ID,
            accountId = ACCOUNT_ID,
            token = ROOM_TOKEN,
            threadId = null,
            oldestMessageId = oldest,
            newestMessageId = newest,
            hasHistory = true
        )

    private fun message(id: Long): ChatMessageDto =
        ChatMessageDto(
            id = id,
            token = ROOM_TOKEN,
            actorType = "users",
            actorId = "other",
            actorDisplayName = "Other User",
            timestamp = id,
            message = "message $id",
            messageType = "comment",
            systemMessageType = ChatMessage.SystemMessageType.DUMMY
        )

    private fun reactionMessage(id: Long): ChatMessageDto =
        message(id).apply { systemMessageType = ChatMessage.SystemMessageType.REACTION }

    private fun threadCreatedMessage(id: Long): ChatMessageDto =
        message(id).apply { systemMessageType = ChatMessage.SystemMessageType.THREAD_CREATED }

    private fun threadReplyMessage(id: Long, threadId: Long): ChatMessageDto =
        message(id).apply {
            hasThread = true
            this.threadId = threadId
        }

    private fun overall(vararg messages: ChatMessageDto): ChatOverall =
        ChatOverall(ocs = ChatOCS(meta = null, data = messages.toList()))

    companion object {
        private const val ACCOUNT_ID = 1L
        private const val ROOM_TOKEN = "room1"
        private const val SOURCE_ROOM_TOKEN = "room2"
        private const val INTERNAL_CONVERSATION_ID = "$ACCOUNT_ID@$ROOM_TOKEN"
        private const val CREDENTIALS = "credentials"
        private const val CHAT_URL = "https://server.example.com/ocs/v2.php/apps/spreed/api/v1/chat/$ROOM_TOKEN"
        private const val HTTP_NOT_MODIFIED = 304
        private const val HTTP_INTERNAL_SERVER_ERROR = 500
        private const val REQUESTED_LIMIT = 100
    }
}
