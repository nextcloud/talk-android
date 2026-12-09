/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.threadsoverview

import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.models.json.chat.ChatMessageDto
import com.nextcloud.talk.models.json.threads.ThreadDto
import com.nextcloud.talk.models.json.threads.ThreadInfoDto

/**
 * Returns the recent threads, the most recent first, after the newly received [messages]: a thread with a new
 * message moves to the top and shows that message, and a new thread is added at the top. Messages that are not
 * newer than the last message of their thread are ignored. Other system messages update the title and the reply
 * count of a thread that is already in the list, and its last message if they change it (e.g. an edit or a delete).
 */
fun List<ThreadInfoDto>.withIncomingMessages(messages: List<ChatMessageDto>, limit: Int): List<ThreadInfoDto> {
    val threads = toMutableList()
    messages
        .filter { it.hasThread && it.threadId != null }
        .sortedBy { it.id }
        .forEach { message ->
            val index = threads.indexOfFirst { it.thread?.id?.toLong() == message.threadId }
            val known = threads.getOrNull(index)
            when (message.systemMessageType) {
                ChatMessage.SystemMessageType.DUMMY, null -> Unit
                ChatMessage.SystemMessageType.THREAD_CREATED -> {
                    if (known == null) threads.add(0, ThreadInfoDto(thread = newThread(message)))
                    return@forEach
                }
                else -> {
                    known?.thread?.let { threads[index] = known.updatedBySystemMessage(it, message) }
                    return@forEach
                }
            }
            if (message.id <= (known?.thread?.lastMessageId ?: 0)) return@forEach
            val isRoot = message.id == message.threadId
            val updated = ThreadInfoDto(
                thread = known?.thread?.updatedBy(message)?.copy(
                    lastMessageId = message.id.toInt(),
                    lastActivity = message.timestamp.toInt()
                ) ?: newThread(message),
                attendee = known?.attendee,
                first = known?.first ?: message.takeIf { isRoot },
                last = message
            )
            if (index >= 0) threads.removeAt(index)
            threads.add(0, updated)
        }
    return threads.take(limit)
}

private fun ThreadInfoDto.updatedBySystemMessage(thread: ThreadDto, message: ChatMessageDto): ThreadInfoDto {
    val changedMessage = message.parentMessage
    return copy(
        thread = thread.updatedBy(message),
        last = if (changedMessage != null && changedMessage.id == last?.id) changedMessage else last
    )
}

private fun ThreadDto.updatedBy(message: ChatMessageDto): ThreadDto =
    copy(
        title = message.threadTitle ?: title,
        numReplies = message.threadReplies ?: numReplies
    )

private fun newThread(message: ChatMessageDto): ThreadDto =
    ThreadDto(
        id = message.threadId!!.toInt(),
        roomToken = message.token.orEmpty(),
        title = message.threadTitle.orEmpty(),
        lastMessageId = message.id.toInt(),
        lastActivity = message.timestamp.toInt(),
        numReplies = message.threadReplies ?: 0
    )
