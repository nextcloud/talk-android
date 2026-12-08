/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.services

import android.app.Application
import android.app.Service
import android.content.Intent
import android.os.Bundle
import com.nextcloud.talk.R
import com.nextcloud.talk.activities.CallStatus
import com.nextcloud.talk.api.NcApi
import com.nextcloud.talk.call.TelecomManager
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.json.capabilities.CapabilitiesDto
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.conversations.ConversationDto
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.models.json.conversations.RoomOCS
import com.nextcloud.talk.models.json.conversations.RoomOverall
import com.nextcloud.talk.models.json.generic.GenericOverall
import com.nextcloud.talk.users.UserManager
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CALL_VOICE_ONLY
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CONVERSATION_NAME
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_FROM_NOTIFICATION_START_CALL
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_INTERNAL_USER_ID
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_IS_MODERATOR
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_NOTIFICATION_TIMESTAMP
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_ONE_TO_ONE
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import com.nextcloud.talk.utils.singletons.ApplicationWideCurrentRoomHolder
import io.reactivex.Observable
import io.reactivex.android.plugins.RxAndroidPlugins
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class CallForegroundServiceTest {

    private val mockNcApi: NcApi = mock()
    private val mockUserManager: UserManager = mock()
    private val mockTelecomManager: TelecomManager = mock()

    private lateinit var service: CallForegroundService
    private val collectedEffects = mutableListOf<CallUiEffect>()
    private var effectCollectorJob: Job? = null

    @Before
    fun setUp() {
        RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
        RxAndroidPlugins.setInitMainThreadSchedulerHandler { Schedulers.trampoline() }
        RxAndroidPlugins.setMainThreadSchedulerHandler { Schedulers.trampoline() }
        ApplicationWideCurrentRoomHolder.getInstance().clear()

        whenever(mockNcApi.leaveCall(anyOrNull(), any(), anyOrNull()))
            .thenReturn(Observable.just(GenericOverall()))

        service = Robolectric.buildService(CallForegroundService::class.java).create().get()
        service.ncApi = mockNcApi
        service.userManager = mockUserManager
        service.telecomManager = mockTelecomManager

        collectedEffects.clear()
        effectCollectorJob = CoroutineScope(Dispatchers.Unconfined).launch {
            service.uiEffects.collect { collectedEffects.add(it) }
        }
    }

    @After
    fun tearDown() {
        effectCollectorJob?.cancel()
        service.onDestroy()
        ApplicationWideCurrentRoomHolder.getInstance().clear()
        RxJavaPlugins.reset()
        RxAndroidPlugins.reset()
    }

    @Test
    fun `attachSession populates CallUiState, marks incoming call answered, and requests calling sound`() {
        val user = buildUser(current = true)
        val extras = Bundle().apply {
            putString(KEY_ROOM_TOKEN, "tok-1")
            putString(KEY_CONVERSATION_NAME, "Bob")
            putBoolean(KEY_CALL_VOICE_ONLY, true)
            putBoolean(KEY_ROOM_ONE_TO_ONE, true)
            putBoolean(KEY_IS_MODERATOR, true)
            putBoolean(KEY_FROM_NOTIFICATION_START_CALL, true)
            putInt(KEY_NOTIFICATION_TIMESTAMP, 12345)
        }

        service.attachSession(extras, user)

        val state = service.uiState.value
        assertEquals(CallStatus.CONNECTING, state.status)
        assertEquals("tok-1", state.roomToken)
        assertEquals("Bob", state.conversationName)
        assertEquals("https://cloud.example.com", state.baseUrl)
        assertEquals(7L, state.userId)
        assertTrue(state.isVoiceOnlyCall)
        assertTrue(state.isOneToOneConversation)
        assertTrue(state.isModerator)
        assertTrue(state.isIncomingCallFromNotification)
        assertEquals(12345, state.notificationId)
        verify(mockTelecomManager).markIncomingCallAnswered("tok-1")
        assertEquals(listOf(CallUiEffect.RequestCallingSound), collectedEffects)
    }

    @Test
    fun `onNewIntent handles keep, update, and room-switch with pendingCallIntent`() {
        val user = buildUser()
        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, user)
        collectedEffects.clear()

        assertEquals(NewIntentDecision.KEEP_CURRENT, service.onNewIntent(Intent()))
        assertEquals(
            NewIntentDecision.UPDATE_CURRENT_INTENT,
            service.onNewIntent(
                Intent().apply {
                    putExtra(KEY_ROOM_TOKEN, "room-a")
                    putExtra(KEY_INTERNAL_USER_ID, 7L)
                }
            )
        )

        val switchIntent = Intent().apply {
            putExtra(KEY_ROOM_TOKEN, "room-b")
            putExtra(KEY_INTERNAL_USER_ID, 7L)
        }
        assertEquals(NewIntentDecision.SWITCH_ROOM, service.onNewIntent(switchIntent))

        val finishEffect = collectedEffects.filterIsInstance<CallUiEffect.FinishAndRemoveTask>().single()
        assertNotNull(finishEffect.pendingCallIntent)
        assertEquals("room-b", finishEffect.pendingCallIntent?.getStringExtra(KEY_ROOM_TOKEN))
        verify(mockNcApi).leaveCall(anyOrNull(), any(), eq(null))
    }

    @Test
    fun `onRoomJoinFailed increments counter, clears session, and stops at MAX_ROOM_JOIN_REFRESHES`() {
        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, buildUser())
        service.session.update { it.copy(callSession = "stale-session") }
        ApplicationWideCurrentRoomHolder.getInstance().session = "stale-session"

        assertTrue(service.onRoomJoinFailed())
        assertEquals(1, service.uiState.value.roomJoinRefreshes)
        assertEquals("", service.uiState.value.callSession)
        assertEquals("", ApplicationWideCurrentRoomHolder.getInstance().session)

        assertTrue(service.onRoomJoinFailed())
        assertEquals(2, service.uiState.value.roomJoinRefreshes)

        assertFalse(service.onRoomJoinFailed())
        assertEquals(2, service.uiState.value.roomJoinRefreshes)
    }

    @Test
    fun `onRoomJoinFailed returns false once IN_CONVERSATION`() {
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-a")
                putString(KEY_CONVERSATION_NAME, "Room A")
            },
            buildUser()
        )
        service.transitionCallStatus(CallStatus.IN_CONVERSATION)

        assertFalse(service.onRoomJoinFailed())
        assertEquals(0, service.uiState.value.roomJoinRefreshes)
    }

    @Test
    fun `onConversationUpdated updates CallUiState and ApplicationWideCurrentRoomHolder`() {
        val user = buildUser()
        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, user)
        val conversation = ConversationDto(
            token = "room-a",
            sessionId = "sess-42",
            callRecording = 2,
            callStartTime = 1_700_000_000L
        )

        service.onConversationUpdated(conversation)

        assertEquals(conversation, service.uiState.value.currentConversation)
        assertEquals("sess-42", service.uiState.value.callSession)
        assertEquals(2, service.uiState.value.recordingState)
        val holder = ApplicationWideCurrentRoomHolder.getInstance()
        assertEquals("sess-42", holder.session)
        assertEquals("room-a", holder.currentRoomToken)
        assertEquals(1_700_000_000L, holder.callStartTime)
    }

    @Test
    fun `transitionCallStatus activates Telecom on JOINED and IN_CONVERSATION and clears on CALLING_TIMEOUT`() {
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-a")
                putString(KEY_CONVERSATION_NAME, "Bob")
                putBoolean(KEY_CALL_VOICE_ONLY, false)
            },
            buildUser()
        )
        collectedEffects.clear()

        whenever(mockTelecomManager.hasActiveCall("room-a")).thenReturn(false)
        service.transitionCallStatus(CallStatus.JOINED)
        verify(mockTelecomManager).addOutgoingCall(eq("Bob"), eq("room-a"), eq(true), any())

        whenever(mockTelecomManager.hasActiveCall("room-a")).thenReturn(true)
        service.transitionCallStatus(CallStatus.IN_CONVERSATION)
        verify(mockTelecomManager).setCallActive(eq("room-a"), eq(true), any())
        assertTrue(collectedEffects.contains(CallUiEffect.StopCallingSound))

        collectedEffects.clear()
        service.transitionCallStatus(CallStatus.CALLING_TIMEOUT)
        verify(mockTelecomManager).endCurrentCall("room-a")
        assertTrue(collectedEffects.contains(CallUiEffect.TeardownCallEngine(shutDownView = false)))
        assertFalse(collectedEffects.any { it is CallUiEffect.FinishAndRemoveTask })
    }

    @Test
    fun `checkRecordingConsentAndInitiate handles not-required, required, and per-conversation consent`() {
        service.attachSession(
            Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") },
            buildUser(recordingConsentType = CapabilitiesUtil.RECORDING_CONSENT_NOT_REQUIRED)
        )
        collectedEffects.clear()
        service.checkRecordingConsentAndInitiate()
        assertEquals(listOf(CallUiEffect.InitiateCallEngine), collectedEffects)
        assertFalse(service.uiState.value.showRecordingConsentDialog)

        service.attachSession(
            Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") },
            buildUser(recordingConsentType = CapabilitiesUtil.RECORDING_CONSENT_REQUIRED)
        )
        collectedEffects.clear()
        service.checkRecordingConsentAndInitiate()
        assertTrue(service.uiState.value.showRecordingConsentDialog)
        assertTrue(collectedEffects.isEmpty())

        service.attachSession(
            Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") },
            buildUser(recordingConsentType = CapabilitiesUtil.RECORDING_CONSENT_DEPEND_ON_CONVERSATION)
        )
        collectedEffects.clear()
        val roomOverall = RoomOverall().apply {
            ocs = RoomOCS().apply { data = ConversationDto(token = "room-a", recordingConsentRequired = 1) }
        }
        whenever(mockNcApi.getRoom(anyOrNull(), any())).thenReturn(Observable.just(roomOverall))
        service.checkRecordingConsentAndInitiate()
        assertTrue(service.uiState.value.showRecordingConsentDialog)
        assertTrue(collectedEffects.isEmpty())
    }

    @Test
    fun `onRecordingConsentDecision initiates on accept and hangs up on decline`() {
        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, buildUser())
        service.session.update { it.copy(showRecordingConsentDialog = true) }
        collectedEffects.clear()

        service.onRecordingConsentDecision(accepted = true)
        assertTrue(service.uiState.value.recordingConsentGiven)
        assertFalse(service.uiState.value.showRecordingConsentDialog)
        assertEquals(listOf(CallUiEffect.InitiateCallEngine), collectedEffects)

        collectedEffects.clear()
        service.onRecordingConsentDecision(accepted = false)
        assertFalse(service.uiState.value.recordingConsentGiven)
        assertTrue(collectedEffects.contains(CallUiEffect.TeardownCallEngine(shutDownView = true)))
        assertTrue(collectedEffects.any { it is CallUiEffect.FinishAndRemoveTask })
    }

    @Test
    fun `hangup emits voice-room, breakout-switch, reconnect, and room-switch effects appropriately`() {
        val user = buildUser()
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-a")
                putBoolean(KEY_CALL_VOICE_ONLY, true)
            },
            user
        )
        service.onConversationUpdated(
            ConversationDto(token = "room-a", attributes = ConversationEnums.ATTRIBUTE_IS_VOICE_ROOM)
        )
        collectedEffects.clear()
        service.hangup(shutDownView = true, endCallForAll = false)
        assertTrue(collectedEffects.contains(CallUiEffect.OpenConversationListAndFinish(7L)))

        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-a")
                putBoolean(KEY_CALL_VOICE_ONLY, true)
            },
            user
        )
        collectedEffects.clear()
        service.hangup(shutDownView = true, endCallForAll = false, switchToRoomToken = "breakout-1")
        assertTrue(collectedEffects.contains(CallUiEffect.SwitchToBreakoutChatAndFinish(7L, "breakout-1", true)))

        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, user)
        service.transitionCallStatus(CallStatus.RECONNECTING)
        collectedEffects.clear()
        service.hangup(shutDownView = false, endCallForAll = false)
        assertTrue(collectedEffects.contains(CallUiEffect.InitiateCallEngine))

        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, user)
        service.onConversationUpdated(
            ConversationDto(token = "room-a", attributes = ConversationEnums.ATTRIBUTE_IS_VOICE_ROOM)
        )
        collectedEffects.clear()
        clearInvocations(mockNcApi)

        service.onNewIntent(
            Intent().apply {
                putExtra(KEY_ROOM_TOKEN, "room-b")
                putExtra(KEY_INTERNAL_USER_ID, 7L)
            }
        )
        service.hangup(shutDownView = true, endCallForAll = false)

        val finishEffect = collectedEffects.filterIsInstance<CallUiEffect.FinishAndRemoveTask>().single()
        assertEquals("room-b", finishEffect.pendingCallIntent?.getStringExtra(KEY_ROOM_TOKEN))
        assertFalse(collectedEffects.any { it is CallUiEffect.OpenConversationListAndFinish })
        verify(mockNcApi, times(1)).leaveCall(anyOrNull(), any(), eq(null))

        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, user)
        service.onConversationUpdated(
            ConversationDto(token = "room-a", attributes = ConversationEnums.ATTRIBUTE_IS_VOICE_ROOM)
        )
        service.transitionCallStatus(CallStatus.PUBLISHER_FAILED)
        collectedEffects.clear()
        clearInvocations(mockTelecomManager)

        service.hangup(shutDownView = false, endCallForAll = false)

        assertTrue(collectedEffects.contains(CallUiEffect.OpenConversationListAndFinish(7L)))
        verify(mockTelecomManager).endCurrentCall("room-a")
    }

    @Test
    fun `onStartCommand ACTION_END_CALL passes endCall=true for 1-to-1 and null for group`() {
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "one-to-one")
                putBoolean(KEY_ROOM_ONE_TO_ONE, true)
            },
            buildUser()
        )
        val result1 = service.onStartCommand(Intent().setAction(CallForegroundService.ACTION_END_CALL), 0, 1)
        assertEquals(Service.START_NOT_STICKY, result1)
        verify(mockNcApi).leaveCall(anyOrNull(), any(), eq(true))
        verify(mockTelecomManager).endCurrentCall("one-to-one")

        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "group-room")
                putBoolean(KEY_ROOM_ONE_TO_ONE, false)
                putBoolean(KEY_IS_MODERATOR, true)
            },
            buildUser()
        )
        val result2 = service.onStartCommand(Intent().setAction(CallForegroundService.ACTION_END_CALL), 0, 2)
        assertEquals(Service.START_NOT_STICKY, result2)
        verify(mockNcApi).leaveCall(anyOrNull(), any(), eq(null))
        verify(mockTelecomManager).endCurrentCall("group-room")
    }

    @Test
    fun `checkRecordingConsentAndInitiate emits error snackbar when getRoom fails`() {
        service.attachSession(
            Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") },
            buildUser(recordingConsentType = CapabilitiesUtil.RECORDING_CONSENT_DEPEND_ON_CONVERSATION)
        )
        collectedEffects.clear()
        whenever(mockNcApi.getRoom(anyOrNull(), any())).thenReturn(Observable.error(RuntimeException("boom")))

        service.checkRecordingConsentAndInitiate()

        assertEquals(listOf(CallUiEffect.ShowErrorSnackbar(R.string.nc_common_error_sorry)), collectedEffects)
        verify(mockNcApi, never()).leaveCall(anyOrNull(), any(), anyOrNull())
    }

    private fun buildUser(current: Boolean = true, recordingConsentType: Int = 0): User {
        val spreedCap = SpreedCapabilityDto().apply {
            features = listOf("conversation-v4")
            config = hashMapOf(
                "call" to hashMapOf<String, Any>("recording-consent" to recordingConsentType)
            )
        }
        return User(
            id = 7L,
            userId = "ohm0n",
            username = "ohm0n",
            token = "secret",
            baseUrl = "https://cloud.example.com",
            current = current,
            capabilities = CapabilitiesDto().apply { spreedCapability = spreedCap }
        )
    }
}
