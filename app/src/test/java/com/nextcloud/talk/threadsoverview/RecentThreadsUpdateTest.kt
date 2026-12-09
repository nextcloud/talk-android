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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class RecentThreadsUpdateTest {

    private fun thread(id: Int, numReplies: Int = 1) =
        ThreadInfoDto(
            thread = ThreadDto(id = id, roomToken = TOKEN, title = "Thread $id", numReplies = numReplies),
            first = ChatMessageDto(id = id.toLong(), message = "root $id")
        )

    private fun message(
        id: Long,
        threadId: Long?,
        threadTitle: String? = "Thread $threadId",
        systemMessageType: ChatMessage.SystemMessageType = ChatMessage.SystemMessageType.DUMMY,
        parentMessage: ChatMessageDto? = null
    ) = ChatMessageDto(
        id = id,
        token = TOKEN,
        threadId = threadId,
        hasThread = threadId != null,
        timestamp = id,
        message = "message $id",
        systemMessageType = systemMessageType,
        threadTitle = threadTitle,
        threadReplies = 2,
        parentMessage = parentMessage
    )

    @Test
    fun aReplyMovesItsThreadToTheTopWithTheReplyAsLastMessage() {
        val current = listOf(thread(1), thread(2), thread(3))

        val result = current.withIncomingMessages(listOf(message(10, threadId = 3).apply { threadReplies = 5 }), LIMIT)

        assertEquals(listOf(3, 1, 2), result.map { it.thread?.id })
        assertEquals(10L, result[0].last?.id)
        assertEquals(5, result[0].thread?.numReplies)
        assertEquals(10, result[0].thread?.lastMessageId)
        assertSame(current[2].first, result[0].first)
    }

    @Test
    fun aNewThreadIsAddedAtTheTop() {
        val current = listOf(thread(1))

        val result = current.withIncomingMessages(
            listOf(message(7, threadId = 7, threadTitle = "Fresh").apply { threadReplies = 0 }),
            LIMIT
        )

        assertEquals(listOf(7, 1), result.map { it.thread?.id })
        assertEquals("Fresh", result[0].thread?.title)
        assertEquals(TOKEN, result[0].thread?.roomToken)
        assertEquals(7L, result[0].first?.id)
        assertEquals(7L, result[0].last?.id)
    }

    @Test
    fun messagesOutsideOfThreadsChangeNothing() {
        val current = listOf(thread(1), thread(2))

        val result = current.withIncomingMessages(listOf(message(10, threadId = null)), LIMIT)

        assertEquals(current, result)
    }

    @Test
    fun aSystemMessageOnlyUpdatesTheTitleWithoutMovingTheThread() {
        val current = listOf(thread(1), thread(2))

        val result = current.withIncomingMessages(
            listOf(
                message(
                    10,
                    threadId = 2,
                    threadTitle = "Renamed",
                    systemMessageType = ChatMessage.SystemMessageType.THREAD_RENAMED
                )
            ),
            LIMIT
        )

        assertEquals(listOf(1, 2), result.map { it.thread?.id })
        assertEquals("Renamed", result[1].thread?.title)
        assertEquals(null, result[1].last)
    }

    @Test
    fun aThreadCreatedMessageAddsAnUnknownThreadAtTheTop() {
        val current = listOf(thread(1))

        val result = current.withIncomingMessages(
            listOf(
                message(
                    8,
                    threadId = 5,
                    threadTitle = "From an older message",
                    systemMessageType = ChatMessage.SystemMessageType.THREAD_CREATED
                )
            ),
            LIMIT
        )

        assertEquals(listOf(5, 1), result.map { it.thread?.id })
        assertEquals("From an older message", result[0].thread?.title)
    }

    @Test
    fun aThreadCreatedMessageForAKnownThreadAddsNoSecondEntry() {
        val current = listOf(thread(1), thread(2))

        val result = current.withIncomingMessages(
            listOf(message(8, threadId = 2, systemMessageType = ChatMessage.SystemMessageType.THREAD_CREATED)),
            LIMIT
        )

        assertEquals(listOf(1, 2), result.map { it.thread?.id })
    }

    @Test
    fun severalRepliesEndWithTheNewestOnTop() {
        val current = listOf(thread(1), thread(2))

        val result = current.withIncomingMessages(
            listOf(message(12, threadId = 1), message(11, threadId = 2)),
            LIMIT
        )

        assertEquals(listOf(1, 2), result.map { it.thread?.id })
        assertEquals(12L, result[0].last?.id)
    }

    @Test
    fun aMessageThatIsNotNewerThanTheLastOneOfItsThreadIsIgnored() {
        val current = listOf(
            thread(1).withLast(message(120, threadId = 1)),
            thread(2).withLast(message(110, threadId = 2))
        )

        val result = current.withIncomingMessages(listOf(message(105, threadId = 2)), LIMIT)

        assertEquals(current, result)
    }

    @Test
    fun anEditOfTheLastMessageReplacesIt() {
        val last = message(110, threadId = 2)
        val current = listOf(thread(1), thread(2).withLast(last))
        val edited = message(110, threadId = 2).apply { message = "edited" }

        val result = current.withIncomingMessages(
            listOf(
                message(
                    111,
                    threadId = 2,
                    systemMessageType = ChatMessage.SystemMessageType.MESSAGE_EDITED,
                    parentMessage = edited
                )
            ),
            LIMIT
        )

        assertEquals(listOf(1, 2), result.map { it.thread?.id })
        assertEquals("edited", result[1].last?.message)
    }

    @Test
    fun anEditOfAnOlderMessageKeepsTheLastMessage() {
        val last = message(110, threadId = 2)
        val current = listOf(thread(2).withLast(last))

        val result = current.withIncomingMessages(
            listOf(
                message(
                    111,
                    threadId = 2,
                    systemMessageType = ChatMessage.SystemMessageType.MESSAGE_DELETED,
                    parentMessage = message(105, threadId = 2)
                )
            ),
            LIMIT
        )

        assertSame(last, result[0].last)
    }

    private fun ThreadInfoDto.withLast(message: ChatMessageDto) =
        copy(thread = thread?.copy(lastMessageId = message.id.toInt()), last = message)

    @Test
    fun theListKeepsItsLimit() {
        val current = listOf(thread(1), thread(2))

        val result = current.withIncomingMessages(listOf(message(7, threadId = 7)), limit = 2)

        assertEquals(listOf(7, 1), result.map { it.thread?.id })
    }

    companion object {
        private const val TOKEN = "abc123"
        private const val LIMIT = 50
    }
}
