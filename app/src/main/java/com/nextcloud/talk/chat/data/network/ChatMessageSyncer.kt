/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.data.network

import android.database.sqlite.SQLiteConstraintException
import android.os.SystemClock
import android.util.Log
import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.chat.domain.ChatPullResult
import com.nextcloud.talk.conversationlist.data.network.ConversationListUpdater
import com.nextcloud.talk.data.database.dao.ChatBlocksDao
import com.nextcloud.talk.data.database.dao.ChatMessagesDao
import com.nextcloud.talk.data.database.mappers.asEntity
import com.nextcloud.talk.data.database.model.ChatBlockEntity
import com.nextcloud.talk.data.database.model.ChatMessageEntity
import com.nextcloud.talk.data.network.NetworkMonitor
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.json.chat.ChatMessageDto
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.SpreedFeatures
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import retrofit2.HttpException

/**
 * The chat message fetch-and-persist core, shared between the chat screen
 * ([OfflineFirstChatRepository]) and background sync callers.
 *
 * Every operation takes a [SyncTarget] describing the account, room and thread to sync, so the
 * syncer can be used for any room at any time — no open chat required. UI-bound side effects are
 * reported through the optional [Events] listener. The only state kept between calls is the
 * per-room coalescing bookkeeping of [catchUpRoom], which collapses bursts of catch-up requests
 * (e.g. one push notification per incoming message) into few actual fetches.
 */
@Suppress("TooManyFunctions", "LargeClass")
class ChatMessageSyncer @Inject constructor(
    private val chatDao: ChatMessagesDao,
    private val chatBlocksDao: ChatBlocksDao,
    private val network: ChatNetworkDataSource,
    private val networkMonitor: NetworkMonitor,
    private val conversationListUpdater: ConversationListUpdater
) {

    /**
     * Identifies the conversation (and optionally thread) a sync operation works on.
     */
    data class SyncTarget(
        val user: User,
        val roomToken: String,
        val threadId: Long?,
        val credentials: String,
        val urlForChatting: String
    ) {
        val internalConversationId: String = "${user.id}@$roomToken"
        val accountId: Long
            get() = user.id!!
    }

    /**
     * Side effects that only matter while a chat is on screen. Background callers can pass [NO_EVENTS].
     */
    interface Events {
        suspend fun onLastCommonReadChanged(lastCommonRead: Int?) {
            // no-op by default
        }

        suspend fun onLoadingChanged(isLoading: Boolean) {
            // no-op by default
        }

        suspend fun onRoomRefreshNeeded() {
            // no-op by default
        }

        suspend fun onIncomingMessagesFromOthers() {
            // no-op by default
        }

        suspend fun onIncomingThreadMessages(messages: List<ChatMessageDto>) {
            // no-op by default
        }
    }

    /**
     * [syncFailed] is true when the sync ended in a transient error (offline, failed request), so
     * callers like a background worker can retry later. It stays false for skips that retrying
     * would not change, e.g. a missing server capability.
     *
     * [newestPersistedMessage] is the newest persisted message that qualifies as a conversation's
     * last message (system messages that never change a conversation's preview are skipped). It
     * feeds the conversation list update after a background catch-up. [newestMessageRequestedAtNanos]
     * is the [System.nanoTime] at which the request that fetched it was started.
     *
     * [visibleMessageIds] are the ids of all persisted messages of this round that render as their
     * own bubble in an open chat (see [CHAT_HIDDEN_SYSTEM_MESSAGE_TYPES] — a different, broader
     * filter than [newestPersistedMessage]'s, since "valid conversation preview" and "gets its own
     * chat bubble" are not the same question). [pullUntilVisibleMessage] needs the full set, not
     * just the single newest id: a round can contain a visible message that is not the highest id
     * (e.g. an older real message hiding behind a newer reaction-only one), and it must also be
     * able to tell such a message apart from the already-known anchor message a round re-fetches
     * via includeLastKnown.
     */
    data class SyncOutcome(
        val persistedNewMessages: Boolean,
        val newestPersistedMessageId: Long?,
        val oldestPersistedMessageId: Long? = null,
        val persistedMessageCount: Int = 0,
        val syncFailed: Boolean = false,
        val newestPersistedMessage: ChatMessageDto? = null,
        val visibleMessageIds: List<Long> = emptyList(),
        val newestMessageRequestedAtNanos: Long? = null
    )

    /**
     * Builds the query parameters for a chat pull request. setReadMarker stays 0 so a sync never
     * moves the user's read marker. Background fetches must additionally pass
     * [markNotificationsAsRead] = false so the server keeps push notifications for the fetched
     * messages — only supported when the server has the chat-keep-notifications capability.
     */
    @Suppress("LongParameterList")
    fun buildFieldMap(
        lookIntoFuture: Boolean,
        timeout: Int,
        includeLastKnown: Boolean,
        lastKnown: Int?,
        limit: Int = DEFAULT_MESSAGES_LIMIT,
        threadId: Long? = null,
        lastCommonRead: Int? = null,
        markNotificationsAsRead: Boolean = true,
        prefetch: Boolean = false
    ): HashMap<String, Int> {
        val fieldMap = HashMap<String, Int>()

        if (prefetch) {
            fieldMap["prefetch"] = 1
        }

        fieldMap["includeLastKnown"] = if (includeLastKnown) 1 else 0

        if (lastKnown != null) {
            fieldMap["lastKnownMessageId"] = lastKnown
        }

        lastCommonRead?.let {
            fieldMap["lastCommonReadId"] = it
        }

        threadId?.let { fieldMap["threadId"] = it.toInt() }

        fieldMap["timeout"] = timeout
        fieldMap["limit"] = limit

        fieldMap["lookIntoFuture"] = if (lookIntoFuture) 1 else 0
        fieldMap["setReadMarker"] = 0

        if (!markNotificationsAsRead) {
            fieldMap["markNotificationsAsRead"] = 0
        }

        return fieldMap
    }

    /**
     * Returns true when messages of the conversation (or thread) are cached locally and covered by
     * a chat block, i.e. a catch-up only needs to fetch the delta.
     */
    fun hasLocalChatBlock(internalConversationId: String, threadId: Long?): Boolean =
        chatBlocksDao.getNewestMessageIdFromChatBlocks(internalConversationId, threadId) > 0

    /**
     * Deletes the expired messages of a conversation and reconciles its chat blocks afterwards:
     * block boundaries are trimmed to the oldest/newest message that still exists and blocks whose
     * messages are all gone are deleted. Without the reconciliation, block boundaries would point
     * to deleted messages, e.g. faking coverage up to a message that is no longer cached.
     */
    suspend fun cleanupExpiredMessages(internalConversationId: String) {
        val deletedMessages = chatDao.deleteExpiredMessages(
            internalConversationId,
            System.currentTimeMillis() / MILLIS_PER_SECOND
        )
        if (deletedMessages == 0) {
            return
        }
        Log.d(TAG, "Deleted $deletedMessages expired messages for $internalConversationId, reconciling chat blocks")

        val blocks = chatBlocksDao.getChatBlocksForConversation(internalConversationId)
        for (block in blocks) {
            val newestExistingId = chatDao.getNewestMessageIdInRange(
                internalConversationId = internalConversationId,
                threadId = block.threadId,
                oldestMessageId = block.oldestMessageId,
                newestMessageId = block.newestMessageId
            )

            if (newestExistingId == null) {
                Log.d(TAG, "Deleting chat block without any remaining messages ($internalConversationId)")
                chatBlocksDao.deleteChatBlocks(listOf(block))
                continue
            }

            val oldestExistingId = chatDao.getOldestMessageIdInRange(
                internalConversationId = internalConversationId,
                threadId = block.threadId,
                oldestMessageId = block.oldestMessageId,
                newestMessageId = block.newestMessageId
            ) ?: continue

            if (block.oldestMessageId != oldestExistingId || block.newestMessageId != newestExistingId) {
                block.oldestMessageId = oldestExistingId
                block.newestMessageId = newestExistingId
                chatBlocksDao.upsertChatBlock(block)
            }
        }
    }

    /**
     * Catches up a room with the server without requiring an open chat.
     *
     * If a chat block exists, only the delta since the newest locally known message is fetched and
     * the block is extended. For rooms without any chat block (never-opened rooms) the initial
     * chat block is created via [initialCatchUp] — anchored at [lastReadMessage] when the unread
     * backlog calls for it — so cached messages become visible to [ChatMessagesDao] block queries
     * right away.
     *
     * Requires the chat-keep-notifications capability: without it, a background fetch would
     * dismiss the user's push notifications for the fetched messages, so the catch-up is skipped
     * entirely (same guard as on iOS). It is also skipped when the server turns preloading off
     * for mobile clients.
     *
     * Reachability is deliberately not pre-checked. Callers are gated by a WorkManager
     * `NetworkType.CONNECTED` constraint, and a request that fails because the device is offline
     * is reported as a failed sync and retried, which is strictly better than skipping a fetch
     * that would have succeeded on a connected-but-unvalidated network.
     *
     * Bursts of catch-up requests for the same room (e.g. one push notification per message of an
     * active group chat) are coalesced: while a catch-up runs, further requests only mark a rerun
     * and return, and consecutive fetches are paced by [CATCH_UP_COOLDOWN_MILLIS].
     */
    suspend fun catchUpRoom(
        target: SyncTarget,
        limit: Int = DEFAULT_MESSAGES_LIMIT,
        lastReadMessage: Int? = null,
        unreadMessages: Int = 0
    ): SyncOutcome =
        when {
            !target.user.hasSpreedFeatureCapability(SpreedFeatures.CHAT_KEEP_NOTIFICATIONS.value) -> {
                Log.d(
                    TAG,
                    "Server lacks ${SpreedFeatures.CHAT_KEEP_NOTIFICATIONS.value}, " +
                        "skipping catch-up for ${target.internalConversationId}"
                )
                NOTHING_SYNCED
            }

            !CapabilitiesUtil.isChatPreloadAllowed(target.user.capabilities?.spreedCapability) -> {
                Log.d(TAG, "Server turned off preloading, skipping catch-up for ${target.internalConversationId}")
                NOTHING_SYNCED
            }

            else -> coalescedRoomCatchUp(target, limit, lastReadMessage, unreadMessages)
        }

    /**
     * Runs at most one catch-up per room at a time. A request arriving while one is running only
     * marks a rerun: the running catch-up re-fetches once more after finishing, so messages that
     * arrived in between are still picked up without a parallel request. Consecutive fetches are
     * paced by [CATCH_UP_COOLDOWN_MILLIS] and a single burst performs at most
     * [MAX_CATCH_UP_RUNS_PER_BURST] fetches — later messages are covered by their own push or the
     * next room list sync.
     */
    private suspend fun coalescedRoomCatchUp(
        target: SyncTarget,
        limit: Int,
        lastReadMessage: Int?,
        unreadMessages: Int
    ): SyncOutcome {
        val stateKey = syncStateKey(target.internalConversationId, target.threadId)
        val state = catchUpStates.getOrPut(stateKey) { RoomCatchUpState() }

        if (!state.mutex.tryLock()) {
            state.rerunRequested.set(true)
            Log.d(TAG, "Catch-up already running for $stateKey, coalescing into it")
            return NOTHING_SYNCED
        }

        try {
            var outcome: SyncOutcome
            var runs = 0
            do {
                awaitCatchUpCooldown(state, stateKey)
                state.rerunRequested.set(false)
                outcome = fetchRoomCatchUp(target, limit, lastReadMessage, unreadMessages)
                state.lastCompletedAtMillis = SystemClock.elapsedRealtime()
                runs++
            } while (state.rerunRequested.get() && runs < MAX_CATCH_UP_RUNS_PER_BURST)
            return outcome
        } finally {
            state.mutex.unlock()
        }
    }

    private suspend fun awaitCatchUpCooldown(state: RoomCatchUpState, stateKey: String) {
        val elapsedSinceLastCatchUp = SystemClock.elapsedRealtime() - state.lastCompletedAtMillis
        val remainingCooldown = CATCH_UP_COOLDOWN_MILLIS - elapsedSinceLastCatchUp
        if (state.lastCompletedAtMillis > 0 && remainingCooldown > 0) {
            Log.d(TAG, "Catch-up cooldown for $stateKey, delaying fetch by $remainingCooldown ms")
            delay(remainingCooldown)
        }
    }

    private class RoomCatchUpState {
        val mutex = Mutex()
        val rerunRequested = AtomicBoolean(false)

        @Volatile
        var lastCompletedAtMillis = 0L
    }

    private val catchUpStates = ConcurrentHashMap<String, RoomCatchUpState>()

    /**
     * Newest message id per conversation/thread that is known from HTTP syncs — deliberately
     * EXCLUDING messages delivered via signaling. Signaling messages extend the latest chat block
     * optimistically (assuming they are contiguous on top of it); the insurance request exists to
     * verify that assumption and must therefore anchor on the last HTTP-synced message, otherwise
     * messages that arrived between the last sync and the signaling delivery would never be
     * fetched. Living in this singleton, the anchor survives reopening a chat.
     */
    private val lastHttpSyncedMessageIds = ConcurrentHashMap<String, Long>()

    /**
     * The newest message id of the conversation/thread confirmed via HTTP sync, or null when no
     * sync happened yet since app start.
     */
    fun lastHttpSyncedMessageId(internalConversationId: String, threadId: Long?): Long? =
        lastHttpSyncedMessageIds[syncStateKey(internalConversationId, threadId)]

    private fun recordHttpSyncedMessageId(target: SyncTarget, messageId: Long) {
        lastHttpSyncedMessageIds.merge(syncStateKey(target.internalConversationId, target.threadId), messageId, ::maxOf)
    }

    private fun syncStateKey(internalConversationId: String, threadId: Long?): String =
        "$internalConversationId#$threadId"

    private suspend fun fetchRoomCatchUp(
        target: SyncTarget,
        limit: Int,
        lastReadMessage: Int?,
        unreadMessages: Int
    ): SyncOutcome {
        val newestMessageIdFromDb =
            chatBlocksDao.getNewestMessageIdFromChatBlocks(target.internalConversationId, target.threadId)

        val outcome = if (newestMessageIdFromDb > 0) {
            tryCloseBacklog(
                target = target,
                fromMessageId = newestMessageIdFromDb,
                limit = limit,
                markNotificationsAsRead = false,
                prefetch = true
            )
        } else {
            initialCatchUp(
                target = target,
                limit = limit,
                lastReadMessage = lastReadMessage,
                unreadMessages = unreadMessages,
                markNotificationsAsRead = false,
                prefetch = true
            )
        }

        if (outcome.persistedNewMessages) {
            Log.d(
                TAG,
                "Background catch-up for room ${target.roomToken}: fetched ${outcome.persistedMessageCount} " +
                    "message(s), ids ${outcome.oldestPersistedMessageId}..${outcome.newestPersistedMessageId}" +
                    if (newestMessageIdFromDb > 0) " (delta from $newestMessageIdFromDb)" else " (initial fetch)"
            )
        } else {
            Log.d(TAG, "Background catch-up for room ${target.roomToken}: no new messages")
        }

        conversationListUpdater.updateConversationFromCatchUp(target, outcome)

        return outcome
    }

    /**
     * First fetch for a conversation whose cached messages do not reach the unread boundary yet
     * (typically a conversation without any chat block).
     *
     * The unread marker can only be placed correctly when the chat's visible window — the latest
     * chat block — contains the last read message. A plain newest-messages fetch creates a block
     * floating entirely above the boundary as soon as the unread backlog is larger than one page,
     * so for such backlogs the fetch is anchored at [lastReadMessage] instead (including the last
     * read message itself) and the rest of the backlog is closed via [tryCloseBacklog]. Backlogs
     * smaller than one page fit into a newest-messages fetch anyway, and backlogs too large to be
     * closed within [MAX_BACKLOG_ROUNDS] would end up in a floating newest-messages block either
     * way, so both keep the plain newest-messages fetch.
     */
    @Suppress("LongParameterList")
    suspend fun initialCatchUp(
        target: SyncTarget,
        limit: Int = DEFAULT_MESSAGES_LIMIT,
        lastReadMessage: Int? = null,
        unreadMessages: Int = 0,
        lastCommonRead: Int? = null,
        markNotificationsAsRead: Boolean = true,
        prefetch: Boolean = false,
        events: Events = NO_EVENTS
    ): SyncOutcome {
        val closableBacklogAnchor = lastReadMessage?.takeIf {
            it > 0 && unreadMessages >= limit && unreadMessages <= MAX_BACKLOG_ROUNDS * limit
        }

        return if (closableBacklogAnchor != null) {
            anchoredInitialCatchUp(
                target = target,
                limit = limit,
                lastReadMessage = closableBacklogAnchor,
                unreadMessages = unreadMessages,
                lastCommonRead = lastCommonRead,
                markNotificationsAsRead = markNotificationsAsRead,
                prefetch = prefetch,
                events = events
            )
        } else {
            pullUntilVisibleMessage(
                target,
                buildFieldMap(
                    lookIntoFuture = false,
                    timeout = 0,
                    includeLastKnown = true,
                    lastKnown = null,
                    limit = limit,
                    threadId = target.threadId,
                    lastCommonRead = lastCommonRead,
                    markNotificationsAsRead = markNotificationsAsRead,
                    prefetch = prefetch
                ),
                events
            )
        }
    }

    /**
     * The anchored branch of [initialCatchUp]: fetches one page starting at [lastReadMessage]
     * (inclusive) and closes the remaining backlog from there via [tryCloseBacklog].
     */
    @Suppress("LongParameterList")
    private suspend fun anchoredInitialCatchUp(
        target: SyncTarget,
        limit: Int,
        lastReadMessage: Int,
        unreadMessages: Int,
        lastCommonRead: Int?,
        markNotificationsAsRead: Boolean,
        prefetch: Boolean,
        events: Events
    ): SyncOutcome {
        Log.d(
            TAG,
            "Anchoring the initial fetch for ${target.internalConversationId} at lastReadMessage " +
                "$lastReadMessage ($unreadMessages unread)"
        )
        val anchorOutcome = pullAndPersistMessages(
            target,
            buildFieldMap(
                lookIntoFuture = true,
                timeout = 0,
                includeLastKnown = true,
                lastKnown = lastReadMessage,
                limit = limit,
                threadId = target.threadId,
                lastCommonRead = lastCommonRead,
                markNotificationsAsRead = markNotificationsAsRead,
                prefetch = prefetch
            ),
            events
        )

        val nextAnchor = anchorOutcome.newestPersistedMessageId
        if (nextAnchor == null || anchorOutcome.persistedMessageCount < limit) {
            return anchorOutcome
        }

        val backlogOutcome = tryCloseBacklog(
            target = target,
            fromMessageId = nextAnchor,
            limit = limit,
            lastCommonRead = lastCommonRead,
            markNotificationsAsRead = markNotificationsAsRead,
            prefetch = prefetch,
            events = events
        )
        return SyncOutcome(
            persistedNewMessages = true,
            newestPersistedMessageId = backlogOutcome.newestPersistedMessageId ?: nextAnchor,
            oldestPersistedMessageId = anchorOutcome.oldestPersistedMessageId,
            persistedMessageCount = anchorOutcome.persistedMessageCount + backlogOutcome.persistedMessageCount,
            syncFailed = backlogOutcome.syncFailed,
            newestPersistedMessage = backlogOutcome.newestPersistedMessage ?: anchorOutcome.newestPersistedMessage,
            newestMessageRequestedAtNanos = if (backlogOutcome.newestPersistedMessage != null) {
                backlogOutcome.newestMessageRequestedAtNanos
            } else {
                anchorOutcome.newestMessageRequestedAtNanos
            }
        )
    }

    /**
     * Tries to fetch the messages newer than [fromMessageId] until the backlog is fully closed —
     * there is no guarantee it will be: see the [MAX_BACKLOG_ROUNDS] fallback below.
     *
     * A single fetch is capped by [limit], so one request only narrows a backlog larger than
     * that — and on chat-relay servers the remaining gap would become permanent as soon as a
     * signaling message extends the latest chat block over it. Fetches are therefore repeated
     * until the server returns fewer messages than the limit. If [MAX_BACKLOG_ROUNDS] full pages
     * were fetched and the backlog is still not closed, the newest messages are fetched with
     * includeLastKnown instead: that creates a separate top chat block, so the remaining gap
     * stays visible in the block structure (closable by scrolling up) rather than a block
     * claiming ranges that were never fetched.
     */
    @Suppress("LongParameterList", "LongMethod")
    suspend fun tryCloseBacklog(
        target: SyncTarget,
        fromMessageId: Long,
        limit: Int = DEFAULT_MESSAGES_LIMIT,
        lastCommonRead: Int? = null,
        markNotificationsAsRead: Boolean = true,
        prefetch: Boolean = false,
        events: Events = NO_EVENTS
    ): SyncOutcome {
        var anchor = fromMessageId
        var totalCount = 0
        var oldestPersisted: Long? = null
        var newestPersisted: Long? = null
        var newestPersistedMessage: ChatMessageDto? = null
        var newestMessageRequestedAtNanos: Long? = null

        repeat(MAX_BACKLOG_ROUNDS) {
            val fieldMap = buildFieldMap(
                lookIntoFuture = true,
                timeout = 0,
                includeLastKnown = false,
                lastKnown = anchor.toInt(),
                limit = limit,
                threadId = target.threadId,
                lastCommonRead = lastCommonRead,
                markNotificationsAsRead = markNotificationsAsRead,
                prefetch = prefetch
            )
            val roundOutcome = pullAndPersistMessages(target, fieldMap, events)

            if (roundOutcome.persistedNewMessages) {
                totalCount += roundOutcome.persistedMessageCount
                oldestPersisted = oldestPersisted ?: roundOutcome.oldestPersistedMessageId
                newestPersisted = roundOutcome.newestPersistedMessageId ?: newestPersisted
                if (roundOutcome.newestPersistedMessage != null) {
                    newestPersistedMessage = roundOutcome.newestPersistedMessage
                    newestMessageRequestedAtNanos = roundOutcome.newestMessageRequestedAtNanos
                }
            }

            val caughtUp = !roundOutcome.persistedNewMessages || roundOutcome.persistedMessageCount < limit
            val nextAnchor = roundOutcome.newestPersistedMessageId
            if (caughtUp || nextAnchor == null) {
                return SyncOutcome(
                    persistedNewMessages = totalCount > 0,
                    newestPersistedMessageId = newestPersisted,
                    oldestPersistedMessageId = oldestPersisted,
                    persistedMessageCount = totalCount,
                    syncFailed = roundOutcome.syncFailed,
                    newestPersistedMessage = newestPersistedMessage,
                    newestMessageRequestedAtNanos = newestMessageRequestedAtNanos
                )
            }
            anchor = nextAnchor
        }

        Log.w(
            TAG,
            "Backlog above $fromMessageId in ${target.internalConversationId} still not closed after " +
                "$MAX_BACKLOG_ROUNDS rounds (persisted $totalCount message(s), ids " +
                "$oldestPersisted..$newestPersisted), fetching the newest messages instead"
        )
        val fallbackOutcome = pullAndPersistMessages(
            target,
            buildFieldMap(
                lookIntoFuture = false,
                timeout = 0,
                includeLastKnown = true,
                lastKnown = null,
                limit = limit,
                threadId = target.threadId,
                lastCommonRead = lastCommonRead,
                markNotificationsAsRead = markNotificationsAsRead,
                prefetch = prefetch
            ),
            events
        )
        return SyncOutcome(
            persistedNewMessages = totalCount > 0 || fallbackOutcome.persistedNewMessages,
            newestPersistedMessageId = fallbackOutcome.newestPersistedMessageId,
            oldestPersistedMessageId = fallbackOutcome.oldestPersistedMessageId,
            persistedMessageCount = fallbackOutcome.persistedMessageCount,
            syncFailed = fallbackOutcome.syncFailed,
            newestPersistedMessage = fallbackOutcome.newestPersistedMessage ?: newestPersistedMessage,
            newestMessageRequestedAtNanos = if (fallbackOutcome.newestPersistedMessage != null) {
                fallbackOutcome.newestMessageRequestedAtNanos
            } else {
                newestMessageRequestedAtNanos
            }
        )
    }

    /**
     * Repeats [pullAndPersistMessages], advancing [fieldMap]'s anchor deeper into history each
     * round, until a round persists at least one message that will actually be shown in the chat,
     * no more history is available, or [MAX_VISIBLE_MESSAGE_ROUNDS] rounds were spent.
     *
     * A single page can be made up entirely of messages that are never rendered as their own chat
     * bubble — most notably a burst of REACTION/REACTION_REVOKED/REACTION_DELETED system messages
     * from repeatedly adding and removing a reaction — even though real, visible messages exist
     * just beyond that page. Accepting such an all-hidden page as "there is nothing (more) to
     * show" leaves the chat looking empty or stuck (see
     * https://github.com/nextcloud/talk-android/issues/5775). This mirrors the iOS client, which
     * keeps paging until a page actually contains a visible message instead of stopping at a fixed
     * message count.
     *
     * The first round re-fetches the anchor message itself (includeLastKnown), so a page is only
     * accepted once it contains a visible message OTHER than that already-known anchor — otherwise
     * a heavily-reacted anchor message would immediately satisfy "found a visible message" and the
     * wall of reaction messages right below it would never be paged through.
     */
    suspend fun pullUntilVisibleMessage(
        target: SyncTarget,
        fieldMap: HashMap<String, Int>,
        events: Events = NO_EVENTS
    ): SyncOutcome {
        val lookIntoFuture = fieldMap["lookIntoFuture"] == 1
        val knownAnchorId = fieldMap["lastKnownMessageId"]?.toLong()
        var totalCount = 0
        var oldestPersisted: Long? = null
        var newestPersisted: Long? = null
        var newestMessageOutcome: SyncOutcome? = null

        repeat(MAX_VISIBLE_MESSAGE_ROUNDS) {
            val roundOutcome = pullAndPersistMessages(target, fieldMap, events)

            if (roundOutcome.persistedNewMessages) {
                totalCount += roundOutcome.persistedMessageCount
                if (lookIntoFuture) {
                    oldestPersisted = oldestPersisted ?: roundOutcome.oldestPersistedMessageId
                    newestPersisted = roundOutcome.newestPersistedMessageId ?: newestPersisted
                } else {
                    newestPersisted = newestPersisted ?: roundOutcome.newestPersistedMessageId
                    oldestPersisted = roundOutcome.oldestPersistedMessageId ?: oldestPersisted
                }
            }
            val foundNewVisibleMessage = roundOutcome.visibleMessageIds.any { it != knownAnchorId }
            if (foundNewVisibleMessage) {
                newestMessageOutcome = roundOutcome
            }

            val nextAnchor = if (lookIntoFuture) {
                roundOutcome.newestPersistedMessageId
            } else {
                roundOutcome.oldestPersistedMessageId
            }
            val reachedEndOfHistory = !roundOutcome.persistedNewMessages || nextAnchor == null

            if (foundNewVisibleMessage || reachedEndOfHistory || roundOutcome.syncFailed) {
                return SyncOutcome(
                    persistedNewMessages = totalCount > 0,
                    newestPersistedMessageId = newestPersisted,
                    oldestPersistedMessageId = oldestPersisted,
                    persistedMessageCount = totalCount,
                    syncFailed = roundOutcome.syncFailed,
                    newestPersistedMessage = newestMessageOutcome?.newestPersistedMessage,
                    newestMessageRequestedAtNanos = newestMessageOutcome?.newestMessageRequestedAtNanos
                )
            }

            fieldMap["lastKnownMessageId"] = nextAnchor!!.toInt()
            fieldMap["includeLastKnown"] = 0
        }

        Log.w(
            TAG,
            "No visible message found for ${target.internalConversationId} after " +
                "$MAX_VISIBLE_MESSAGE_ROUNDS rounds (persisted $totalCount message(s), ids " +
                "$oldestPersisted..$newestPersisted)"
        )
        return SyncOutcome(
            persistedNewMessages = totalCount > 0,
            newestPersistedMessageId = newestPersisted,
            oldestPersistedMessageId = oldestPersisted,
            persistedMessageCount = totalCount,
            newestPersistedMessage = newestMessageOutcome?.newestPersistedMessage,
            newestMessageRequestedAtNanos = newestMessageOutcome?.newestMessageRequestedAtNanos
        )
    }

    /**
     * Whether [message] renders as its own bubble in an open chat — mirrors ChatViewModel's two
     * combined chat-rendering filters: a hidden system message type (see
     * [CHAT_HIDDEN_SYSTEM_MESSAGE_TYPES]), and, only when [syncedThreadId] is null (i.e. this sync
     * is for the main channel, not a specific thread), a reply belonging to some other thread —
     * ChatViewModel.handleThreadMessages() hides those from the main channel view the same way it
     * hides the system message types above, so a page made up entirely of thread replies could
     * fool [pullUntilVisibleMessage] the same way reaction spam did. A message that starts a thread
     * (threadId == its own id) is not itself a reply and stays visible.
     */
    private fun isChatVisibleMessage(message: ChatMessageDto, syncedThreadId: Long?): Boolean {
        val hiddenSystemMessage = message.systemMessageType in CHAT_HIDDEN_SYSTEM_MESSAGE_TYPES
        val replyToAnotherThread = syncedThreadId == null && message.hasThread && message.threadId != message.id
        return !hiddenSystemMessage && !replyToAnotherThread
    }

    /**
     * Pulls messages as described by [fieldMap], retrying a failed request up to
     * [MAX_PULL_ATTEMPTS] times with a linearly growing delay in between. The requested limit is
     * kept across retries: a background catch-up that succeeds on a later attempt must still
     * create a full chat block, and backing off in time rather than in payload size also keeps a
     * struggling or rate-limiting server from being hammered. Cancelling the caller also ends the
     * retries, e.g. a long poll of a chat that is closed.
     * A failed request is only retried while [canRetry] returns true, e.g. a long poll is not
     * retried while the chat is paused.
     */
    fun pullMessagesFlow(
        target: SyncTarget,
        fieldMap: HashMap<String, Int>,
        canRetry: () -> Boolean = { true }
    ): Flow<ChatPullResult> =
        flow {
            var attempts = 1
            var lastError: Throwable? = null
            var retryAllowed = true

            while (attempts < MAX_PULL_ATTEMPTS) {
                val error = lastError
                if (error != null && !retryAllowed) {
                    emit(ChatPullResult.Error(error))
                    return@flow
                }

                val requestedAtNanos = System.nanoTime()
                runCatching {
                    network.pullChatMessages(target.credentials, target.urlForChatting, fieldMap)
                }.fold(
                    onSuccess = { response ->
                        val result = when (response.code()) {
                            HTTP_CODE_OK -> ChatPullResult.Success(
                                messages = response.body()?.ocs?.data.orEmpty(),
                                lastCommonRead = response.headers()["X-Chat-Last-Common-Read"]?.toInt(),
                                requestedAtNanos = requestedAtNanos
                            )
                            HTTP_CODE_NOT_MODIFIED -> ChatPullResult.NotModified
                            HTTP_CODE_PRECONDITION_FAILED -> ChatPullResult.PreconditionFailed
                            else -> ChatPullResult.Error(HttpException(response))
                        }

                        emit(result)
                        return@flow
                    },
                    onFailure = { e ->
                        Log.e(TAG, "Attempt $attempts failed", e)
                        lastError = e
                        attempts++
                        if (attempts < MAX_PULL_ATTEMPTS) {
                            retryAllowed = canRetry()
                            if (retryAllowed) {
                                delay(PULL_RETRY_DELAY_MILLIS * (attempts - 1))
                                // asked again, as e.g. the chat may have been paused during the backoff
                                retryAllowed = canRetry()
                            }
                        }
                    }
                )
            }

            emit(ChatPullResult.Error(lastError ?: IllegalStateException("All attempts failed")))
        }.flowOn(Dispatchers.IO)

    /**
     * Pulls messages from the server as described by [fieldMap], persists them and updates the
     * chat blocks of [target].
     */
    suspend fun pullAndPersistMessages(
        target: SyncTarget,
        fieldMap: HashMap<String, Int>,
        events: Events = NO_EVENTS,
        canRetry: () -> Boolean = { true }
    ): SyncOutcome {
        val isLongPoll = (fieldMap["timeout"] ?: 0) > 0
        if (!isLongPoll) events.onLoadingChanged(true)
        try {
            if (!networkMonitor.isOnline.value) {
                Log.d(TAG, "Device is offline, can't load chat messages from server")
            }

            val queriedMessageId = fieldMap["lastKnownMessageId"]
            val lookIntoFuture = fieldMap["lookIntoFuture"] == 1

            return when (val result = pullMessagesFlow(target, fieldMap, canRetry).first()) {
                is ChatPullResult.Success ->
                    // the messages and their chat block are written in several steps, a cancellation in between
                    // would leave persisted messages that no chat block covers
                    withContext(NonCancellable) {
                        handleSuccessfulPull(target, result, queriedMessageId, lookIntoFuture, events)
                    }

                is ChatPullResult.NotModified -> {
                    Log.d(TAG, "Server returned NOT_MODIFIED, nothing to update")
                    if (lookIntoFuture && queriedMessageId != null) {
                        // the server confirmed there is nothing newer than the queried message, so
                        // the queried message is a valid HTTP-synced anchor
                        recordHttpSyncedMessageId(target, queriedMessageId.toLong())
                    } else {
                        recordAnchorIfConversationEmpty(target, queriedMessageId, lookIntoFuture)
                    }
                    NOTHING_SYNCED
                }

                is ChatPullResult.PreconditionFailed -> {
                    Log.d(TAG, "Server returned PRECONDITION_FAILED, nothing to update")
                    NOTHING_SYNCED
                }

                is ChatPullResult.Error -> {
                    Log.e(TAG, "Error pulling messages from server", result.throwable)
                    SYNC_FAILED
                }
            }
        } finally {
            if (!isLongPoll) events.onLoadingChanged(false)
        }
    }

    private suspend fun handleSuccessfulPull(
        target: SyncTarget,
        result: ChatPullResult.Success,
        queriedMessageId: Int?,
        lookIntoFuture: Boolean,
        events: Events
    ): SyncOutcome {
        events.onLastCommonReadChanged(result.lastCommonRead)

        val hasHistory = getHasHistory(HTTP_CODE_OK, lookIntoFuture)

        Log.d(
            TAG,
            "internalConv=${target.internalConversationId} statusCode=$HTTP_CODE_OK " +
                "lookIntoFuture=$lookIntoFuture hasHistory=$hasHistory " +
                "queriedMessageId=$queriedMessageId"
        )

        val blockContainingQueriedMessage: ChatBlockEntity? = getBlockOfMessage(target, queriedMessageId)

        blockContainingQueriedMessage?.takeIf { !hasHistory }?.apply {
            this.hasHistory = false
            chatBlocksDao.upsertChatBlock(this)
            Log.d(TAG, "End of chat reached, set hasHistory=false")
        }

        return if (result.messages.isNotEmpty()) {
            val persistedMessages = updateMessagesData(
                target,
                result.messages,
                blockContainingQueriedMessage,
                lookIntoFuture,
                hasHistory,
                events
            )
            persistedMessages.maxOfOrNull { it.id }?.let { recordHttpSyncedMessageId(target, it) }
            // Two different notions of "visible", each feeding a different consumer: a
            // conversation's last-message preview (narrower — some system messages just never
            // qualify as a preview, whether or not they get their own bubble) vs. a message that
            // actually renders as its own bubble in an open chat (see CHAT_HIDDEN_SYSTEM_MESSAGE_TYPES).
            val previewEligibleMessages = if (persistedMessages.isNotEmpty()) {
                result.messages.filter {
                    it.systemMessageType !in ConversationListUpdater.LAST_MESSAGE_HIDDEN_SYSTEM_TYPES
                }
            } else {
                emptyList()
            }
            val chatVisibleMessages = if (persistedMessages.isNotEmpty()) {
                result.messages.filter { isChatVisibleMessage(it, target.threadId) }
            } else {
                emptyList()
            }
            SyncOutcome(
                persistedNewMessages = persistedMessages.isNotEmpty(),
                newestPersistedMessageId = persistedMessages.maxOfOrNull { it.id },
                oldestPersistedMessageId = persistedMessages.minOfOrNull { it.id },
                persistedMessageCount = persistedMessages.size,
                newestPersistedMessage = previewEligibleMessages.maxByOrNull { it.id },
                visibleMessageIds = chatVisibleMessages.map { it.id },
                newestMessageRequestedAtNanos = result.requestedAtNanos
            )
        } else {
            Log.d(TAG, "No new messages to update")
            if (lookIntoFuture && queriedMessageId != null) {
                // an empty response to a lookIntoFuture request confirms the queried message as
                // the newest one, so it is a valid HTTP-synced anchor
                recordHttpSyncedMessageId(target, queriedMessageId.toLong())
            } else {
                recordAnchorIfConversationEmpty(target, queriedMessageId, lookIntoFuture)
            }
            NOTHING_SYNCED
        }
    }

    /**
     * A newest-messages fetch (no lastKnownMessageId, not looking into the future) that returns
     * nothing confirms the conversation has no messages at all — e.g. a classified conversation,
     * which starts without the usual "conversation created" system message. No chat block is
     * created in that case, so without an anchor the insurance requests would skip forever and a
     * first message would never become visible (with HPB there is no long polling to fetch it).
     * Anchoring at 0 lets them fetch from the very beginning, which is cheap for an empty room.
     */
    private fun recordAnchorIfConversationEmpty(target: SyncTarget, queriedMessageId: Int?, lookIntoFuture: Boolean) {
        if (!lookIntoFuture && queriedMessageId == null) {
            Log.d(TAG, "Conversation ${target.internalConversationId} has no messages, anchoring HTTP sync at 0")
            recordHttpSyncedMessageId(target, 0L)
        }
    }

    @Suppress("LongParameterList")
    private suspend fun updateMessagesData(
        target: SyncTarget,
        chatMessagesJson: List<ChatMessageDto>,
        blockContainingQueriedMessage: ChatBlockEntity?,
        lookIntoFuture: Boolean,
        hasHistory: Boolean,
        events: Events
    ): List<ChatMessageEntity> {
        val chatMessageEntities = persistChatMessagesAndHandleSystemMessages(
            target,
            chatMessagesJson,
            emitOnIncoming = lookIntoFuture,
            events = events
        )

        if (chatMessageEntities.isEmpty()) {
            // Persisting was skipped because the conversation is not in the DB yet (see
            // persistChatMessagesAndHandleSystemMessages). Without persisted messages there must be
            // no chat block update either, otherwise a block would reference missing messages.
            Log.w(TAG, "No messages were persisted for ${target.internalConversationId}, skipping chat block update")
            return emptyList()
        }

        val oldestIdFromSync = chatMessageEntities.minByOrNull { it.id }!!.id
        val newestIdFromSync = chatMessageEntities.maxByOrNull { it.id }!!.id
        Log.d(TAG, "oldestIdFromSync: $oldestIdFromSync")
        Log.d(TAG, "newestIdFromSync: $newestIdFromSync")

        var oldestMessageIdForNewChatBlock = oldestIdFromSync
        var newestMessageIdForNewChatBlock = newestIdFromSync

        if (blockContainingQueriedMessage != null) {
            if (lookIntoFuture) {
                val oldestMessageIdFromBlockOfQueriedMessage = blockContainingQueriedMessage.oldestMessageId
                Log.d(TAG, "oldestMessageIdFromBlockOfQueriedMessage: $oldestMessageIdFromBlockOfQueriedMessage")
                oldestMessageIdForNewChatBlock = oldestMessageIdFromBlockOfQueriedMessage
            } else {
                val newestMessageIdFromBlockOfQueriedMessage = blockContainingQueriedMessage.newestMessageId
                Log.d(TAG, "newestMessageIdFromBlockOfQueriedMessage: $newestMessageIdFromBlockOfQueriedMessage")
                newestMessageIdForNewChatBlock = newestMessageIdFromBlockOfQueriedMessage
            }
        }

        Log.d(TAG, "oldestMessageIdForNewChatBlock: $oldestMessageIdForNewChatBlock")
        Log.d(TAG, "newestMessageIdForNewChatBlock: $newestMessageIdForNewChatBlock")

        val newChatBlock = ChatBlockEntity(
            internalConversationId = target.internalConversationId,
            accountId = target.accountId,
            token = target.roomToken,
            threadId = target.threadId,
            oldestMessageId = oldestMessageIdForNewChatBlock,
            newestMessageId = newestMessageIdForNewChatBlock,
            hasHistory = hasHistory
        )
        try {
            chatBlocksDao.upsertAndMergeConnectedChatBlocks(newChatBlock)
        } catch (e: SQLiteConstraintException) {
            Log.w(TAG, "Skip chat block update: conversation ${target.internalConversationId} gone. Swallowed: $e")
            return emptyList()
        }

        return chatMessageEntities
    }

    suspend fun persistChatMessagesAndHandleSystemMessages(
        target: SyncTarget,
        chatMessages: List<ChatMessageDto>,
        emitOnIncoming: Boolean = false,
        events: Events = NO_EVENTS
    ): List<ChatMessageEntity> {
        handleSystemMessagesThatAffectDatabase(target, chatMessages, events)

        val chatMessageEntities = chatMessages.map {
            it.asEntity(target.accountId)
        }

        try {
            chatDao.upsertChatMessagesAndDeleteTemp(target.internalConversationId, chatMessageEntities)
        } catch (e: SQLiteConstraintException) {
            // Skipped persisting messages: conversation $internalConversationId not in DB yet.
            // This avoids "SQLiteConstraintException: FOREIGN KEY constraint failed".
            // It may happen when a notification for a newly created conversation is opened. The websocket was just
            // faster than the API request so no conversation for the message exists yet. Just swallow the exception
            // and let the insurance request handle it.
            Log.w(TAG, "Skip persisting messages from signaling: conversation not in DB yet. Swallowed exception: $e")
            return emptyList()
        }
        upsertPrivateReplyQuotes(target, chatMessages)

        if (emitOnIncoming) {
            val hasIncomingFromOther = chatMessages.any { msg ->
                msg.systemMessageType == ChatMessage.SystemMessageType.DUMMY &&
                    msg.actorId != target.user.userId
            }
            if (hasIncomingFromOther) {
                events.onIncomingMessagesFromOthers()
            }
            val threadMessages = chatMessages.filter { it.hasThread }
            if (threadMessages.isNotEmpty()) {
                events.onIncomingThreadMessages(threadMessages)
            }
        }

        return chatMessageEntities
    }

    /**
     * Returns true if all system messages do not require translation.
     * Ignores other message types.
     */
    fun isUntranslatedSystemMessage(messagesJson: List<ChatMessageDto>): Boolean =
        messagesJson.all {
            it.systemMessageType == ChatMessage.SystemMessageType.DUMMY ||
                it.systemMessageType in ChatMessage.SYSTEM_MESSAGE_TYPE_UNTRANSLATED
        }

    private suspend fun handleSystemMessagesThatAffectDatabase(
        target: SyncTarget,
        messagesJson: List<ChatMessageDto>,
        events: Events
    ) {
        var needsRoomRefresh = false
        messagesJson.forEach { messageJson ->
            when (messageJson.systemMessageType) {
                ChatMessage.SystemMessageType.REACTION,
                ChatMessage.SystemMessageType.REACTION_REVOKED,
                ChatMessage.SystemMessageType.REACTION_DELETED ->
                    // Signaling does not include reactionsSelf; derive it so the self-reaction
                    // border stays correct regardless of whether signaling or the API response lands first.
                    upsertParentMessage(target, messageJson, deriveReactions = true)

                ChatMessage.SystemMessageType.MESSAGE_DELETED,
                ChatMessage.SystemMessageType.POLL_VOTED,
                ChatMessage.SystemMessageType.MESSAGE_EDITED ->
                    upsertParentMessage(target, messageJson)

                ChatMessage.SystemMessageType.CLEARED_CHAT -> {
                    // for lookIntoFuture just deleting everything would be fine.
                    // But lets say we did not open the chat for a while and in between it was cleared.
                    // We just load the last messages but this don't contain the system message.
                    // We scroll up and load the system message. Deleting everything is not an option as we
                    // would loose the messages that we want to keep. We only want to
                    // delete the messages and chatBlocks older than the system message.
                    chatDao.deleteMessagesOlderThan(target.internalConversationId, messageJson.id)
                    chatBlocksDao.deleteChatBlocksOlderThan(target.internalConversationId, messageJson.id)
                }

                ChatMessage.SystemMessageType.LOBBY_NONE,
                ChatMessage.SystemMessageType.LOBBY_NON_MODERATORS,
                ChatMessage.SystemMessageType.LOBBY_OPEN_TO_EVERYONE,
                ChatMessage.SystemMessageType.MESSAGE_PINNED,
                ChatMessage.SystemMessageType.MESSAGE_UNPINNED,
                ChatMessage.SystemMessageType.CALL_STARTED,
                ChatMessage.SystemMessageType.CALL_ENDED,
                ChatMessage.SystemMessageType.CALL_ENDED_EVERYONE,
                ChatMessage.SystemMessageType.CALL_MISSED,
                ChatMessage.SystemMessageType.CALL_TRIED -> {
                    val messageAgeMillis = System.currentTimeMillis() - messageJson.timestamp * MILLIS_PER_SECOND
                    if (messageAgeMillis <= ROOM_REFRESH_MAX_AGE_MILLIS) {
                        needsRoomRefresh = true
                    }
                }

                else -> {}
            }
        }
        if (needsRoomRefresh) events.onRoomRefreshNeeded()
    }

    /**
     * Stores the quotes of private replies in the conversation of the reply. The server sends such a quote as the
     * parent of the reply, with the token of the conversation the quoted message was written in. The quote carries
     * the expiration of the quoted message, but it stays on the server as long as the reply, so it expires with it.
     */
    private suspend fun upsertPrivateReplyQuotes(target: SyncTarget, chatMessages: List<ChatMessageDto>) {
        chatMessages
            .mapNotNull { reply -> reply.parentMessage?.let { quote -> reply to quote } }
            .filter { (_, quote) -> quote.metaData?.replyToConversationToken != null && quote.hasFieldsForEntity() }
            .forEach { (reply, quote) ->
                val entity = quote.asEntity(target.accountId).apply {
                    internalConversationId = target.internalConversationId
                    internalId = "${target.internalConversationId}@$id"
                    token = target.roomToken
                    referenceId = null
                    expirationTimestamp = reply.expirationTimestamp
                }
                try {
                    chatDao.upsertChatMessageKeepingThreadData(entity)
                } catch (e: SQLiteConstraintException) {
                    Log.w(TAG, "Skip upserting private reply quote: conversation not in DB (yet). $e")
                }
            }
    }

    // asEntity() needs these fields. A parent message without one of them must not abort the sync.
    private fun ChatMessageDto.hasFieldsForEntity(): Boolean =
        message != null &&
            token != null &&
            actorType != null &&
            actorId != null &&
            actorDisplayName != null &&
            systemMessageType != null &&
            messageType != null

    // the parent message is always the newest state, no matter how old the system message is.
    // that's why we can just take the parent, update it in DB and update the UI
    private suspend fun upsertParentMessage(
        target: SyncTarget,
        messageJson: ChatMessageDto,
        deriveReactions: Boolean = false
    ) {
        val parentMessageJson = messageJson.parentMessage ?: return
        parentMessageJson.message ?: return
        val parentMessageEntity = parentMessageJson.asEntity(target.accountId)

        // Preserve parentMessageId if missing in server response but present in local DB
        val existingEntity = chatDao.getChatMessageEntity(target.internalConversationId, parentMessageJson.id)
        if (existingEntity != null && parentMessageEntity.parentMessageId == null) {
            parentMessageEntity.parentMessageId = existingEntity.parentMessageId
        }

        if (deriveReactions) {
            parentMessageEntity.reactionsSelf =
                deriveReactionsSelf(target, messageJson, existingEntity)
        }

        try {
            chatDao.upsertChatMessageKeepingThreadData(parentMessageEntity)
        } catch (e: SQLiteConstraintException) {
            Log.w(TAG, "Skip upserting parent message: conversation not in DB (yet). Swallowed exception: $e")
        }
    }

    /**
     * Derives the correct reactionsSelf list for a parent message when a reaction system message arrives via
     * signaling. The signaling payload does not include reactionsSelf, so we preserve the existing DB state and
     * apply a targeted update only if the actor of the system message is the current user.
     *
     * The emoji is always in the message field (messageParameters is empty for all reaction system messages).
     *
     * This handles the race condition where signaling may arrive before or after
     * ReactionsRepositoryImpl has written the optimistic local update.
     */
    @Suppress("NestedBlockDepth")
    private fun deriveReactionsSelf(
        target: SyncTarget,
        systemMessageJson: ChatMessageDto,
        existingEntity: ChatMessageEntity?
    ): ArrayList<String> {
        val reactionsSelf = ArrayList<String>(existingEntity?.reactionsSelf ?: emptyList())
        val isCurrentUserActor = systemMessageJson.actorId == target.user.userId &&
            systemMessageJson.actorType == "users"

        if (isCurrentUserActor) {
            val emoji = systemMessageJson.message
            if (emoji != null) {
                when (systemMessageJson.systemMessageType) {
                    ChatMessage.SystemMessageType.REACTION -> {
                        if (!reactionsSelf.contains(emoji)) reactionsSelf.add(emoji)
                    }

                    ChatMessage.SystemMessageType.REACTION_REVOKED,
                    ChatMessage.SystemMessageType.REACTION_DELETED -> reactionsSelf.remove(emoji)
                    else -> {}
                }
            }
        }

        return reactionsSelf
    }

    /**
     *  304 is returned when oldest message of chat was queried or when long polling request returned with no
     *  modification. hasHistory is only set to false, when 304 was returned for the the oldest message
     */
    private fun getHasHistory(statusCode: Int, lookIntoFuture: Boolean): Boolean =
        if (statusCode == HTTP_CODE_NOT_MODIFIED) {
            lookIntoFuture
        } else {
            true
        }

    suspend fun getBlockOfMessage(target: SyncTarget, queriedMessageId: Int?): ChatBlockEntity? {
        var blockContainingQueriedMessage: ChatBlockEntity? = null
        if (queriedMessageId != null) {
            val blocksContainingQueriedMessage =
                chatBlocksDao.getChatBlocksContainingMessageId(
                    internalConversationId = target.internalConversationId,
                    threadId = target.threadId,
                    messageId = queriedMessageId.toLong()
                )

            val chatBlocks = blocksContainingQueriedMessage.first()
            if (chatBlocks.size > 1) {
                Log.w(TAG, "multiple chat blocks with messageId $queriedMessageId were found")
            }

            blockContainingQueriedMessage = if (chatBlocks.isNotEmpty()) {
                chatBlocks.first()
            } else {
                null
            }
        }
        return blockContainingQueriedMessage
    }

    companion object {
        val TAG: String = ChatMessageSyncer::class.java.simpleName

        val NO_EVENTS: Events = object : Events {}

        private val NOTHING_SYNCED = SyncOutcome(persistedNewMessages = false, newestPersistedMessageId = null)
        internal val SYNC_FAILED =
            SyncOutcome(persistedNewMessages = false, newestPersistedMessageId = null, syncFailed = true)

        val CHAT_HIDDEN_SYSTEM_MESSAGE_TYPES = setOf(
            ChatMessage.SystemMessageType.REACTION,
            ChatMessage.SystemMessageType.REACTION_REVOKED,
            ChatMessage.SystemMessageType.REACTION_DELETED,
            ChatMessage.SystemMessageType.MESSAGE_DELETED,
            ChatMessage.SystemMessageType.MESSAGE_EDITED,
            ChatMessage.SystemMessageType.POLL_VOTED,
            ChatMessage.SystemMessageType.THREAD_CREATED,
            ChatMessage.SystemMessageType.MESSAGE_UNPINNED
        )

        private const val DEFAULT_MESSAGES_LIMIT = 100

        private const val MILLIS_PER_SECOND = 1000L
        private const val ROOM_REFRESH_MAX_AGE_MILLIS = 3 * 60 * 60 * 1000L // 3 hours
        private const val CATCH_UP_COOLDOWN_MILLIS = 5_000L
        private const val MAX_CATCH_UP_RUNS_PER_BURST = 3
        private const val MAX_BACKLOG_ROUNDS = 5

        /**
         * Generous on purpose: [pullUntilVisibleMessage] exits after round 1 for virtually every
         * page (anything with real content near the top), so a higher cap costs nothing in the
         * common case — the extra budget only gets spent in the exact pathological case it exists
         * to cover, where the alternative used to be getting stuck forever (#5775).
         */
        private const val MAX_VISIBLE_MESSAGE_ROUNDS = 25
        private const val HTTP_CODE_OK: Int = 200
        private const val HTTP_CODE_NOT_MODIFIED = 304
        private const val HTTP_CODE_PRECONDITION_FAILED = 412
        private const val MAX_PULL_ATTEMPTS = 5
        private const val PULL_RETRY_DELAY_MILLIS = 1_000L
    }
}
