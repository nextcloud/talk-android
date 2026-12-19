/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.R
import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.chat.viewmodels.isSelectableMessage
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.CapabilitiesUtil.hasSpreedFeatureCapability
import com.nextcloud.talk.utils.ConversationUtils
import com.nextcloud.talk.utils.DateConstants
import com.nextcloud.talk.utils.DateUtils
import com.nextcloud.talk.utils.SpreedFeatures
import java.util.Date

private const val AGE_THRESHOLD_FOR_EDIT_MESSAGE = 86400000L
private const val AGE_THRESHOLD_FOR_DELETE_MESSAGE = 21600000L
private const val ACTOR_BOTS = "bots"

data class MessageActionsState(
    val showEmojiBar: Boolean,
    val selfReactions: Set<String>,
    val showEditInfo: Boolean,
    val lastEditedBy: String,
    val lastEditedAt: String,
    val showReply: Boolean,
    val showReplyPrivately: Boolean,
    val showOpenThread: Boolean,
    val showSelect: Boolean,
    val showForward: Boolean,
    val showEdit: Boolean,
    val showCopy: Boolean,
    val showCopyMessageLink: Boolean,
    val showMarkAsUnread: Boolean,
    val showRemind: Boolean,
    val showPin: Boolean,
    val isPinned: Boolean,
    val showTranslate: Boolean,
    val showShareToNote: Boolean,
    val showShare: Boolean,
    val showSave: Boolean,
    val showOpenInFiles: Boolean,
    val showDelete: Boolean
)

@Suppress("LongParameterList", "CyclomaticComplexMethod", "LongMethod")
internal fun buildMessageActionsState(
    message: ChatMessage,
    user: User?,
    conversation: ConversationModel?,
    hasChatPermission: Boolean,
    hasReactPermission: Boolean,
    spreedCapabilities: SpreedCapabilityDto,
    isOnline: Boolean,
    dateUtils: DateUtils,
    conversationThreadId: Long?
): MessageActionsState {
    val messageType = message.getCalculateMessageType()
    val messageHasFileAttachment = ChatMessage.MessageType.SINGLE_NC_ATTACHMENT_MESSAGE == messageType
    val messageHasRegularText = ChatMessage.MessageType.REGULAR_TEXT_MESSAGE == messageType && !message.isDeleted
    val messageHasCaptions = messageHasFileAttachment && message.message != "{file}" && !message.isDeleted

    val isOlderThanTwentyFourHours = message.createdAt
        .before(Date(System.currentTimeMillis() - AGE_THRESHOLD_FOR_EDIT_MESSAGE))
    val isOlderThanSixHours = message.createdAt
        .before(Date(System.currentTimeMillis() - AGE_THRESHOLD_FOR_DELETE_MESSAGE))

    val isUserAllowedByPrivileges = if (user == null) {
        false
    } else if (message.actorId == user.userId) {
        true
    } else if (conversation != null) {
        ConversationUtils.canModerate(conversation, spreedCapabilities)
    } else {
        false
    }

    val isNoTimeLimitOnNoteToSelf =
        hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.EDIT_MESSAGES_NOTE_TO_SELF) &&
            conversation?.type == ConversationEnums.ConversationType.NOTE_TO_SELF
    val isMessageBotOneToOne = message.actorType == ACTOR_BOTS &&
        (message.isOneToOneConversation || message.isFormerOneToOneConversation) &&
        !isOlderThanTwentyFourHours
    val messageIsEditable = hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.EDIT_MESSAGES) &&
        (messageHasRegularText || messageHasCaptions) &&
        !isOlderThanTwentyFourHours &&
        isUserAllowedByPrivileges &&
        hasChatPermission
    val isMessageEditable = isNoTimeLimitOnNoteToSelf || messageIsEditable || isMessageBotOneToOne

    val hasDeleteMessagesUnlimitedCapability =
        hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.DELETE_MESSAGES_UNLIMITED)
    val showMessageDeletionButton = when {
        !isUserAllowedByPrivileges -> false
        !hasDeleteMessagesUnlimitedCapability && isOlderThanSixHours -> false
        message.systemMessageType != ChatMessage.SystemMessageType.DUMMY -> false
        message.isDeleted -> false
        !hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.DELETE_MESSAGES) -> false
        !hasChatPermission -> false
        else -> true
    }

    val canPin = message.isOneToOneConversation ||
        (conversation != null && ConversationUtils.isParticipantOwnerOrModerator(conversation))
    val isConversationReadOnly = ConversationEnums.ConversationReadOnlyState.CONVERSATION_READ_ONLY ==
        conversation?.conversationReadOnlyState
    val isReactable = !message.isCommandMessage && !message.isDeletedCommentMessage && !message.isDeleted

    val showEmojiBar = hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.REACTIONS) &&
        hasReactPermission &&
        !isConversationReadOnly &&
        isReactable

    val editedTimestamp = message.lastEditTimestamp ?: 0L
    val showEditInfo = editedTimestamp != 0L && !message.isDeleted
    val lastEditedBy = if (showEditInfo) {
        message.lastEditActorDisplayName ?: ""
    } else {
        ""
    }
    val lastEditedAt = if (showEditInfo) {
        dateUtils.getLocalDateTimeStringFromTimestamp(editedTimestamp * DateConstants.SECOND_DIVIDER)
    } else {
        ""
    }

    val hasUserId = user?.userId?.isNotEmpty() == true && user.userId != "?"
    val hasUserActorId = message.actorType == "users" && message.actorId != conversation?.actorId

    val isClassifiedRoom = conversation != null && ConversationUtils.isClassified(conversation, spreedCapabilities)

    return MessageActionsState(
        showEmojiBar = showEmojiBar,
        selfReactions = message.reactionsSelf?.toSet() ?: emptySet(),
        showEditInfo = showEditInfo,
        lastEditedBy = lastEditedBy,
        lastEditedAt = lastEditedAt,
        showReply = message.replyable && hasChatPermission,
        showReplyPrivately = message.replyable &&
            hasUserId &&
            hasUserActorId &&
            conversation?.type != ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL &&
            isOnline &&
            !isClassifiedRoom,
        showOpenThread = message.isThread && conversationThreadId == null,
        showSelect = isSelectableMessage(
            isSystemMessage = ChatMessage.MessageType.SYSTEM_MESSAGE == messageType,
            isDeleted = message.isDeleted,
            messageId = message.jsonMessageId
        ),
        showForward = ChatMessage.MessageType.REGULAR_TEXT_MESSAGE == messageType &&
            !(message.isDeletedCommentMessage || message.isDeleted) &&
            isOnline &&
            !isClassifiedRoom,
        showEdit = isMessageEditable,
        showCopy = !message.isDeleted,
        showCopyMessageLink = !message.isDeleted &&
            ChatMessage.MessageType.SYSTEM_MESSAGE != messageType,
        showMarkAsUnread = hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.CHAT_READ_MARKER) &&
            ChatMessage.MessageType.SYSTEM_MESSAGE != messageType &&
            isOnline,
        showRemind = !message.isDeleted &&
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.REMIND_ME_LATER) &&
            isOnline,
        showPin = !message.isDeleted &&
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.PINNED_MESSAGES) &&
            isOnline &&
            canPin,
        isPinned = conversation?.lastPinnedId == message.jsonMessageId.toLong(),
        showTranslate = !message.isDeleted &&
            ChatMessage.MessageType.REGULAR_TEXT_MESSAGE == messageType &&
            CapabilitiesUtil.isTranslationsSupported(spreedCapabilities) &&
            isOnline,
        showShareToNote = !message.isDeleted &&
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.NOTE_TO_SELF) &&
            !ConversationUtils.isNoteToSelfConversation(conversation) &&
            isOnline &&
            !isClassifiedRoom,
        showShare = messageHasFileAttachment || (messageHasRegularText && isOnline),
        showSave = messageHasFileAttachment,
        showOpenInFiles = messageHasFileAttachment && isOnline,
        showDelete = showMessageDeletionButton && isOnline
    )
}

data class MessageActionsCallbacks(
    val onEmojiClick: (String) -> Unit = {},
    val onReply: () -> Unit = {},
    val onReplyPrivately: () -> Unit = {},
    val onOpenThread: () -> Unit = {},
    val onSelect: () -> Unit = {},
    val onForward: () -> Unit = {},
    val onEdit: () -> Unit = {},
    val onCopy: () -> Unit = {},
    val onCopyMessageLink: () -> Unit = {},
    val onMarkAsUnread: () -> Unit = {},
    val onRemind: () -> Unit = {},
    val onPin: () -> Unit = {},
    val onUnpin: () -> Unit = {},
    val onTranslate: () -> Unit = {},
    val onShareToNote: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onOpenInFiles: () -> Unit = {},
    val onDelete: () -> Unit = {}
)

/** Context menu of a sent message, see [MessageContextMenu]. Delete asks for a confirmation first. */
@Suppress("LongParameterList")
@Composable
fun MessageActionsContextMenu(
    messageId: Int,
    incoming: Boolean,
    actionsState: MessageActionsState,
    callbacks: MessageActionsCallbacks,
    tracker: MessageContextMenuTracker,
    boundsRegistry: MessageBoundsRegistry,
    onDismiss: () -> Unit,
    isOpen: Boolean = true,
    onClosed: () -> Unit = {},
    messageContent: @Composable () -> Unit
) {
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    MessageContextMenu(
        messageId = messageId,
        incoming = incoming,
        tracker = tracker,
        boundsRegistry = boundsRegistry,
        reactions = if (actionsState.showEmojiBar) {
            MessageMenuReactions(actionsState.selfReactions, callbacks.onEmojiClick)
        } else {
            null
        },
        entries = messageMenuEntries(actionsState, callbacks, onDeleteRequest = { showDeleteConfirmation = true }),
        onDismiss = onDismiss,
        isOpen = isOpen,
        onClosed = onClosed,
        header = if (actionsState.showEditInfo) {
            { EditedInfo(editedBy = actionsState.lastEditedBy, editedAt = actionsState.lastEditedAt) }
        } else {
            null
        },
        messageContent = messageContent
    )

    if (showDeleteConfirmation) {
        DeleteConfirmationDialog(
            onConfirm = {
                callbacks.onDelete()
                onDismiss()
            },
            onDismiss = { showDeleteConfirmation = false }
        )
    }
}

/** Entries shown before "More" in a long menu, most important first. */
private val primaryEntryKeys = listOf("reply", "edit", "copy", "forward")

@Suppress("CyclomaticComplexMethod", "LongMethod")
@Composable
internal fun messageMenuEntries(
    state: MessageActionsState,
    callbacks: MessageActionsCallbacks,
    onDeleteRequest: () -> Unit
): List<MessageMenuEntry> {
    val entries = mutableListOf<MessageMenuEntry>()
    fun add(show: Boolean, key: String, iconRes: Int, text: String, onClick: () -> Unit) {
        if (show) {
            val priority = primaryEntryKeys.indexOf(key).takeIf { it >= 0 } ?: Int.MAX_VALUE
            entries.add(
                MessageMenuEntry(key = key, iconRes = iconRes, text = text, priority = priority, onClick = onClick)
            )
        }
    }
    add(state.showReply, "reply", R.drawable.ic_reply, stringResource(R.string.nc_reply), callbacks.onReply)
    add(
        state.showReplyPrivately,
        "reply_privately",
        R.drawable.ic_reply,
        stringResource(R.string.nc_reply_privately),
        callbacks.onReplyPrivately
    )
    add(
        state.showOpenThread,
        "open_thread",
        R.drawable.outline_forum_24,
        stringResource(R.string.open_thread),
        callbacks.onOpenThread
    )
    add(
        state.showSelect,
        "select",
        R.drawable.ic_check_circle_outlined,
        stringResource(R.string.nc_select_message),
        callbacks.onSelect
    )
    add(
        state.showForward,
        "forward",
        R.drawable.forward_24,
        stringResource(R.string.nc_forward_message),
        callbacks.onForward
    )
    add(state.showEdit, "edit", R.drawable.ic_edit_24, stringResource(R.string.nc_edit_message), callbacks.onEdit)
    add(
        state.showCopy,
        "copy",
        R.drawable.ic_content_copy,
        stringResource(R.string.nc_copy_message),
        callbacks.onCopy
    )
    add(
        state.showCopyMessageLink,
        "copy_link",
        R.drawable.ic_open_in_new,
        stringResource(R.string.nc_copy_message_link),
        callbacks.onCopyMessageLink
    )
    add(
        state.showMarkAsUnread,
        "mark_unread",
        R.drawable.ic_mark_chat_unread_24px,
        stringResource(R.string.nc_mark_as_unread),
        callbacks.onMarkAsUnread
    )
    add(
        state.showRemind,
        "remind",
        R.drawable.ic_timer_black_24dp,
        stringResource(R.string.nc_remind),
        callbacks.onRemind
    )
    if (state.isPinned) {
        add(state.showPin, "unpin", R.drawable.keep_off_24px, stringResource(R.string.unpin_message), callbacks.onUnpin)
    } else {
        add(state.showPin, "pin", R.drawable.keep_24px, stringResource(R.string.pin_message), callbacks.onPin)
    }
    add(
        state.showTranslate,
        "translate",
        R.drawable.ic_baseline_translate_24,
        stringResource(R.string.translate),
        callbacks.onTranslate
    )
    add(
        state.showShareToNote,
        "share_to_note",
        R.drawable.ic_edit_note_24,
        stringResource(R.string.add_to_notes),
        callbacks.onShareToNote
    )
    add(state.showShare, "share", R.drawable.ic_share_action, stringResource(R.string.share), callbacks.onShare)
    add(
        state.showSave,
        "save",
        R.drawable.baseline_download_24,
        stringResource(R.string.nc_save_message),
        callbacks.onSave
    )
    add(
        state.showOpenInFiles,
        "open_in_files",
        R.drawable.ic_exit_to_app_black_24dp,
        stringResource(R.string.open_in_files_app),
        callbacks.onOpenInFiles
    )
    if (state.showDelete) {
        entries.add(
            MessageMenuEntry(
                key = "delete",
                iconRes = R.drawable.ic_delete,
                text = stringResource(R.string.nc_delete),
                isDestructive = true,
                keepsMenuOpen = true,
                onClick = onDeleteRequest
            )
        )
    }
    return entries
}

@Composable
private fun EditedInfo(editedBy: String, editedAt: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
    ) {
        if (editedBy.isNotEmpty()) {
            Text(
                text = stringResource(R.string.message_last_edited_by, editedBy),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (editedAt.isNotEmpty()) {
            Text(
                text = editedAt,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DeleteConfirmationDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                painter = painterResource(R.drawable.ic_delete_black_24dp),
                contentDescription = null
            )
        },
        title = { Text(stringResource(R.string.nc_delete_message)) },
        text = { Text(stringResource(R.string.message_delete_are_you_sure)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.nc_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.nc_cancel))
            }
        }
    )
}

@Preview(showBackground = true, name = "Light")
@Preview(showBackground = true, name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(showBackground = true, name = "RTL · Arabic", locale = "ar")
@Composable
private fun PreviewMessageActionsContextMenu() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    val previewState = MessageActionsState(
        showEmojiBar = true,
        selfReactions = setOf("👍", "❤️"),
        showEditInfo = true,
        lastEditedBy = "Alice",
        lastEditedAt = "12:30",
        showReply = true,
        showReplyPrivately = true,
        showOpenThread = false,
        showSelect = true,
        showForward = true,
        showEdit = true,
        showCopy = true,
        showCopyMessageLink = true,
        showMarkAsUnread = true,
        showRemind = true,
        showPin = true,
        isPinned = false,
        showTranslate = true,
        showShareToNote = true,
        showShare = true,
        showSave = false,
        showOpenInFiles = false,
        showDelete = true
    )
    MaterialTheme(colorScheme = colorScheme) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest) {
            MessageActionsContextMenu(
                messageId = 1,
                incoming = true,
                actionsState = previewState,
                callbacks = MessageActionsCallbacks(),
                tracker = remember { MessageContextMenuTracker() },
                boundsRegistry = remember { MessageBoundsRegistry() },
                onDismiss = {}
            ) {
                Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.CenterStart) {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Text("Hello there!", modifier = Modifier.padding(12.dp))
                    }
                }
            }
        }
    }
}
