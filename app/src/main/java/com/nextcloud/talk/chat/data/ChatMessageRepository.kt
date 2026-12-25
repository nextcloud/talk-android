/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.data

import android.os.Bundle
import com.nextcloud.talk.chat.data.io.LifecycleAwareManager
import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.data.database.model.ChatMessageEntity
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.chat.ChatMessageDto
import com.nextcloud.talk.models.json.chat.ChatOverallSingleMessage
import com.nextcloud.talk.models.json.generic.GenericOverall
import kotlinx.coroutines.flow.Flow

@Suppress("TooManyFunctions")
interface ChatMessageRepository : LifecycleAwareManager {

    enum class LoadMoreDirection {
        OLDER,
        NEWER
    }

    data class MessagesRange(val oldestMessageId: Long, val newestMessageId: Long)

    /**
     * Stream of a list of messages to be handled using the associated boolean
     * false for past messages, true for future messages.
     */
    val messageFlow: Flow<Triple<Boolean, Boolean, List<ChatMessage>>>

    val updateMessageFlow: Flow<ChatMessage>

    val lastCommonReadFlow: Flow<Int>

    val lastReadMessageFlow: Flow<Int>

    val roomRefreshFlow: Flow<Unit>

    val incomingMessageFlow: Flow<Unit>

    /** Emits the newly received messages that belong to a thread, including thread replies and new threads. */
    val incomingThreadMessageFlow: Flow<List<ChatMessageDto>>

    val isLoadingFlow: Flow<Boolean>

    // /**
    //  * Used for informing the user of the underlying processing behind offline support, [String] is the key
    //  * which is handled in a switch statement in ChatActivity.
    //  */
    // val generalUIFlow: Flow<String>

    // val removeMessageFlow: Flow<ChatMessage>

    fun initData(currentUser: User, credentials: String, urlForChatting: String, roomToken: String, threadId: Long?)

    fun updateConversation(conversationModel: ConversationModel)

    suspend fun loadInitialMessages(withNetworkParams: Bundle)

    suspend fun startMessagePolling(hasHighPerformanceBackend: Boolean)

    /**
     * Performs a one-time non-blocking fetch of messages newer than the latest known message.
     * Use this to immediately refresh chat after local actions (e.g. file share) that create
     * server-side messages which would otherwise only appear after the next insurance-request cycle.
     *
     * @return `true` if at least one new message was received, `false` when the server returned
     *         304 Not Modified or an empty message list.
     */
    suspend fun fetchNewMessages(): Boolean

    /**
     * Optimistically writes the user's read state into the local conversation entry, so the
     * conversation list reflects it immediately. Sending the read marker to the server is the
     * caller's concern; the next room list sync re-asserts the server state either way.
     */
    suspend fun updateLocalReadState(lastReadMessage: Int)

    /**
     * Writes the local read state for a message the user marked as unread: the read marker moves back
     * to [lastReadMessage] and the conversation keeps at least one unread message until the server
     * reports its own unread state.
     */
    suspend fun updateLocalUnreadState(lastReadMessage: Int)

    /**
     * Registers [lastReadMessage] as a pending read marker synchronously, without going through
     * [updateLocalReadState]'s suspending database reads first. Call this before launching the
     * actual local write: leaving the chat can race a room list sync triggered by the conversation
     * list resuming at (almost) the same time, and that sync's response must find the marker
     * already pending to guard against a server state it computed before the marker was sent -
     * a gap of even a couple hundred milliseconds while registration waits on database reads is
     * enough for that race to lose.
     */
    fun markPendingReadMarker(lastReadMessage: Int)

    /**
     * Loads messages from local storage. If the messages are not found, then it
     * synchronizes the database with the server, before retrying exactly once. Only
     * emits to [messageFlow] if the message list is not empty.
     *
     * [withNetworkParams] credentials and url
     */
    suspend fun loadMoreMessages(
        anchorMessageId: Long,
        direction: LoadMoreDirection,
        roomToken: String,
        withMessageLimit: Int,
        withNetworkParams: Bundle
    ): MessagesRange?

    /**
     * Gets a individual message.
     */
    fun getMessage(messageId: Long, bundle: Bundle): Flow<ChatMessage>

    /**
     * Emits the locally stored message and again on every change of it, e.g. of its reactions.
     */
    fun observeMessage(messageId: Long): Flow<ChatMessage>

    @Deprecated("getMessage(messageId: Long, bundle: Bundle)")
    suspend fun getParentMessageById(messageId: Long): Flow<ChatMessage>

    suspend fun fetchMissingParents(conversationId: String, parentIds: List<Long>)

    fun observeParentMessages(parentIds: List<Long>): Flow<List<ChatMessage>>

    /**
     * Writes reply counts, keyed by thread id, into the cached root messages of those threads.
     */
    suspend fun updateThreadReplies(threadReplies: Map<Long, Int>)

    /**
     * Emits the highest reply count stored on the cached messages of [threadId], or null while none is cached.
     */
    fun observeThreadReplies(internalConversationId: String, threadId: Long): Flow<Int?>

    @Suppress("LongParameterList")
    suspend fun sendChatMessage(
        credentials: String,
        url: String,
        message: String,
        displayName: String,
        replyTo: Int,
        sendWithoutNotification: Boolean,
        referenceId: String,
        threadTitle: String?
    ): Flow<Result<ChatMessage?>>

    /**
     * Resets a previously failed temporary message back to PENDING so it can be handed to
     * SendMessageWorker for another send attempt. Does not itself send anything.
     */
    suspend fun markMessageForResend(referenceId: String): Flow<Result<ChatMessage?>>

    /**
     * Marks the PENDING text messages of this conversation created before [createdBefore] (epoch
     * seconds) as FAILED, so the user can resend or delete them. Call only when no SendMessageWorker
     * work is left for the conversation: such a message would otherwise stay PENDING forever.
     * Returns the number of messages changed.
     */
    suspend fun failPendingMessagesWithoutSendWork(createdBefore: Long): Int

    /** The stored message of this conversation with the id [messageId], or null if it is not stored. */
    suspend fun getStoredMessage(messageId: Long): ChatMessage?

    @Suppress("LongParameterList")
    suspend fun addTemporaryMessage(
        message: CharSequence,
        displayName: String,
        replyTo: Int,
        sendWithoutNotification: Boolean,
        referenceId: String,
        replyToToken: String? = null
    ): Flow<Result<ChatMessage?>>

    @Suppress("LongParameterList")
    suspend fun addUploadPlaceholderMessage(
        localFileUri: String,
        fileName: String,
        caption: String,
        mimeType: String?,
        fileSize: Long,
        referenceId: String
    ): Flow<Result<ChatMessage?>>

    /**
     * Deletes the local upload placeholder for [referenceId], but only while it's still PENDING.
     * Returns false without deleting anything if the upload already finished (and was shared) by
     * the time this is called, so a late cancel can't hide an already-sent message.
     */
    suspend fun deleteTempMessageByReferenceId(referenceId: String): Boolean

    /**
     * Marks the upload placeholder for [referenceId] as failed, but only while it's still PENDING.
     * Does nothing if there is no such placeholder (yet).
     */
    suspend fun markUploadPlaceholderFailed(referenceId: String)

    /**
     * referenceId -> local file uri for every file-upload placeholder that is still in progress (a
     * temporary file message that has not failed). Lets the chat screen re-attach to uploads whose
     * worker is still running after it was recreated. Voice messages have no such placeholder and are
     * therefore excluded.
     */
    fun getUploadPlaceholders(internalConversationId: String): Flow<Map<String, String>>

    /**
     * Writes the new text into the local database before the server is asked, so the chat renders the
     * edit right away, and restores the previous text if the request fails or the server rejects the
     * edit (a message that is too old, for instance). The successful response is persisted as the
     * authoritative version.
     */
    suspend fun editChatMessage(
        credentials: String,
        url: String,
        messageId: Long,
        text: String
    ): Result<ChatOverallSingleMessage>

    /**
     * Marks the message as deleted locally before the server is asked, so the chat renders the deletion
     * right away, and reverts it if the request finally fails. [deletedPlaceholder] is the text the
     * bubble shows until the server's own wording arrives with the next sync.
     *
     * A successful result without a message means the server no longer knew the message, so the local
     * deletion stands with nothing left to report.
     */
    suspend fun deleteChatMessage(
        credentials: String,
        url: String,
        messageId: Long,
        deletedPlaceholder: String
    ): Result<ChatOverallSingleMessage?>

    suspend fun editTempChatMessage(message: ChatMessage, editedMessageText: String): Flow<Boolean>

    /**
     * Prepares the unsent temporary text messages of this conversation to be handed to
     * SendMessageWorker again: FAILED messages are set back to PENDING. Does not itself send anything.
     * Returns the reference ids of the PENDING messages, oldest first.
     */
    suspend fun markUnsentMessagesForResend(): List<String>

    suspend fun deleteTempMessage(chatMessage: ChatMessage)

    /**
     * Pins [messageId] in the local conversation entry before the server is asked, so the pinned banner
     * appears right away, and unpins it again if the request finally fails.
     */
    suspend fun pinMessage(credentials: String, url: String, pinUntil: Int, messageId: Long): Result<ChatMessage?>

    /**
     * Clears the pinned message in the local conversation entry before the server is asked. The room
     * refresh that follows reveals another pinned message if there is one.
     */
    suspend fun unPinMessage(credentials: String, url: String, messageId: Long): Result<ChatMessage?>

    /**
     * Dismisses the pinned message in the local conversation entry before the server is asked, so the
     * banner disappears right away, and brings it back if the request finally fails.
     */
    suspend fun hidePinnedMessage(credentials: String, url: String, messageId: Long): Result<Boolean>

    @Suppress("LongParameterList")
    suspend fun sendScheduledChatMessage(
        credentials: String,
        url: String,
        message: String,
        replyTo: Int?,
        sendWithoutNotification: Boolean,
        threadTitle: String?,
        threadId: Long?,
        sendAt: Int?
    ): Flow<Result<ChatOverallSingleMessage>>

    @Suppress("LongParameterList")
    suspend fun updateScheduledChatMessage(
        credentials: String,
        url: String,
        message: String,
        sendAt: Int?,
        sendWithoutNotification: Boolean
    ): Flow<Result<ChatMessage>>

    suspend fun deleteScheduledChatMessage(credentials: String, url: String): Flow<Result<GenericOverall>>

    suspend fun getScheduledChatMessages(credentials: String, url: String): Flow<Result<List<ChatMessage>>>

    suspend fun onSignalingChatMessageReceived(chatMessages: List<ChatMessageDto>)

    fun observeLatestMessages(internalConversationId: String): Flow<List<ChatMessageEntity>>

    fun observeMessagesForAnchor(internalConversationId: String, anchorMessageId: Long): Flow<List<ChatMessageEntity>>

    suspend fun loadMessageContext(messageId: Long, limit: Int, threadId: Long? = null): Result<MessagesRange>
}
