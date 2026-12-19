/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.jobs

import android.app.Application
import android.content.Context
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.nextcloud.talk.chat.data.network.ChatMessageSyncer
import com.nextcloud.talk.data.database.dao.ConversationsDao
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.users.UserManager
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_INTERNAL_USER_ID
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyBlocking
import org.mockito.kotlin.whenever
import org.mockito.kotlin.wheneverBlocking
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Tests for [ChatMessageCatchUpWorker]: the pushed room is caught up, also in battery saver mode.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class ChatMessageCatchUpWorkerTest {

    private val userManager: UserManager = mock()
    private val chatMessageSyncer: ChatMessageSyncer = mock()
    private val conversationsDao: ConversationsDao = mock()

    @Test
    fun `the pushed room is caught up in battery saver mode`() {
        shadowOf(applicationContext().getSystemService(Context.POWER_SERVICE) as PowerManager)
            .setIsPowerSaveMode(true)
        wheneverBlocking { userManager.getUserWithId(USER_ID) }.thenReturn(user())
        whenever(conversationsDao.getConversationForUser(USER_ID, ROOM_TOKEN)).thenReturn(flowOf(null))
        wheneverBlocking { chatMessageSyncer.catchUpRoom(any(), any(), anyOrNull(), any()) }
            .thenReturn(ChatMessageSyncer.SyncOutcome(persistedNewMessages = true, newestPersistedMessageId = 1L))

        val result = runBlocking { worker().catchUp() }

        assertEquals(ListenableWorker.Result.success(), result)
        verifyBlocking(chatMessageSyncer) {
            catchUpRoom(argThat { roomToken == ROOM_TOKEN }, any(), anyOrNull(), any())
        }
    }

    private fun worker(): ChatMessageCatchUpWorker =
        TestListenableWorkerBuilder<ChatMessageCatchUpWorker>(applicationContext())
            .setInputData(
                Data.Builder()
                    .putLong(KEY_INTERNAL_USER_ID, USER_ID)
                    .putString(KEY_ROOM_TOKEN, ROOM_TOKEN)
                    .build()
            )
            .build()
            .also {
                it.userManager = userManager
                it.chatMessageSyncer = chatMessageSyncer
                it.conversationsDao = conversationsDao
            }

    private fun applicationContext(): Context = ApplicationProvider.getApplicationContext()

    private fun user(): User =
        User(id = USER_ID, userId = "user", username = "user", token = "token", baseUrl = "https://server.example.com")

    companion object {
        private const val USER_ID = 1L
        private const val ROOM_TOKEN = "abcd1234"
    }
}
