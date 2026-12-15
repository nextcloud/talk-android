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
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.telecom.CallEndpointCompat
import com.nextcloud.talk.R
import com.nextcloud.talk.activities.CallStatus
import com.nextcloud.talk.activities.CallUiEffect
import com.nextcloud.talk.activities.NewIntentDecision
import com.nextcloud.talk.api.NcApi
import com.nextcloud.talk.call.TelecomAudioRoute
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
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_ONE_TO_ONE
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import com.nextcloud.talk.utils.power.PowerManagerUtils
import com.nextcloud.talk.utils.preferences.AppPreferences
import com.nextcloud.talk.utils.singletons.ApplicationWideCurrentRoomHolder
import com.nextcloud.talk.webrtc.PeerConnectionWrapper
import com.nextcloud.talk.webrtc.WebRtcAudioManager
import com.nextcloud.talk.webrtc.WebRtcAudioManager.AudioDevice
import io.reactivex.Observable
import io.reactivex.android.plugins.RxAndroidPlugins
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.webrtc.AudioTrack
import org.webrtc.VideoTrack
import java.util.ArrayDeque
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

@Suppress("TooManyFunctions")
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CallForegroundServiceTest {

    private class ManualExecutor : Executor {
        private val queue = ArrayDeque<Runnable>()

        override fun execute(command: Runnable) {
            queue.addLast(command)
        }

        fun runAll() {
            while (queue.isNotEmpty()) {
                queue.removeFirst().run()
            }
        }
    }

    private val mockNcApi: NcApi = mock()
    private val mockUserManager: UserManager = mock()
    private val mockTelecomManager: TelecomManager = mock()
    private val mockAppPreferences: AppPreferences = mock()
    private val mockAudioManager: WebRtcAudioManager = mock()
    private val mockPowerManager: PowerManagerUtils = mock()
    private val telecomAudioRouteFlow = MutableStateFlow<TelecomAudioRoute?>(null)
    private val telecomMutedFlow = MutableStateFlow<Boolean?>(null)

    private var nowMillis = 1_000L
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
        whenever(mockTelecomManager.audioRoute).thenReturn(telecomAudioRouteFlow)
        whenever(mockTelecomManager.isMuted).thenReturn(telecomMutedFlow)
        whenever(mockAudioManager.currentAudioDevice).thenReturn(AudioDevice.NONE)
        whenever(mockAudioManager.audioDeviceForUi).thenReturn(AudioDevice.NONE)
        whenever(mockAudioManager.audioDevices).thenReturn(emptySet())
        whenever(mockAudioManager.isAudioRouteReady).thenReturn(false)

        service = Robolectric.buildService(CallForegroundService::class.java).create().get()
        service.ncApi = mockNcApi
        service.userManager = mockUserManager
        service.telecomManager = mockTelecomManager
        service.appPreferences = mockAppPreferences
        service.clockMillis = { nowMillis }
        service.powerManagerFactory = { mockPowerManager }
        service.audioManagerFactory = { _, _, _ -> mockAudioManager }
        service.audioRouteReadyTimeoutMs = 500L
        service.engineExecutor = Executor { it.run() }
        service.hasMicPermission = { true }
        service.imageSegmenterAvailable = { true }

        collectedEffects.clear()
        effectCollectorJob = CoroutineScope(Dispatchers.Unconfined).launch {
            service.callViewModel.uiEffects.collect { collectedEffects.add(it) }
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
    fun `attachSession populates CallViewModel, marks incoming call answered, and requests calling sound`() {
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

        val vm = service.callViewModel
        assertEquals(CallStatus.CONNECTING, vm.status.value)
        assertEquals("tok-1", vm.roomToken)
        assertEquals("Bob", vm.conversationName.value)
        assertEquals("https://cloud.example.com", vm.baseUrl)
        assertEquals(7L, vm.userId)
        assertTrue(vm.isVoiceOnlyCall)
        assertTrue(vm.isOneToOneConversation)
        assertTrue(vm.isModerator)
        assertTrue(vm.isIncomingCallFromNotification)
        assertEquals(12345, vm.notificationId)
        verify(mockTelecomManager).markIncomingCallAnswered("tok-1")
        assertTrue(service.isCallingSoundRequested)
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
        assertEquals(NewIntentDecision.IGNORE_LEAVING, service.onNewIntent(switchIntent))

        val finishEffect = collectedEffects.filterIsInstance<CallUiEffect.FinishAndRemoveTask>().single()
        assertNotNull(finishEffect.pendingCallIntent)
        assertEquals("room-b", finishEffect.pendingCallIntent?.getStringExtra(KEY_ROOM_TOKEN))
        verify(mockNcApi).leaveCall(anyOrNull(), any(), eq(null))

        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, user)
        val crossAccountIntent = Intent().apply {
            putExtra(KEY_ROOM_TOKEN, "room-a")
            putExtra(KEY_INTERNAL_USER_ID, 99L)
        }
        assertEquals(NewIntentDecision.SWITCH_ROOM, service.onNewIntent(crossAccountIntent))
    }

    @Test
    fun `onRoomJoinFailed increments counter, clears session, and stops at MAX_ROOM_JOIN_REFRESHES`() {
        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, buildUser())
        service.callViewModel.callSession = "stale-session"
        ApplicationWideCurrentRoomHolder.getInstance().session = "stale-session"

        assertTrue(service.onRoomJoinFailed())
        assertEquals(1, service.callViewModel.roomJoinRefreshes)
        assertEquals("", service.callViewModel.callSession)
        assertEquals("", ApplicationWideCurrentRoomHolder.getInstance().session)

        assertTrue(service.onRoomJoinFailed())
        assertEquals(2, service.callViewModel.roomJoinRefreshes)

        assertFalse(service.onRoomJoinFailed())
        assertEquals(2, service.callViewModel.roomJoinRefreshes)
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
        assertEquals(0, service.callViewModel.roomJoinRefreshes)
    }

    @Test
    fun `onConversationUpdated updates CallViewModel and ApplicationWideCurrentRoomHolder`() {
        val user = buildUser()
        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, user)
        val conversation = ConversationDto(
            token = "room-a",
            sessionId = "sess-42",
            callRecording = 2,
            callStartTime = 1_700_000_000L
        )

        service.onConversationUpdated(conversation)

        assertEquals(conversation, service.callViewModel.currentConversation.value)
        assertEquals("sess-42", service.callViewModel.callSession)
        assertEquals(2, service.callViewModel.recordingState)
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
        assertFalse(service.isCallingSoundRequested)

        collectedEffects.clear()
        service.transitionCallStatus(CallStatus.CALLING_TIMEOUT)
        verify(mockTelecomManager).endCurrentCall("room-a")
        assertTrue(collectedEffects.contains(CallUiEffect.TeardownCallEngine(shutDownView = false)))
        assertFalse(collectedEffects.any { it is CallUiEffect.FinishAndRemoveTask })
    }

    @Test
    fun `telecom onDisconnect passes endCall=true for 1-to-1 and null for group`() {
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "one-to-one")
                putString(KEY_CONVERSATION_NAME, "Bob")
                putBoolean(KEY_ROOM_ONE_TO_ONE, true)
            },
            buildUser()
        )
        whenever(mockTelecomManager.hasActiveCall("one-to-one")).thenReturn(false)
        val disconnectCaptor = argumentCaptor<() -> Unit>()

        service.transitionCallStatus(CallStatus.JOINED)
        verify(mockTelecomManager).addOutgoingCall(any(), eq("one-to-one"), any(), disconnectCaptor.capture())
        disconnectCaptor.firstValue.invoke()
        shadowOf(Looper.getMainLooper()).idle()
        verify(mockNcApi).leaveCall(anyOrNull(), any(), eq(true))

        clearInvocations(mockNcApi, mockTelecomManager)
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "group-room")
                putString(KEY_CONVERSATION_NAME, "Group")
                putBoolean(KEY_ROOM_ONE_TO_ONE, false)
                putBoolean(KEY_IS_MODERATOR, true)
            },
            buildUser()
        )
        whenever(mockTelecomManager.hasActiveCall("group-room")).thenReturn(false)
        val groupDisconnectCaptor = argumentCaptor<() -> Unit>()

        service.transitionCallStatus(CallStatus.JOINED)
        verify(mockTelecomManager).addOutgoingCall(any(), eq("group-room"), any(), groupDisconnectCaptor.capture())
        groupDisconnectCaptor.firstValue.invoke()
        shadowOf(Looper.getMainLooper()).idle()
        verify(mockNcApi).leaveCall(anyOrNull(), any(), eq(null))
    }

    @Test
    fun `ACTION_END_UNATTACHED_CALL ends Telecom call only when no session is attached`() {
        val result = service.onStartCommand(
            Intent()
                .setAction(CallForegroundService.ACTION_END_UNATTACHED_CALL)
                .putExtra(KEY_ROOM_TOKEN, "early-room"),
            0,
            1
        )
        assertEquals(Service.START_NOT_STICKY, result)
        verify(mockTelecomManager).endCurrentCall("early-room")

        clearInvocations(mockTelecomManager)
        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "active-room") }, buildUser())
        service.onStartCommand(
            Intent()
                .setAction(CallForegroundService.ACTION_END_UNATTACHED_CALL)
                .putExtra(KEY_ROOM_TOKEN, "active-room"),
            0,
            2
        )
        verify(mockTelecomManager, never()).endCurrentCall(anyOrNull())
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
        assertFalse(service.callViewModel.showRecordingConsentDialog.value)

        service.attachSession(
            Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") },
            buildUser(recordingConsentType = CapabilitiesUtil.RECORDING_CONSENT_REQUIRED)
        )
        collectedEffects.clear()
        service.checkRecordingConsentAndInitiate()
        assertTrue(service.callViewModel.showRecordingConsentDialog.value)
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
        assertTrue(service.callViewModel.showRecordingConsentDialog.value)
        assertTrue(collectedEffects.isEmpty())
    }

    @Test
    fun `onRecordingConsentDecision initiates on accept and hangs up on decline`() {
        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-a") }, buildUser())
        service.callViewModel.showRecordingConsentDialog.value = true
        collectedEffects.clear()

        service.onRecordingConsentDecision(accepted = true)
        assertTrue(service.callViewModel.recordingConsentGiven)
        assertFalse(service.callViewModel.showRecordingConsentDialog.value)
        assertEquals(listOf(CallUiEffect.InitiateCallEngine), collectedEffects)

        collectedEffects.clear()
        service.onRecordingConsentDecision(accepted = false)
        assertFalse(service.callViewModel.recordingConsentGiven)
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

    @Test
    fun `startCallAudio passes initial external Telecom route directly when matching room route exists`() {
        val speakerEndpoint = CallEndpointCompat(
            "Speaker",
            CallEndpointCompat.TYPE_SPEAKER,
            ParcelUuid.fromString("00000000-0000-0000-0000-000000000001")
        )
        val earpieceEndpoint = CallEndpointCompat(
            "Earpiece",
            CallEndpointCompat.TYPE_EARPIECE,
            ParcelUuid.fromString("00000000-0000-0000-0000-000000000002")
        )
        telecomAudioRouteFlow.value = TelecomAudioRoute(
            roomToken = "room-1",
            currentEndpoint = speakerEndpoint,
            availableEndpoints = listOf(earpieceEndpoint, speakerEndpoint)
        )
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-1")
                putBoolean(KEY_CALL_VOICE_ONLY, false)
            },
            buildUser()
        )

        service.startCallAudio()

        val routerCaptor = argumentCaptor<WebRtcAudioManager.ExternalAudioRouter>()
        verify(mockAudioManager).start(
            any(),
            eq(AudioDevice.SPEAKER_PHONE),
            routerCaptor.capture(),
            eq(AudioDevice.SPEAKER_PHONE),
            eq(setOf(AudioDevice.EARPIECE, AudioDevice.SPEAKER_PHONE))
        )
        assertNotNull(routerCaptor.firstValue)
        verify(mockAudioManager, never()).setDefaultAudioDevice(any())
    }

    @Test
    fun `startCallAudio passes SPEAKER_PHONE for video and EARPIECE for voice-only when no Telecom route exists`() {
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-1")
                putBoolean(KEY_CALL_VOICE_ONLY, false)
            },
            buildUser()
        )
        service.startCallAudio()
        verify(mockAudioManager).start(
            any(),
            eq(AudioDevice.SPEAKER_PHONE),
            isNull(),
            eq(AudioDevice.NONE),
            eq(emptySet())
        )

        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-1")
                putBoolean(KEY_CALL_VOICE_ONLY, true)
            },
            buildUser()
        )
        service.startCallAudio()
        verify(mockAudioManager).start(
            any(),
            eq(AudioDevice.EARPIECE),
            isNull(),
            eq(AudioDevice.NONE),
            eq(emptySet())
        )
    }

    @Test
    fun `telecom mute during push-to-talk is deferred until push-to-talk ends`() {
        telecomMutedFlow.value = false
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-1")
                putBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO, true)
            },
            buildUser()
        )
        service.startPushToTalk()
        assertTrue(service.callViewModel.isPushToTalkActive.value)

        telecomMutedFlow.value = true
        assertTrue(service.callViewModel.isPushToTalkActive.value)

        service.stopPushToTalk()
        assertFalse(service.callViewModel.isPushToTalkActive.value)
        assertFalse(service.callViewModel.microphoneOn.value)

        service.setMicrophoneOn(true)
        assertTrue(service.callViewModel.microphoneOn.value)
        telecomMutedFlow.value = false
        nowMillis += 3_000L
        telecomMutedFlow.value = true
        assertFalse(service.callViewModel.microphoneOn.value)
    }

    @Test
    fun `app unmute lifts system mute and suppresses immediate Telecom unmute echo`() {
        telecomMutedFlow.value = true
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-1")
                putBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO, true)
            },
            buildUser()
        )
        service.startCallAudio()

        service.setMicrophoneOn(true)
        verify(mockAudioManager).unmuteSystemMicrophone()
        assertTrue(service.callViewModel.microphoneOn.value)

        nowMillis += 500L
        telecomMutedFlow.value = false
        assertTrue(service.callViewModel.microphoneOn.value)

        nowMillis += 3_000L
        telecomMutedFlow.value = true
        assertFalse(service.callViewModel.microphoneOn.value)
    }

    @Test
    fun `cellular phone call pauses active media, holds back auto-enable, and restores on end`() {
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-1")
                putBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO, true)
                putBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO, true)
            },
            buildUser()
        )
        val listenerCaptor = argumentCaptor<WebRtcAudioManager.PhoneCallListener>()
        service.startCallAudio()
        verify(mockAudioManager).setPhoneCallListener(listenerCaptor.capture())

        service.setMicrophoneOn(true)
        service.setCameraOn(true)
        listenerCaptor.firstValue.onPhoneCallStateChanged(true)

        assertTrue(service.phoneCallMediaPause.holdBackMicrophone())
        assertTrue(service.phoneCallMediaPause.holdBackCamera())
        assertFalse(service.callViewModel.microphoneOn.value)
        assertFalse(service.callViewModel.videoOn.value)

        listenerCaptor.firstValue.onPhoneCallStateChanged(false)
        assertTrue(service.callViewModel.microphoneOn.value)
        assertTrue(service.callViewModel.videoOn.value)
    }

    @Test
    fun `audio route readiness timeout enables remote playout fallback and propagates to peer connections`() {
        val mockWrapper: PeerConnectionWrapper = mock()
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-1")
                putString(KEY_CONVERSATION_NAME, "Room 1")
                putBoolean(KEY_CALL_VOICE_ONLY, true)
            },
            buildUser()
        )
        (service.peerConnectionWrappers as MutableList<PeerConnectionWrapper>).add(mockWrapper)
        service.transitionCallStatus(CallStatus.JOINED)

        val deviceListenerCaptor = argumentCaptor<WebRtcAudioManager.AudioManagerListener>()
        service.startCallAudio()
        verify(mockAudioManager).start(deviceListenerCaptor.capture(), any(), anyOrNull(), any(), any())

        whenever(mockAudioManager.isAudioRouteReady).thenReturn(false)
        whenever(mockAudioManager.currentAudioDevice).thenReturn(AudioDevice.SPEAKER_PHONE)
        whenever(mockAudioManager.audioDeviceForUi).thenReturn(AudioDevice.SPEAKER_PHONE)
        whenever(mockAudioManager.audioDevices).thenReturn(setOf(AudioDevice.EARPIECE, AudioDevice.SPEAKER_PHONE))

        deviceListenerCaptor.firstValue.onAudioDeviceChanged(
            AudioDevice.SPEAKER_PHONE,
            setOf(AudioDevice.EARPIECE, AudioDevice.SPEAKER_PHONE)
        )
        assertFalse(service.callViewModel.isRemoteAudioPlayoutAllowed)
        verify(mockPowerManager).updatePhoneState(PowerManagerUtils.PhoneState.WITHOUT_PROXIMITY_SENSOR_LOCK)

        shadowOf(Looper.getMainLooper()).idleFor(500L, TimeUnit.MILLISECONDS)
        assertTrue(service.callViewModel.audio.value.isAudioRouteReadyTimedOut)
        assertTrue(service.callViewModel.isRemoteAudioPlayoutAllowed)
        verify(mockWrapper).setRemoteAudioPlayoutEnabled(true)

        service.stopCallAudio()
        verify(mockPowerManager).updatePhoneState(PowerManagerUtils.PhoneState.IDLE)
        verify(mockWrapper, times(1)).setRemoteAudioPlayoutEnabled(true)
        assertEquals(AudioDevice.NONE, service.callViewModel.audio.value.currentDevice)
    }

    @Test
    fun `hangup emits FinishAndRemoveTask immediately and disposes WebRTC off main thread before stopSelf`() {
        val manualExecutor = ManualExecutor()
        service.engineExecutor = manualExecutor
        val mockWrapper: PeerConnectionWrapper = mock()

        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-async") }, buildUser())
        (service.peerConnectionWrappers as MutableList<PeerConnectionWrapper>).add(mockWrapper)
        collectedEffects.clear()

        service.hangup(shutDownView = true, endCallForAll = false)

        // Activity finish effect is emitted immediately without waiting for PeerConnection disposal.
        assertTrue(collectedEffects.contains(CallUiEffect.TeardownCallEngine(shutDownView = true)))
        assertTrue(collectedEffects.any { it is CallUiEffect.FinishAndRemoveTask })
        verify(mockWrapper, never()).removePeerConnection()
        assertFalse(shadowOf(service).isStoppedBySelf)

        // Running the background engine thread disposes PeerConnections and schedules stopSelf().
        manualExecutor.runAll()
        verify(mockWrapper).removePeerConnection()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun `room switch cancels stale stopSelf when new session attaches before disposal finishes`() {
        val manualExecutor = ManualExecutor()
        service.engineExecutor = manualExecutor
        val mockWrapper: PeerConnectionWrapper = mock()

        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-old") }, buildUser())
        (service.peerConnectionWrappers as MutableList<PeerConnectionWrapper>).add(mockWrapper)

        service.hangup(shutDownView = true, endCallForAll = false)

        // New call attaches while old disposal is still queued on CallEngineThread.
        service.attachSession(Bundle().apply { putString(KEY_ROOM_TOKEN, "room-new") }, buildUser())
        manualExecutor.runAll()
        shadowOf(Looper.getMainLooper()).idle()

        verify(mockWrapper).removePeerConnection()
        assertFalse(shadowOf(service).isStoppedBySelf)
        assertEquals("room-new", service.callViewModel.roomToken)
    }

    @Test
    fun `startWebRtcEngine runs off main thread and applies initial microphone and camera state`() {
        val manualExecutor = ManualExecutor()
        service.engineExecutor = manualExecutor
        val mockAudioTrack: AudioTrack = mock()
        val mockVideoTrack: VideoTrack = mock()
        service.initWebRtcNativeForTest = {
            service.localAudioTrack = mockAudioTrack
            service.localVideoTrack = mockVideoTrack
        }

        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-webrtc")
                putBoolean(KEY_CALL_VOICE_ONLY, false)
                putBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO, true)
                putBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO, true)
            },
            buildUser()
        )

        service.startWebRtcEngine(hasMicPermission = true, autoEnableMic = true, autoEnableCam = true)

        assertFalse(service.callViewModel.isWebRtcReady.value)
        assertTrue(service.callViewModel.microphoneOn.value)
        assertTrue(service.callViewModel.videoOn.value)
        verify(mockAudioTrack, never()).setEnabled(any())
        verify(mockVideoTrack, never()).setEnabled(any())

        manualExecutor.runAll()

        assertTrue(service.callViewModel.isWebRtcReady.value)
        assertTrue(service.localCallParticipantModel.isAudioEnabled)
        assertTrue(service.localCallParticipantModel.isVideoEnabled)
        verify(mockAudioTrack).setEnabled(true)
        verify(mockVideoTrack).setEnabled(true)
    }

    @Test
    fun `proximity sensor, background blur, and screen share permission update CallViewModel`() {
        service.attachSession(
            Bundle().apply {
                putString(KEY_ROOM_TOKEN, "room-ui")
                putBoolean(KEY_CALL_VOICE_ONLY, false)
                putBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO, true)
            },
            buildUser()
        )
        service.setCameraOn(true)
        assertTrue(service.callViewModel.videoOn.value)
        assertTrue(service.callViewModel.isLocalVideoEnabled.value)

        service.onProximityChanged(isNear = true)
        assertTrue(service.callViewModel.videoOn.value)
        assertFalse(service.callViewModel.isLocalVideoEnabled.value)

        service.onProximityChanged(isNear = false)
        assertTrue(service.callViewModel.isLocalVideoEnabled.value)

        service.toggleBackgroundBlur()
        assertTrue(service.callViewModel.isBackgroundBlurEnabled.value)

        // Turning camera off clears background blur.
        service.setCameraOn(false)
        assertFalse(service.callViewModel.videoOn.value)
        assertFalse(service.callViewModel.isBackgroundBlurEnabled.value)

        service.updateScreenSharePermission(fromSignaling = true)
        assertTrue(service.callViewModel.isScreenSharingAllowed.value)
        assertTrue(service.callViewModel.showMoreCallActions)

        service.updateScreenSharePermission(fromSignaling = false)
        assertFalse(service.callViewModel.isScreenSharingAllowed.value)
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
