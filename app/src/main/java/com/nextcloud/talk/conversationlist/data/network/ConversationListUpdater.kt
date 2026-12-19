/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.conversationlist.data.network

import android.util.Log
import com.bluelinelabs.logansquare.LoganSquare
import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.chat.data.network.ChatMessageSyncer
import com.nextcloud.talk.data.database.dao.ChatBlocksDao
import com.nextcloud.talk.data.database.dao.ChatMessagesDao
import com.nextcloud.talk.data.database.dao.ConversationsDao
import com.nextcloud.talk.data.database.model.ConversationEntity
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.utils.Undo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Keeps the conversation list entries fresh between room list syncs.
 *
 * Owns the two write paths into the conversations table that don't come from the server's room
 * list: reflecting background message catch-ups (preview, activity, derived unread count) and the
 * optimistic local read state — plus the pending read markers that keep provably stale server
 * responses from reverting that read state. The room list sync remains the authority and
 * self-healing safeguard for everything else.
 */
@Suppress("TooManyFunctions")
class ConversationListUpdater @Inject constructor(
    private val chatDao: ChatMessagesDao,
    private val chatBlocksDao: ChatBlocksDao,
    private val conversationsDao: ConversationsDao
) {

    /**
     * Read markers that were written locally but whose delivery the server has not confirmed yet.
     *
     * A room list sync request can be answered before a marker sent at the same time reaches the
     * server, so the sync response carries a provably stale read state — applying it would revert
     * the conversation entry to unread until the next sync. While a marker is pending, such stale
     * responses are kept out of the merge; the entry is only released once a sync confirms the
     * marker (server read state caught up) or sending it ultimately failed, so the server's
     * authority is restored either way and marking as unread from another device stays possible.
     */
    private val pendingReadMarkers = ConcurrentHashMap<String, Int>()

    /**
     * Favorite flags applied locally but not yet confirmed by a server response; guarded in the
     * merge like the pending read markers.
     */
    private val pendingFavorites = ConcurrentHashMap<String, Boolean>()

    /**
     * A pin or unpin applied locally but not yet confirmed by a server response; guarded in the merge
     * like the pending favorite flags. The message it applies to is part of the entry: unpinning is
     * confirmed by the server reporting anything other than that message - which may well be another
     * message that is still pinned - not by it reporting nothing pinned.
     */
    private data class PendingPin(val messageId: Long, val pinned: Boolean)

    private val pendingPins = ConcurrentHashMap<String, PendingPin>()

    /**
     * Pinned messages dismissed locally but not yet confirmed by a server response; guarded in the
     * merge like the pending pins themselves.
     */
    private val pendingHiddenPins = ConcurrentHashMap<String, Long>()

    /**
     * Rooms marked as unread from the conversation list whose server state doesn't reflect it yet.
     */
    private val pendingUnreadFlags = ConcurrentHashMap<String, Boolean>()

    /**
     * Archived flags applied locally but not yet confirmed by a server response.
     */
    private val pendingArchivedFlags = ConcurrentHashMap<String, Boolean>()

    /**
     * Tag assignments applied locally but not yet confirmed by a server response.
     */
    private val pendingTagIds = ConcurrentHashMap<String, List<String>>()

    /**
     * When a server response was last written to a room's row (or deleted it), as [System.nanoTime].
     *
     * The app cannot see when the server computed a response, only when it sent the request. So
     * the only order it can rely on is: a request sent after a response was written reflects at
     * least that state. Two requests in flight at the same time can be answered in either order.
     * Such an answer is still written, the later one wins, and the room is fetched again with
     * [roomRefetcher]: that request is sent after both answers were written, so it puts the row
     * right. In memory only, as the clock only orders events inside one process.
     */
    private val serverWrittenAt = ConcurrentHashMap<String, Long>()

    private val serverWriteLocks = ConcurrentHashMap<Long, Mutex>()

    /** Fetches a room again; set by the conversations repository, which can make the request. */
    @Volatile
    var roomRefetcher: ((User, String) -> Unit)? = null

    /**
     * Runs [block] holding the lock of [accountId] that orders server writes: a writer holds it from
     * [overlapsServerWrite] through its write. Only database work belongs in it. Not reentrant.
     */
    suspend fun <T> withServerWriteLock(accountId: Long, block: suspend () -> T): T =
        serverWriteLocks.getOrPut(accountId) { Mutex() }.withLock { block() }

    /**
     * Whether a server write to the room landed after the request sent at [requestedAtNanos], so
     * the order of the two answers is unknown.
     */
    fun overlapsServerWrite(internalConversationId: String, requestedAtNanos: Long): Boolean =
        serverWrittenAt[internalConversationId]?.let { requestedAtNanos - it < 0 } ?: false

    /**
     * Records a server write of the rows. Called holding [withServerWriteLock], before the write: a
     * write cancelled after the record only causes a needless refetch, never a missed one.
     */
    fun recordServerWrite(internalConversationIds: Collection<String>) {
        val now = System.nanoTime()
        internalConversationIds.forEach { serverWrittenAt[it] = now }
    }

    /**
     * The locally written but not yet server-confirmed read marker of the conversation, or null.
     */
    fun pendingReadMarker(internalConversationId: String): Int? = pendingReadMarkers[internalConversationId]

    /**
     * Registers a read marker sent from the conversation list (mark as read), so the merge guards
     * it exactly like a marker sent from an open chat.
     */
    fun markPendingReadMarker(internalConversationId: String, lastReadMessage: Int) {
        pendingReadMarkers[internalConversationId] = lastReadMessage
    }

    fun markPendingFavorite(internalConversationId: String, favorite: Boolean) {
        pendingFavorites[internalConversationId] = favorite
    }

    fun clearPendingFavorite(internalConversationId: String, favorite: Boolean) {
        pendingFavorites.remove(internalConversationId, favorite)
    }

    fun markPendingUnread(internalConversationId: String) {
        pendingUnreadFlags[internalConversationId] = true
    }

    fun clearPendingUnread(internalConversationId: String) {
        pendingUnreadFlags.remove(internalConversationId)
    }

    /**
     * Marking read replaces a pending mark as unread of the same conversation, whose work is cancelled
     * and never releases its guard. Federated conversations send no [lastReadMessage] to guard.
     */
    fun switchToPendingMarkAsRead(internalConversationId: String, lastReadMessage: Int?) {
        clearPendingUnread(internalConversationId)
        lastReadMessage?.let { markPendingReadMarker(internalConversationId, it) }
    }

    /** Marking unread replaces a pending read marker of the same conversation, for the same reason. */
    fun switchToPendingMarkAsUnread(internalConversationId: String) {
        pendingReadMarkers.remove(internalConversationId)
        markPendingUnread(internalConversationId)
    }

    fun markPendingArchived(internalConversationId: String, archived: Boolean) {
        pendingArchivedFlags[internalConversationId] = archived
    }

    fun clearPendingArchived(internalConversationId: String, archived: Boolean) {
        pendingArchivedFlags.remove(internalConversationId, archived)
    }

    fun markPendingTags(internalConversationId: String, tagIds: List<String>) {
        pendingTagIds[internalConversationId] = tagIds
    }

    fun clearPendingTags(internalConversationId: String, tagIds: List<String>) {
        pendingTagIds.remove(internalConversationId, tagIds)
    }

    /**
     * Releases a pending read marker: called when a room list sync confirmed it or when sending it
     * ultimately failed. Only removes [lastReadMessage] itself, so a newer marker written in the
     * meantime stays pending.
     */
    fun clearPendingReadMarker(internalConversationId: String, lastReadMessage: Int) {
        pendingReadMarkers.remove(internalConversationId, lastReadMessage)
    }

    /**
     * Optimistically writes the user's read state into the conversation entry, so the
     * conversation list reflects it immediately — before (and independent of) the read marker
     * reaching the server. The unread count is recounted from the cached messages above the new
     * marker. The server stays the authority: the next room list sync re-asserts its state, with
     * [pendingReadMarkers] bridging the window until the marker's delivery is confirmed. Like marking
     * read from the list, it replaces a pending mark as unread.
     */
    suspend fun updateLocalReadState(target: ChatMessageSyncer.SyncTarget, lastReadMessage: Int) {
        val conversation =
            conversationsDao.getConversationForUser(target.accountId, target.roomToken).first() ?: return
        val unreadMessages = chatDao.countMessagesNewerThan(
            internalConversationId = target.internalConversationId,
            messageId = lastReadMessage.toLong(),
            excludedActorId = target.user.userId!!
        )
        switchToPendingMarkAsRead(target.internalConversationId, lastReadMessage)
        conversationsDao.updateReadState(conversation.internalId, lastReadMessage, unreadMessages)
        Log.d(TAG, "Local read state for room ${target.roomToken}: lastRead=$lastReadMessage, unread=$unreadMessages")
    }

    /**
     * Stores the last message read by all participants, which the server reports in the response to a
     * read marker, so that the read check marks of the user's own messages are up to date without a
     * further request.
     */
    suspend fun updateLastCommonRead(internalConversationId: String, lastCommonRead: Int) {
        conversationsDao.updateLastCommonRead(internalConversationId, lastCommonRead)
    }

    /**
     * Writes the read state for a message the user marked as unread: the read marker moves back to
     * [lastReadMessage] and the conversation is left with at least one unread message, so the entry
     * shows as unread right away.
     *
     * The guard for this is [pendingUnreadFlags], not [pendingReadMarkers]: a read marker that moves
     * backwards can only be recognised as "not yet reflected by the server" through the unread count,
     * since the server keeps reporting the higher marker until it has processed the new one. A pending
     * read marker is dropped, as it would keep the unread count from following the server.
     *
     * The unread count is derived from the cached messages, own messages included - the marker now sits
     * below them, so they are unread as well - and never falls below one, for the case where the cache
     * holds nothing above the marker.
     */
    suspend fun updateLocalUnreadState(target: ChatMessageSyncer.SyncTarget, lastReadMessage: Int) {
        val conversation =
            conversationsDao.getConversationForUser(target.accountId, target.roomToken).first() ?: return
        val countedMessages = chatDao.countMessagesNewerThanIncludingOwn(
            internalConversationId = target.internalConversationId,
            messageId = lastReadMessage.toLong()
        )
        val unreadMessages = maxOf(countedMessages, 1)

        switchToPendingMarkAsUnread(target.internalConversationId)
        conversationsDao.updateReadState(conversation.internalId, lastReadMessage, unreadMessages)
        Log.d(TAG, "Local unread state for room ${target.roomToken}: lastRead=$lastReadMessage, unread=$unreadMessages")
    }

    /**
     * Writes the pinned message into the conversation entry, so the pinned banner reacts to pinning and
     * unpinning right away instead of waiting for the request and the room refresh that follows it.
     * Returns the action that restores the previous state, or null when the conversation isn't cached.
     */
    suspend fun updateLocalPinnedMessage(
        target: ChatMessageSyncer.SyncTarget,
        messageId: Long,
        pinned: Boolean
    ): Undo? {
        val conversation = withContext(Dispatchers.IO) {
            conversationsDao.getConversationForUser(target.accountId, target.roomToken).first()
        } ?: return null

        val previousPinnedId = conversation.lastPinnedId
        val previousHiddenPinnedId = conversation.hiddenPinnedId
        val pinnedId = messageId.takeIf { pinned }

        pendingPins[target.internalConversationId] = PendingPin(messageId, pinned)
        withContext(Dispatchers.IO) {
            conversationsDao.updateConversation(
                conversation.copy(
                    lastPinnedId = pinnedId,
                    // a message pinned again must not stay dismissed
                    hiddenPinnedId = conversation.hiddenPinnedId.takeUnless { it == pinnedId }
                )
            )
        }

        return {
            pendingPins.remove(target.internalConversationId, PendingPin(messageId, pinned))
            withContext(Dispatchers.IO) {
                conversationsDao.getConversationForUser(target.accountId, target.roomToken).first()
                    ?.takeIf { it.lastPinnedId == pinnedId }
                    ?.let { current ->
                        conversationsDao.updateConversation(
                            current.copy(lastPinnedId = previousPinnedId, hiddenPinnedId = previousHiddenPinnedId)
                        )
                    }
            }
        }
    }

    /**
     * Dismisses the pinned message in the conversation entry, so the banner disappears on the tap
     * instead of after the request and the room refresh that follows it. Returns the action that
     * brings it back, or null when the conversation isn't cached.
     */
    suspend fun updateLocalHiddenPinnedMessage(target: ChatMessageSyncer.SyncTarget, messageId: Long): Undo? {
        val conversation = withContext(Dispatchers.IO) {
            conversationsDao.getConversationForUser(target.accountId, target.roomToken).first()
        } ?: return null

        val previousHiddenPinnedId = conversation.hiddenPinnedId

        pendingHiddenPins[target.internalConversationId] = messageId
        withContext(Dispatchers.IO) {
            conversationsDao.updateConversation(conversation.copy(hiddenPinnedId = messageId))
        }

        return {
            pendingHiddenPins.remove(target.internalConversationId, messageId)
            withContext(Dispatchers.IO) {
                conversationsDao.getConversationForUser(target.accountId, target.roomToken).first()
                    ?.takeIf { it.hiddenPinnedId == messageId }
                    ?.let { current ->
                        conversationsDao.updateConversation(current.copy(hiddenPinnedId = previousHiddenPinnedId))
                    }
            }
        }
    }

    /**
     * Releases the guard for a dismissed pinned message whose request has completed, for the same
     * reason [clearPendingPinnedMessage] does.
     */
    fun clearPendingHiddenPinnedMessage(internalConversationId: String) {
        pendingHiddenPins.remove(internalConversationId)
    }

    /**
     * Releases the guard for a pin or unpin whose request has completed. Waiting for the server to
     * report the very message that was pinned would never happen if somebody else pinned another one
     * in the meantime, and the conversation's pinned message would stop following the server at all.
     */
    fun clearPendingPinnedMessage(internalConversationId: String) {
        pendingPins.remove(internalConversationId)
    }

    /**
     * Keeps provably stale local-action state out of the merge of server responses (the room
     * list sync and the single-room refresh): a response computed before a concurrently sent
     * change — read marker, mark as unread, favorite flag, tag assignment — reached the server
     * still reports the old state, and applying it would revert the conversation entry until the
     * next sync. While a change for the room is pending and the server hasn't reflected it yet,
     * the local state is kept; once the server confirms it (or moved past it, e.g. read further
     * or unfavorited on another device after confirmation) the pending change is released and
     * the server state applies unchanged, so the server stays the authority.
     */
    fun preservePendingLocalState(
        previousConversations: Map<String, ConversationEntity>,
        conversationsFromServer: List<ConversationEntity>
    ): List<ConversationEntity> =
        conversationsFromServer.map { serverItem ->
            val previous = previousConversations[serverItem.internalId]
                ?: return@map serverItem
            var guarded = guardPendingReadMarker(serverItem, previous)
            guarded = guardPendingUnread(guarded, previous)
            guarded = guardPendingFavorite(guarded, previous)
            guarded = guardPendingPinnedId(guarded, previous)
            guarded = guardPendingHiddenPinnedId(guarded, previous)
            guarded = guardPendingArchived(guarded, previous)
            guarded = guardPendingTags(guarded, previous)
            guarded
        }

    private fun guardPendingReadMarker(
        serverItem: ConversationEntity,
        previous: ConversationEntity
    ): ConversationEntity {
        val pendingMarker = pendingReadMarker(serverItem.internalId) ?: return serverItem

        return if (serverItem.lastReadMessage < pendingMarker) {
            Log.d(
                TAG,
                "Keeping local read state for room ${serverItem.token}: server lastRead=" +
                    "${serverItem.lastReadMessage} is behind the pending read marker $pendingMarker"
            )
            serverItem.copy(
                lastReadMessage = previous.lastReadMessage,
                unreadMessages = previous.unreadMessages
            )
        } else {
            clearPendingReadMarker(serverItem.internalId, pendingMarker)
            serverItem
        }
    }

    private fun guardPendingUnread(serverItem: ConversationEntity, previous: ConversationEntity): ConversationEntity {
        if (!pendingUnreadFlags.containsKey(serverItem.internalId)) {
            return serverItem
        }

        return if (serverItem.unreadMessages > 0) {
            clearPendingUnread(serverItem.internalId)
            serverItem
        } else {
            serverItem.copy(
                lastReadMessage = previous.lastReadMessage,
                unreadMessages = previous.unreadMessages
            )
        }
    }

    private fun guardPendingFavorite(serverItem: ConversationEntity, previous: ConversationEntity): ConversationEntity {
        val desired = pendingFavorites[serverItem.internalId] ?: return serverItem

        return if (serverItem.favorite == desired) {
            clearPendingFavorite(serverItem.internalId, desired)
            serverItem
        } else {
            serverItem.copy(favorite = previous.favorite)
        }
    }

    private fun guardPendingPinnedId(serverItem: ConversationEntity, previous: ConversationEntity): ConversationEntity {
        val pending = pendingPins[serverItem.internalId] ?: return serverItem
        val serverPinnedId = serverItem.lastPinnedId ?: NO_PINNED_MESSAGE

        val confirmed = if (pending.pinned) {
            serverPinnedId == pending.messageId
        } else {
            serverPinnedId != pending.messageId
        }

        return if (confirmed) {
            pendingPins.remove(serverItem.internalId, pending)
            serverItem
        } else {
            serverItem.copy(lastPinnedId = previous.lastPinnedId, hiddenPinnedId = previous.hiddenPinnedId)
        }
    }

    private fun guardPendingHiddenPinnedId(
        serverItem: ConversationEntity,
        previous: ConversationEntity
    ): ConversationEntity {
        val desired = pendingHiddenPins[serverItem.internalId] ?: return serverItem

        return if (serverItem.hiddenPinnedId == desired) {
            pendingHiddenPins.remove(serverItem.internalId, desired)
            serverItem
        } else {
            serverItem.copy(hiddenPinnedId = previous.hiddenPinnedId)
        }
    }

    private fun guardPendingArchived(serverItem: ConversationEntity, previous: ConversationEntity): ConversationEntity {
        val desired = pendingArchivedFlags[serverItem.internalId] ?: return serverItem

        return if (serverItem.hasArchived == desired) {
            clearPendingArchived(serverItem.internalId, desired)
            serverItem
        } else {
            serverItem.copy(hasArchived = previous.hasArchived)
        }
    }

    private fun guardPendingTags(serverItem: ConversationEntity, previous: ConversationEntity): ConversationEntity {
        val desired = pendingTagIds[serverItem.internalId] ?: return serverItem

        return if (serverItem.tagIds == desired) {
            clearPendingTags(serverItem.internalId, desired)
            serverItem
        } else {
            serverItem.copy(tagIds = previous.tagIds)
        }
    }

    /**
     * Reflects a background catch-up in the conversation list: the room's cached conversation
     * entry is updated with the newest persisted message, its activity timestamp and a locally
     * derived unread count, so the list is up to date the moment it is opened — before the room
     * list sync (which stays in place as the authority and self-healing safeguard) has answered.
     *
     * Concurrency: runs inside the per-room catch-up mutex and writes via a single guarded UPDATE
     * that only applies when the derived state is newer than the stored one, so a concurrently
     * finishing room list sync can neither be overwritten with older data nor interleave with a
     * read-modify-write. Thread catch-ups don't describe the room itself and are skipped.
     *
     * A response with a lower activity defeats that guard, e.g. a room refresh after the newest
     * message was deleted. So when another server write of the room landed while the message was
     * being fetched, the room is fetched again (see [serverWrittenAt]).
     *
     * Unlike [preservePendingLocalState], this path doesn't merge against a server response, so a
     * pending read marker can't be guarded the same way — but the marker is still consulted as the
     * unread count's baseline: a read marker registered here (e.g. from the open chat) may not
     * have committed its own [ConversationsDao.updateReadState] write to this row yet by the time a
     * concurrently running catch-up reads [ConversationEntity.lastReadMessage], which would
     * otherwise derive the count from a stale, not-yet-advanced marker and regress an
     * already-read conversation back to unread. The pending marker is always at least as advanced
     * as what's actually stored, so taking the higher of the two closes that race without
     * suppressing unread detection for a message that is genuinely newer than the marker.
     */
    suspend fun updateConversationFromCatchUp(
        target: ChatMessageSyncer.SyncTarget,
        outcome: ChatMessageSyncer.SyncOutcome
    ) {
        val newestMessage = outcome.newestPersistedMessage
        if (target.threadId != null || !outcome.persistedNewMessages || newestMessage == null) {
            return
        }
        val requestedAtNanos = outcome.newestMessageRequestedAtNanos
        val overlapped = withServerWriteLock(target.accountId) {
            val conversation = conversationsDao.getConversationForUser(target.accountId, target.roomToken).first()
                ?: return@withServerWriteLock false

            val lastReadMessage = maxOf(
                conversation.lastReadMessage,
                pendingReadMarker(target.internalConversationId) ?: 0
            )
            val unreadMessages = deriveUnreadMessagesCount(target, lastReadMessage)
            val overlapsOtherWrite = requestedAtNanos == null ||
                overlapsServerWrite(conversation.internalId, requestedAtNanos)
            val previousWrite = serverWrittenAt[conversation.internalId]
            recordServerWrite(listOf(conversation.internalId))
            val updatedRows = conversationsDao.updateConversationFromCatchUp(
                internalId = conversation.internalId,
                lastMessageJson = LoganSquare.serialize(newestMessage),
                lastActivity = newestMessage.timestamp,
                unreadMessages = unreadMessages
            )
            if (updatedRows == 0) {
                // nothing was written, so no other answer has to be ordered against this one
                if (previousWrite == null) {
                    serverWrittenAt.remove(conversation.internalId)
                } else {
                    serverWrittenAt[conversation.internalId] = previousWrite
                }
            }
            Log.d(
                TAG,
                "Conversation list update for room ${target.roomToken} from catch-up " +
                    "(lastActivity=${newestMessage.timestamp}, unread=$unreadMessages): " +
                    if (updatedRows > 0) "applied" else "skipped, stored state is newer"
            )
            updatedRows > 0 && overlapsOtherWrite
        }
        if (overlapped) {
            Log.d(TAG, "Catch-up of room ${target.roomToken} overlapped another server write, fetching it again")
            roomRefetcher?.invoke(target.user, target.roomToken)
        }
    }

    /**
     * Derives the room's unread count from the cached messages, or [UNREAD_COUNT_UNKNOWN] when it
     * cannot be derived — the count is only trustworthy when the latest chat block reaches back to
     * the last read message. Own messages don't count: sending from another device advances the
     * server-side read marker, which the locally cached [lastReadMessage] may lag behind.
     */
    private suspend fun deriveUnreadMessagesCount(target: ChatMessageSyncer.SyncTarget, lastReadMessage: Int): Int {
        val latestBlock = if (lastReadMessage > 0) {
            chatBlocksDao.getLatestChatBlock(target.internalConversationId, null).first()
        } else {
            null
        }
        val blockReachesUnreadBoundary = latestBlock != null &&
            (latestBlock.oldestMessageId <= lastReadMessage || !latestBlock.hasHistory)

        return if (blockReachesUnreadBoundary) {
            chatDao.countMessagesNewerThan(
                internalConversationId = target.internalConversationId,
                messageId = lastReadMessage.toLong(),
                excludedActorId = target.user.userId!!
            )
        } else {
            UNREAD_COUNT_UNKNOWN
        }
    }

    companion object {
        private val TAG: String = ConversationListUpdater::class.java.simpleName

        /**
         * Marks that the unread count could not be derived locally; the guarded conversation
         * update keeps the stored count in that case.
         */
        private const val UNREAD_COUNT_UNKNOWN = -1

        /**
         * How a conversation entry expresses that no message is pinned.
         */
        private const val NO_PINNED_MESSAGE = 0L

        /**
         * System messages that never become a conversation's last message on the server, so a
         * locally derived conversation preview must skip them as well.
         */
        val LAST_MESSAGE_HIDDEN_SYSTEM_TYPES = setOf(
            ChatMessage.SystemMessageType.REACTION,
            ChatMessage.SystemMessageType.REACTION_REVOKED,
            ChatMessage.SystemMessageType.REACTION_DELETED,
            ChatMessage.SystemMessageType.MESSAGE_DELETED,
            ChatMessage.SystemMessageType.MESSAGE_EDITED,
            ChatMessage.SystemMessageType.POLL_VOTED
        )
    }
}
