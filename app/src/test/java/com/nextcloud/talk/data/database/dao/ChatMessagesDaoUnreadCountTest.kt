/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.data.database.dao

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.data.database.mappers.asEntity
import com.nextcloud.talk.data.database.model.ChatMessageEntity
import com.nextcloud.talk.data.source.local.TalkDatabase
import com.nextcloud.talk.data.user.model.UserEntity
import com.nextcloud.talk.models.json.chat.ChatMessageDto
import com.nextcloud.talk.models.json.conversations.ConversationDto
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The stored quote of a private reply stands for a hidden link message that the server does not count as unread.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class ChatMessagesDaoUnreadCountTest {

    private lateinit var db: TalkDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TalkDatabase::class.java).build()
        runBlocking {
            db.usersDao().saveUser(UserEntity(id = ACCOUNT_ID, userId = "me", username = "me", baseUrl = BASE_URL))
            db.conversationsDao().upsertConversations(
                ACCOUNT_ID,
                listOf(ConversationDto(token = ROOM_TOKEN).asEntity(ACCOUNT_ID))
            )
            db.chatMessagesDao().upsertChatMessagesAndDeleteTemp(
                INTERNAL_CONVERSATION_ID,
                listOf(privateReplyQuote(id = 42), message(id = 43))
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `the quote of a private reply is not counted as unread`() =
        runBlocking {
            assertEquals(1, db.chatMessagesDao().countMessagesNewerThan(INTERNAL_CONVERSATION_ID, 40, "me"))
        }

    @Test
    fun `the quote of a private reply is not counted as unread when counting own messages`() =
        runBlocking {
            assertEquals(1, db.chatMessagesDao().countMessagesNewerThanIncludingOwn(INTERNAL_CONVERSATION_ID, 40))
        }

    private fun message(id: Long): ChatMessageEntity =
        ChatMessageDto(
            id = id,
            token = ROOM_TOKEN,
            actorType = "users",
            actorId = "other",
            actorDisplayName = "Other",
            message = "message $id",
            messageType = "comment",
            systemMessageType = ChatMessage.SystemMessageType.DUMMY
        ).asEntity(ACCOUNT_ID)

    private fun privateReplyQuote(id: Long): ChatMessageEntity =
        message(id).copy(replyToConversationToken = "source", replyToMessageId = 7)

    companion object {
        private const val ACCOUNT_ID = 1L
        private const val ROOM_TOKEN = "room1"
        private const val INTERNAL_CONVERSATION_ID = "$ACCOUNT_ID@$ROOM_TOKEN"
        private const val BASE_URL = "https://server.example.com"
    }
}
