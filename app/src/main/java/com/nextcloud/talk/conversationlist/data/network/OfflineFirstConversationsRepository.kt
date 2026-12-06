/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Julius Linus <juliuslinus1@gmail.com>
 * SPDX-FileCopyrightText: 2024 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.conversationlist.data.network

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.net.ConnectivityManager
import android.util.Log
import com.nextcloud.talk.arbitrarystorage.ArbitraryStorageManager
import com.nextcloud.talk.chat.data.network.ChatMessageSyncer
import com.nextcloud.talk.chat.data.network.ChatNetworkDataSource
import com.nextcloud.talk.conversationlist.data.OfflineConversationsRepository
import com.nextcloud.talk.data.database.dao.ConversationsDao
import com.nextcloud.talk.data.database.mappers.asEntity
import com.nextcloud.talk.data.database.mappers.toDomainModel
import com.nextcloud.talk.data.database.model.ConversationEntity
import com.nextcloud.talk.data.network.NetworkMonitor
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.extensions.isPowerSaveMode
import com.nextcloud.talk.logger.Logger
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.CapabilitiesUtil.isUserStatusAvailable
import com.nextcloud.talk.utils.SpreedFeatures
import com.nextcloud.talk.utils.withRetry
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import retrofit2.HttpException
import javax.inject.Inject
import kotlin.collections.map
import kotlin.time.Duration.Companion.milliseconds

@Suppress("LongParameterList", "TooManyFunctions")
class OfflineFirstConversationsRepository @Inject constructor(
    private val dao: ConversationsDao,
    private val network: ConversationsNetworkDataSource,
    private val chatNetworkDataSource: ChatNetworkDataSource,
    private val networkMonitor: NetworkMonitor,
    private val chatMessageSyncer: ChatMessageSyncer,
    private val conversationListUpdater: ConversationListUpdater,
    private val arbitraryStorageManager: ArbitraryStorageManager,
    private val context: Context,
    private val logger: Logger
) : OfflineConversationsRepository {
    /**
     * The conversation list as a live view of the local database — the single source of truth.
     * Every write to the conversations table (room list sync, background message catch-up,
     * optimistic read state, drafts) reaches collectors reactively; [getRooms] only triggers the
     * background sync, which stays in place as the authority and self-healing safeguard.
     */
    override fun roomListFlow(accountId: Long): Flow<List<ConversationModel>> =
        dao.getConversationsForUser(accountId)
            .map { entities -> entities.map(ConversationEntity::toDomainModel) }
            .distinctUntilChanged()

    override val conversationFlow: Flow<ConversationModel>
        get() = _conversationFlow
    private val _conversationFlow: MutableSharedFlow<ConversationModel> = MutableSharedFlow()

    override val syncErrorFlow: Flow<OfflineConversationsRepository.SyncError>
        get() = _syncErrorFlow
    private val _syncErrorFlow: MutableSharedFlow<OfflineConversationsRepository.SyncError> = MutableSharedFlow()

    private val scope = CoroutineScope(Dispatchers.IO)

    /** One lock per account, held for the whole of a room list sync. See [syncRoomListExclusively]. */
    private val roomListSyncLocks = ConcurrentHashMap<Long, Mutex>()

    sealed interface ConversationResult {
        data class Found(val conversation: ConversationModel) : ConversationResult
        object NotFound : ConversationResult
    }

    override fun observeConversation(accountId: Long, roomToken: String): Flow<ConversationResult> =
        dao.getConversationForUser(
            accountId,
            roomToken
        )
            .map { entity ->
                if (entity == null) {
                    ConversationResult.NotFound
                } else {
                    ConversationResult.Found(entity.toDomainModel())
                }
            }

    override fun getRooms(user: User, forceFullSync: Boolean): Job =
        scope.launch {
            if (networkMonitor.isOnline.value) {
                val roomsWithNewMessages = getRoomsFromServer(
                    user,
                    forceFullSync = forceFullSync,
                    reportSyncError = true
                ) ?: return@launch
                // a launch of its own, so the returned job completes without waiting for the catch-up
                scope.launch { catchUpRooms(user, roomsWithNewMessages) }
            }
        }

    override suspend fun syncRooms(
        user: User,
        forceFullSync: Boolean,
        roomListTimeoutMillis: Long?
    ): List<ConversationEntity>? =
        // the sync blocks its thread on the request and on stored state, so it must not run on the caller's
        withContext(Dispatchers.IO) {
            getRoomsFromServer(
                user,
                forceFullSync = forceFullSync,
                roomListTimeoutMillis = roomListTimeoutMillis,
                reportSyncError = false
            )
        }

    @Suppress("Detekt.TooGenericExceptionCaught")
    override fun getRoom(user: User, roomToken: String): Job =
        scope.launch {
            // a fresh request is newer than every write that held the first response back, so it
            // applies, and the server's value stands whatever its activity is; the re-request is
            // made once: a response held back again waits for the next room list sync like before
            if (fetchRoom(user, roomToken)) fetchRoom(user, roomToken)
        }

    /**
     * Fetches the room from the server, merges the response into the stored entry and emits the
     * model; on a failure falls back to the locally stored conversation. Returns whether the merge
     * held the response back (dropped, or kept with the stored preview), so the entry does not
     * reflect it — the same cases the room list sync requests again.
     */
    @Suppress("Detekt.TooGenericExceptionCaught")
    private suspend fun fetchRoom(user: User, roomToken: String): Boolean {
        try {
            val requestedAtNanos = System.nanoTime()
            val model = chatNetworkDataSource.getRoom(user, roomToken)
            val existingEntity = dao.getConversationForUser(user.id!!, model.token).first()
            model.hiddenUpcomingEvent = existingEntity?.hiddenUpcomingEvent
            _conversationFlow.emit(model)
            val serverItem = model.asEntity()
            var heldBack = false
            // the entry is read again under the lock: a sync may have written it since
            conversationListUpdater.withServerWriteLock(user.id!!) {
                val previous = dao.getConversationForUser(user.id!!, model.token).first()
                    ?.let { mapOf(it.internalId to it) }.orEmpty()
                val entityList = conversationListUpdater.preservePendingLocalState(
                    previous,
                    listOf(serverItem),
                    requestedAtNanos,
                    user.userId
                )
                heldBack = responseHeldBack(serverItem, entityList)
                try {
                    // the write and its mark are one step even if the caller gives up meanwhile
                    withContext(NonCancellable) {
                        dao.upsertConversations(user.id!!, entityList)
                        conversationListUpdater.recordServerWrite(
                            entityList.map { it.internalId },
                            requestedAtNanos
                        )
                    }
                } catch (e: SQLiteConstraintException) {
                    Log.w(TAG, "Skipping conversation upsert for removed account ${user.id}", e)
                }
            }
            return heldBack
        } catch (e: Exception) {
            // In case network is offline, the call fails, or getRoom can't resolve a supported
            // conversation API version (e.g. capabilities not loaded yet)
            fallBackToLocalConversation(user, roomToken, e)
            return false
        }
    }

    /**
     * Whether the merge did not take the response's preview: the item was dropped, or kept with
     * the stored preview (the same test the room list sync uses to request a room again).
     */
    private fun responseHeldBack(serverItem: ConversationEntity, mergedItems: List<ConversationEntity>): Boolean =
        mergedItems.firstOrNull { it.internalId == serverItem.internalId }
            ?.let { it.lastMessage != serverItem.lastMessage || it.lastActivity != serverItem.lastActivity }
            ?: true

    private suspend fun fallBackToLocalConversation(user: User, roomToken: String, e: Throwable) {
        logger.e(TAG, "Failed to fetch room $roomToken from server", e)
        val id = user.id!!
        val model = getConversation(id, roomToken)
        if (model != null) {
            _conversationFlow.emit(model)
        } else {
            Log.e(TAG, "Conversation model not found on device database")
        }
    }

    override suspend fun updateConversation(conversationModel: ConversationModel) {
        val entity = conversationModel.asEntity()
        dao.updateConversation(entity)
    }

    override suspend fun getLocallyStoredConversation(user: User, roomToken: String): ConversationModel? {
        val id = user.id!!
        return getConversation(id, roomToken)
    }

    /**
     * Syncs [user]'s room list, returning the rooms whose messages should be caught up, or null
     * when the sync failed.
     *
     * [reportSyncError] lets a failure reach [syncErrorFlow]. The conversation list shows the errors
     * of its account that arrive there, so only the sync the list starts may report to it, not the
     * background sync of the same account.
     */
    @Suppress("Detekt.TooGenericExceptionCaught")
    private suspend fun getRoomsFromServer(
        user: User,
        forceFullSync: Boolean = false,
        roomListTimeoutMillis: Long? = null,
        reportSyncError: Boolean
    ): List<ConversationEntity>? {
        val accountId = user.id!!

        return try {
            if (roomListTimeoutMillis == null) {
                syncRoomListExclusively(user, forceFullSync)
            } else {
                // waiting for another sync of the account counts against the budget too
                withTimeout(roomListTimeoutMillis.milliseconds) { syncRoomListExclusively(user, forceFullSync) }
            }
        } catch (e: TimeoutCancellationException) {
            // the caller's run goes on, so this is a failed sync rather than a cancellation
            Log.w(TAG, "Room list sync for account $accountId ran out of its time budget")
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Something went wrong when fetching conversations", e)
            storeTimestamp(accountId, KEY_MODIFIED_SINCE, null)
            val hasCachedConversations = dao.getConversationsForUser(accountId).first().isNotEmpty()
            // Cached conversations do not help when the credentials were rejected, the user has to act on that.
            if (reportSyncError && (!hasCachedConversations || e.isUnauthorized())) {
                _syncErrorFlow.emit(OfflineConversationsRepository.SyncError(accountId, e))
            }
            null
        }
    }

    /**
     * Runs [syncRoomList] for [user] once no other sync of the same account is running.
     *
     * Each sync reads the stored conversations, merges its response into them and writes the
     * result, and a full sync deletes what its response no longer has. Syncs of one account are
     * started from several places (screen, pull to refresh, refresh tick, background worker), so
     * they are run one after the other: interleaved, a delta response written after a full sync
     * would put back a conversation the full sync had just deleted, and an older response would
     * overwrite newer state. The waiting sync also picks its `modifiedSince` from what the previous
     * one stored.
     */
    private suspend fun syncRoomListExclusively(user: User, forceFullSync: Boolean): List<ConversationEntity> =
        roomListSyncLocks.getOrPut(user.id!!) { Mutex() }.withLock {
            syncRoomList(user, modifiedSinceFor(user, forceFullSync))
        }

    /**
     * Fetches [user]'s room list, filtered by [modifiedSince] when set, and stores it, returning the
     * rooms whose messages should be caught up.
     */
    private suspend fun syncRoomList(user: User, modifiedSince: Long?): List<ConversationEntity> {
        val accountId = user.id!!
        val includeStatus = modifiedSince == null && isUserStatusAvailable(user)

        // taken before the request: a conversation that is written locally while it is in flight is
        // not something the response can be read as having left out
        val knownBeforeRequest = dao.getConversationIdsForUser(accountId).toSet()

        var requestedAtNanos = 0L
        val roomList = withRetry(
            retries = NETWORK_FETCH_RETRIES,
            initialDelayMillis = NETWORK_FETCH_RETRY_INITIAL_DELAY_MS,
            maxDelayMillis = NETWORK_FETCH_RETRY_MAX_DELAY_MS,
            retryOn = { !it.isUnauthorized() }
        ) {
            requestedAtNanos = System.nanoTime()
            network.getRooms(user, user.baseUrl!!, includeStatus, modifiedSince)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .blockingSingle()
        }

        val conversationsFromSync = roomList.conversations.map {
            it.asEntity(accountId)
        }

        var heldBackTokens = emptyList<String>()
        var landedFully = true
        val previousConversations = conversationListUpdater.withServerWriteLock(accountId) {
            val stored = dao.getConversationsForUser(accountId).first()
                .associateBy { it.internalId }

            val serverItems = if (includeStatus) {
                conversationsFromSync
            } else {
                keepCachedStatus(conversationsFromSync, stored)
            }

            val leftConversationIds = if (roomList.wasDelta) {
                emptyList()
            } else {
                determineLeftConversationIds(stored, conversationsFromSync).filter { it in knownBeforeRequest }
            }
            val conversationIdsToDelete = deletableAt(leftConversationIds, requestedAtNanos)
            val mergedItems =
                conversationListUpdater.preservePendingLocalState(stored, serverItems, requestedAtNanos, user.userId)
            heldBackTokens = tokensHeldBack(serverItems, mergedItems)
            landedFully = heldBackTokens.isEmpty() && conversationIdsToDelete.size == leftConversationIds.size
            // the write and its mark are one step even if the worker's time budget runs out meanwhile
            withContext(NonCancellable) {
                dao.syncConversationsForUser(
                    accountId = accountId,
                    serverItems = mergedItems,
                    conversationIdsToDelete = conversationIdsToDelete
                )
                conversationListUpdater.recordServerWrite(
                    mergedItems.map { it.internalId } + conversationIdsToDelete,
                    requestedAtNanos
                )
            }
            stored
        }

        rememberSyncedState(accountId, roomList, landedFully)
        // a fresh request is newer than every write that held the response back, so it applies, and
        // the server's value stands whatever its activity is, e.g. after the last message was deleted
        heldBackTokens.forEach { getRoom(user, it) }

        return getRoomsWithNewMessages(conversationsFromSync, previousConversations)
    }

    /** A conversation that holds state from a later request is not one this response can delete. */
    private fun deletableAt(leftConversationIds: List<String>, requestedAtNanos: Long) =
        leftConversationIds.filterNot { conversationListUpdater.hasNewerWrite(it, requestedAtNanos) }

    /**
     * The rooms of the response that the merge did not take: dropped, or kept with the stored
     * preview. The response is not fully reflected in the database for them.
     */
    private fun tokensHeldBack(serverItems: List<ConversationEntity>, mergedItems: List<ConversationEntity>) =
        serverItems.filter { item ->
            val merged = mergedItems.firstOrNull { it.internalId == item.internalId }
            merged == null || merged.lastMessage != item.lastMessage || merged.lastActivity != item.lastActivity
        }.map { it.token }

    override fun requireFullSync(accountId: Long) {
        storeTimestamp(accountId, KEY_LAST_FULL_SYNC_AT, null)
    }

    override suspend fun lastFullSyncAt(accountId: Long): Long? =
        withContext(Dispatchers.IO) { readTimestamp(accountId, KEY_LAST_FULL_SYNC_AT) }

    /**
     * The stored timestamp to send as `modifiedSince`, or null when the sync has to fetch the whole
     * list.
     *
     * Null is returned when [forceFullSync] is set, when the account uses the internal signaling
     * backend, when the last full sync is older than [FULL_SYNC_INTERVAL_MILLIS], and when no
     * timestamp is stored.
     */
    private fun modifiedSinceFor(user: User, forceFullSync: Boolean): Long? {
        val accountId = user.id!!
        val usesExternalSignaling = !user.externalSignalingServer?.externalSignalingServer.isNullOrEmpty()

        return if (!forceFullSync && usesExternalSignaling && fullSyncIsRecent(accountId)) {
            readTimestamp(accountId, KEY_MODIFIED_SINCE)
        } else {
            null
        }
    }

    private fun fullSyncIsRecent(accountId: Long): Boolean {
        val lastFullSyncAt = readTimestamp(accountId, KEY_LAST_FULL_SYNC_AT) ?: return false
        return System.currentTimeMillis() - lastFullSyncAt in 0 until FULL_SYNC_INTERVAL_MILLIS
    }

    override suspend fun isPeriodicSyncDue(user: User): Boolean =
        withContext(Dispatchers.IO) {
            modifiedSinceFor(user, forceFullSync = false) != null || !fullSyncIsRecent(user.id!!)
        }

    /**
     * Stores the timestamp [roomList] reported for the next request, and, when it was a full
     * response, the time of this full sync. Called after the response has been written to the
     * database. When the response did not [landedFully] — a room was held back by a newer write, or
     * a deletion was suppressed — the timestamp is not advanced, as the next delta would start past
     * the change of that room; a full response clears it, so the next sync is a full one.
     */
    private fun rememberSyncedState(accountId: Long, roomList: RoomListResult, landedFully: Boolean) {
        if (landedFully) {
            storeTimestamp(accountId, KEY_MODIFIED_SINCE, roomList.modifiedBefore)
        } else if (!roomList.wasDelta) {
            // a response that did not land in full has no timestamp the next delta could start from
            storeTimestamp(accountId, KEY_MODIFIED_SINCE, null)
        }
        if (!roomList.wasDelta) {
            storeTimestamp(accountId, KEY_LAST_FULL_SYNC_AT, System.currentTimeMillis())
        }
    }

    /** The timestamp stored under [key] for [accountId], or null when none is stored or it is not a positive number. */
    private fun readTimestamp(accountId: Long, key: String): Long? =
        arbitraryStorageManager.getStorageSetting(accountId, key, "")
            .blockingGet()
            ?.value
            ?.toLongOrNull()
            ?.takeIf { it > 0 }

    private fun storeTimestamp(accountId: Long, key: String, value: Long?) {
        arbitraryStorageManager.storeStorageSetting(accountId, key, value?.toString(), "")
    }

    private fun Exception.isUnauthorized(): Boolean = this is HttpException && code() == HTTP_UNAUTHORIZED

    /**
     * Determines the rooms whose messages should be caught up in the background: rooms with
     * activity newer than the last synced state (matching the iOS behavior) plus unread rooms that
     * have no cached messages yet (never-opened rooms).
     */
    private fun getRoomsWithNewMessages(
        conversationsFromSync: List<ConversationEntity>,
        previousConversations: Map<String, ConversationEntity>
    ): List<ConversationEntity> =
        conversationsFromSync.filter { room ->
            val previous = previousConversations[room.internalId]
            val activityAdvanced = previous == null || room.lastActivity > previous.lastActivity
            activityAdvanced ||
                (room.unreadMessages > 0 && !chatMessageSyncer.hasLocalChatBlock(room.internalId, null))
        }

    /**
     * Prefetches the messages of [rooms] into the local database so they are instantly visible
     * when a chat is opened. Runs after the room list sync; failures are logged and never affect
     * the conversation list itself, and cancellation propagates.
     *
     * The catch-up is skipped in battery saver mode and when background data is restricted on a
     * metered network (mirroring the Low Power Mode guard on iOS), and is bounded to the
     * [MAX_ROOMS_TO_CATCH_UP] most recently active rooms with [MAX_CONCURRENT_CATCH_UPS] parallel
     * requests, so a fresh install with many rooms cannot cause an unbounded request burst.
     */
    override suspend fun catchUpRooms(user: User, rooms: List<ConversationEntity>) {
        if (rooms.isEmpty() || !isCatchUpAllowed(user)) {
            return
        }

        val credentials = ApiUtils.getCredentials(user.username, user.token) ?: return

        val cappedRooms = rooms
            .sortedByDescending { it.lastActivity }
            .take(MAX_ROOMS_TO_CATCH_UP)
        if (cappedRooms.size < rooms.size) {
            Log.w(TAG, "Capping message catch-up to ${cappedRooms.size} of ${rooms.size} rooms")
        }

        Log.d(TAG, "Catching up messages for ${cappedRooms.size} rooms")
        coroutineScope {
            val semaphore = Semaphore(MAX_CONCURRENT_CATCH_UPS)
            cappedRooms.forEach { room ->
                launch {
                    semaphore.withPermit {
                        val target = ChatMessageSyncer.SyncTarget(
                            user = user,
                            roomToken = room.token,
                            threadId = null,
                            credentials = credentials,
                            urlForChatting = ApiUtils.getUrlForChat(CHAT_API_VERSION, user.baseUrl!!, room.token)
                        )
                        runCatching {
                            chatMessageSyncer.catchUpRoom(
                                target = target,
                                lastReadMessage = room.lastReadMessage,
                                unreadMessages = room.unreadMessages
                            )
                        }
                            .onFailure {
                                if (it is CancellationException) throw it
                                Log.e(TAG, "Message catch-up failed for room ${room.token}", it)
                            }
                    }
                }
            }
        }
    }

    private fun isCatchUpAllowed(user: User): Boolean =
        when {
            !user.hasSpreedFeatureCapability(SpreedFeatures.CHAT_KEEP_NOTIFICATIONS.value) -> {
                Log.d(TAG, "Server lacks ${SpreedFeatures.CHAT_KEEP_NOTIFICATIONS.value}, skipping message catch-up")
                false
            }

            !CapabilitiesUtil.isChatPreloadAllowed(user.capabilities?.spreedCapability) -> {
                Log.d(TAG, "Server turned off preloading, skipping message catch-up")
                false
            }

            context.isPowerSaveMode() -> {
                Log.d(TAG, "Battery saver is active, skipping message catch-up")
                false
            }

            isBackgroundDataRestricted() -> {
                Log.d(TAG, "Background data is restricted on a metered network, skipping message catch-up")
                false
            }

            else -> true
        }

    private fun isBackgroundDataRestricted(): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return connectivityManager.isActiveNetworkMetered &&
            connectivityManager.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }

    /**
     * Returns [conversations] with the stored user status of each, for a response that did not
     * carry one. The upsert replaces the row it writes, so a response fetched without
     * `includeStatus` would otherwise clear the status of every conversation it covers.
     */
    private fun keepCachedStatus(
        conversations: List<ConversationEntity>,
        previousConversations: Map<String, ConversationEntity>
    ): List<ConversationEntity> =
        conversations.map { item ->
            val previous = previousConversations[item.internalId] ?: return@map item
            item.copy(
                status = previous.status,
                statusClearAt = previous.statusClearAt,
                statusIcon = previous.statusIcon,
                statusMessage = previous.statusMessage
            )
        }

    private fun determineLeftConversationIds(
        previousConversations: Map<String, ConversationEntity>,
        conversationsFromSync: List<ConversationEntity>
    ): List<String> {
        if (conversationsFromSync.isEmpty() && previousConversations.isNotEmpty()) {
            // A sync that suddenly contains no conversations at all is most likely a broken or
            // partial server response. Deleting the local conversations in that case would also
            // wipe their cached chat messages and chat blocks via foreign key cascade, destroying
            // the offline cache. Skip and let a later successful sync reconcile.
            Log.w(
                TAG,
                "Sync returned no conversations while ${previousConversations.size} exist locally, " +
                    "skipping deletion of left conversations"
            )
            return emptyList()
        }

        val conversationsFromSyncIds = conversationsFromSync.map { it.internalId }.toSet()

        return previousConversations.keys.filterNot { it in conversationsFromSyncIds }
    }

    private suspend fun getConversation(accountId: Long, token: String): ConversationModel? {
        val entity = dao.getConversationForUser(accountId, token).first()
        return entity?.toDomainModel()
    }

    companion object {
        val TAG = OfflineFirstConversationsRepository::class.java.simpleName
        private const val CHAT_API_VERSION = 1
        private const val MAX_ROOMS_TO_CATCH_UP = 20
        private const val MAX_CONCURRENT_CATCH_UPS = 3
        private const val NETWORK_FETCH_RETRIES = 3
        private const val NETWORK_FETCH_RETRY_INITIAL_DELAY_MS = 1000L
        private const val NETWORK_FETCH_RETRY_MAX_DELAY_MS = 8000L
        private const val HTTP_UNAUTHORIZED = 401
        private const val FULL_SYNC_INTERVAL_MILLIS = 5 * 60 * 1000L
        private const val KEY_MODIFIED_SINCE = "conversation_list_modified_since"
        private const val KEY_LAST_FULL_SYNC_AT = "conversation_list_last_full_sync_at"
    }
}
