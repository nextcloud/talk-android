/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.activities

import com.nextcloud.talk.R
import com.nextcloud.talk.call.components.CallViewMode
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.json.capabilities.CapabilitiesDto
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.conversations.ConversationDto
import com.nextcloud.talk.signaling.SignalingMessageReceiver
import com.nextcloud.talk.utils.SpreedFeatures
import com.nextcloud.talk.webrtc.PeerConnectionWrapper
import com.nextcloud.talk.webrtc.PeerConnectionWrapper.DataChannelMessageListener
import com.nextcloud.talk.webrtc.PeerConnectionWrapper.PeerConnectionObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.webrtc.PeerConnection.IceConnectionState
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions")
class CallViewModelTest {

    private lateinit var viewModel: CallViewModel
    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        viewModel = CallViewModel()
    }

    @Test
    fun `addParticipant adds new participant and updates participants list`() =
        testScope.runTest {
            val sessionId = "session1"
            val mockReceiver = mock<SignalingMessageReceiver>()

            viewModel.addParticipant(
                baseUrl = "",
                roomToken = "",
                sessionId = sessionId,
                signalingMessageReceiver = mockReceiver
            )
            testDispatcher.scheduler.advanceUntilIdle()

            assertTrue(viewModel.doesParticipantExist(sessionId))
            assertTrue(viewModel.participants.value.any { it.sessionKey == sessionId })
        }

    @Test
    fun `doesParticipantExist returns true when participant is added`() {
        val sessionId = "session2"
        val receiver = mock<SignalingMessageReceiver>()

        viewModel.addParticipant(
            baseUrl = "",
            roomToken = "",
            sessionId = sessionId,
            signalingMessageReceiver = receiver
        )
        assertTrue(viewModel.doesParticipantExist(sessionId))
    }

    @Test
    fun `doesParticipantExist returns false for unknown participant`() {
        assertFalse(viewModel.doesParticipantExist("unknown"))
    }

    @Test
    fun `onShareScreen sets active screen share session`() {
        val sessionId = "screen1"
        val receiver = mock<SignalingMessageReceiver>()
        viewModel.addParticipant(
            baseUrl = "",
            roomToken = "",
            sessionId = sessionId,
            signalingMessageReceiver = receiver
        )
        viewModel.onShareScreen(sessionId)

        val activeSession = viewModel.activeScreenShareSession.value
        assertEquals(sessionId, activeSession?.sessionKey)
    }

    @Test
    fun `onUnshareScreen clears active session when same session unshares`() {
        val sessionId = "screen2"
        val receiver = mock<SignalingMessageReceiver>()
        viewModel.addParticipant(
            baseUrl = "",
            roomToken = "",
            sessionId = sessionId,
            signalingMessageReceiver = receiver
        )
        viewModel.onShareScreen(sessionId)
        viewModel.onUnshareScreen(sessionId)

        assertNull(viewModel.activeScreenShareSession.value)
    }

    @Test
    fun `removeParticipant removes participant and updates participants list`() =
        testScope.runTest {
            val sessionId = "session3"
            val receiver = mock<SignalingMessageReceiver>()

            viewModel.addParticipant(
                baseUrl = "",
                roomToken = "",
                sessionId = sessionId,
                signalingMessageReceiver = receiver
            )
            viewModel.removeParticipant(sessionId)

            assertFalse(viewModel.doesParticipantExist(sessionId))
            assertTrue(viewModel.participants.value.isEmpty())
        }

    @Test
    fun `setActiveScreenShareSession sets proper participant`() {
        val sessionId = "screen3"
        val receiver = mock<SignalingMessageReceiver>()

        viewModel.addParticipant(
            baseUrl = "",
            roomToken = "",
            sessionId = sessionId,
            signalingMessageReceiver = receiver
        )
        viewModel.setActiveScreenShareSession(sessionId)

        val active = viewModel.activeScreenShareSession.value
        assertNotNull(active)
        assertEquals(sessionId, active?.sessionKey)
    }

    @Test
    fun `onCleared destroys all participant handlers`() =
        testScope.runTest {
            val sessionId = "session1"
            val mockReceiver = mock<SignalingMessageReceiver>()

            viewModel.addParticipant(
                baseUrl = "",
                roomToken = "",
                sessionId = sessionId,
                signalingMessageReceiver = mockReceiver
            )
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(1, viewModel.participants.value.size)

            viewModel.onCleared()

            assertEquals(0, viewModel.participants.value.size)
        }

    @Test
    fun `participants that start speaking while not visible are promoted`() {
        addParticipants("a", "b", "c")
        viewModel.setVisibleSessionKeys(setOf("a"))

        startSpeaking("c")
        startSpeaking("b")

        assertEquals(listOf("b", "c"), viewModel.speakers.value)
    }

    @Test
    fun `participants that keep speaking are not promoted again`() {
        addParticipants("a", "b", "c")
        startSpeaking("a")
        startSpeaking("b")

        addParticipants("d")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("b", "a"), viewModel.speakers.value)
    }

    @Test
    fun `visible participants that start speaking are not promoted`() {
        addParticipants("a", "b")
        viewModel.setVisibleSessionKeys(setOf("a", "b"))

        startSpeaking("a")

        assertEquals(emptyList<String>(), viewModel.speakers.value)
    }

    @Test
    fun `speakers that left the call are dropped`() {
        addParticipants("a", "b")
        startSpeaking("b")

        viewModel.removeParticipant("b")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(emptyList<String>(), viewModel.speakers.value)
    }

    @Test
    fun `participants that start speaking in the speaker view are promoted in the grid too`() {
        addParticipants("a", "b", "c")
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.setViewMode(CallViewMode.SPEAKER)
        val notPromoted = viewModel.speakerViewOrder.value.last()
        viewModel.setVisibleSessionKeys(setOf(viewModel.speakerViewOrder.value.first()))

        startSpeaking(notPromoted)

        assertEquals(notPromoted, viewModel.speakerViewOrder.value.first())
        assertEquals(listOf(notPromoted), viewModel.speakers.value)
    }

    @Test
    fun `speech that started in the grid view is not counted as started when switching to the speaker view`() {
        addParticipants("a", "b", "c")
        startSpeaking("b")
        viewModel.setViewMode(CallViewMode.SPEAKER)
        assertEquals("b", viewModel.speakerViewOrder.value.first())

        startSpeaking("c")
        addParticipants("d")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("c", viewModel.speakerViewOrder.value.first())
    }

    @Test
    fun `switching to the speaker view orders all participants`() {
        addParticipants("a", "b", "c")
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.setViewMode(CallViewMode.SPEAKER_WITH_PARTICIPANT_BAR)

        assertEquals(setOf("a", "b", "c"), viewModel.speakerViewOrder.value.toSet())
        assertEquals(3, viewModel.speakerViewOrder.value.size)
    }

    @Test
    fun `switching between speaker views keeps the order`() {
        addParticipants("a", "b", "c")
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.setViewMode(CallViewMode.SPEAKER_WITH_PARTICIPANT_BAR)
        val order = viewModel.speakerViewOrder.value

        viewModel.setViewMode(CallViewMode.SPEAKER)

        assertEquals(order, viewModel.speakerViewOrder.value)
    }

    @Test
    fun `removing the promoted participant promotes another one`() {
        addParticipants("a", "b", "c")
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.setViewMode(CallViewMode.SPEAKER)
        val promoted = viewModel.speakerViewOrder.value.first()

        viewModel.removeParticipant(promoted)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, viewModel.speakerViewOrder.value.size)
        assertFalse(promoted in viewModel.speakerViewOrder.value)
    }

    @Test
    fun `speaker view order is not updated in the grid view`() {
        addParticipants("a", "b")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(emptyList<String>(), viewModel.speakerViewOrder.value)
    }

    @Test
    fun `restoring the view mode does not override a view mode set before`() {
        viewModel.setViewMode(CallViewMode.SPEAKER)

        viewModel.restoreViewMode(CallViewMode.GRID)

        assertEquals(CallViewMode.SPEAKER, viewModel.viewMode.value)
    }

    @Test
    fun `overlay maps every call status consistently`() {
        viewModel.isIncomingCallFromNotification = false
        viewModel.transitionTo(CallStatus.CONNECTING)
        val ringing = viewModel.overlay
        assertEquals(R.string.nc_call_ringing, ringing.statusTextRes)
        assertTrue(ringing.showOverlay)
        assertTrue(ringing.showProgress)
        assertFalse(ringing.showParticipantGrid)
        assertNull(ringing.errorIconRes)

        viewModel.isIncomingCallFromNotification = true
        viewModel.transitionTo(CallStatus.JOINED)
        val incoming = viewModel.overlay
        assertEquals(R.string.nc_call_incoming, incoming.statusTextRes)
        assertTrue(incoming.showOverlay)
        assertTrue(incoming.showProgress)
        assertFalse(incoming.showParticipantGrid)

        viewModel.transitionTo(CallStatus.IN_CONVERSATION)
        val inCall = viewModel.overlay
        assertNull(inCall.statusTextRes)
        assertFalse(inCall.showOverlay)
        assertFalse(inCall.showProgress)
        assertTrue(inCall.showParticipantGrid)

        viewModel.transitionTo(CallStatus.RECONNECTING)
        val reconnecting = viewModel.overlay
        assertEquals(R.string.nc_call_reconnecting, reconnecting.statusTextRes)
        assertTrue(reconnecting.showProgress)
        assertFalse(reconnecting.showParticipantGrid)

        viewModel.transitionTo(CallStatus.PUBLISHER_FAILED)
        val publisherFailed = viewModel.overlay
        assertEquals(R.string.nc_call_reconnecting, publisherFailed.statusTextRes)
        assertTrue(publisherFailed.showProgress)

        viewModel.transitionTo(CallStatus.CALLING_TIMEOUT)
        val timeout = viewModel.overlay
        assertEquals(R.string.nc_call_timeout, timeout.statusTextRes)
        assertFalse(timeout.showProgress)
        assertEquals(R.drawable.ic_av_timer_timer_24dp, timeout.errorIconRes)

        viewModel.transitionTo(CallStatus.OFFLINE)
        val offline = viewModel.overlay
        assertEquals(R.string.nc_offline, offline.statusTextRes)
        assertFalse(offline.showProgress)
        assertEquals(R.drawable.ic_signal_wifi_off_white_24dp, offline.errorIconRes)

        viewModel.transitionTo(CallStatus.LEAVING)
        val leaving = viewModel.overlay
        assertEquals(R.string.nc_leaving_call, leaving.statusTextRes)
        assertTrue(leaving.showOverlay)
        assertTrue(leaving.showProgress)
        assertFalse(leaving.showParticipantGrid)
    }

    @Test
    fun `derived status flags reflect session lifecycle`() {
        assertFalse(viewModel.isSessionAttached)
        viewModel.transitionTo(CallStatus.CONNECTING)
        assertTrue(viewModel.isSessionAttached)
        assertTrue(viewModel.isConnectingOrEstablished)
        assertFalse(viewModel.isConnectionEstablished)

        viewModel.transitionTo(CallStatus.JOINED)
        assertTrue(viewModel.isConnectionEstablished)
        viewModel.transitionTo(CallStatus.IN_CONVERSATION)
        assertTrue(viewModel.isConnectionEstablished)
        assertTrue(viewModel.isConnectingOrEstablished)
        assertFalse(viewModel.isReconnecting)
        assertFalse(viewModel.isLeaving)

        viewModel.transitionTo(CallStatus.RECONNECTING)
        assertTrue(viewModel.isReconnecting)
        viewModel.transitionTo(CallStatus.PUBLISHER_FAILED)
        assertTrue(viewModel.isReconnecting)

        viewModel.transitionTo(CallStatus.LEAVING)
        assertTrue(viewModel.isLeaving)
    }

    @Test
    fun `canRefreshRoomSession allows bounded refreshes only before IN_CONVERSATION`() {
        viewModel.transitionTo(CallStatus.CONNECTING)
        viewModel.roomJoinRefreshes = 0
        assertTrue(viewModel.canRefreshRoomSession)
        viewModel.transitionTo(CallStatus.JOINED)
        assertTrue(viewModel.canRefreshRoomSession)
        viewModel.transitionTo(CallStatus.RECONNECTING)
        assertTrue(viewModel.canRefreshRoomSession)
        viewModel.transitionTo(CallStatus.CONNECTING)
        viewModel.roomJoinRefreshes = 1
        assertTrue(viewModel.canRefreshRoomSession)

        viewModel.transitionTo(CallStatus.IN_CONVERSATION)
        viewModel.roomJoinRefreshes = 0
        assertFalse(viewModel.canRefreshRoomSession)

        viewModel.transitionTo(CallStatus.CONNECTING)
        viewModel.roomJoinRefreshes = CallViewModel.MAX_ROOM_JOIN_REFRESHES
        assertFalse(viewModel.canRefreshRoomSession)
        viewModel.roomJoinRefreshes = 3
        assertFalse(viewModel.canRefreshRoomSession)
    }

    @Test
    fun `hangupPopupTextRes maps 1-to-1, group moderator, and group participant`() {
        viewModel.isOneToOneConversation = true
        viewModel.isModerator = false
        assertEquals(R.string.leave_call, viewModel.hangupPopupTextRes)

        viewModel.isOneToOneConversation = false
        viewModel.isModerator = true
        assertEquals(R.string.end_call_for_everyone, viewModel.hangupPopupTextRes)

        viewModel.isOneToOneConversation = false
        viewModel.isModerator = false
        assertNull(viewModel.hangupPopupTextRes)
    }

    @Test
    fun `resolveEndCallForAll enforces 1-to-1 and group hangup policy across all triggers`() {
        viewModel.isOneToOneConversation = true
        viewModel.isModerator = true
        assertTrue(viewModel.resolveEndCallForAll(HangupTrigger.PRIMARY_BUTTON))
        assertFalse(viewModel.resolveEndCallForAll(HangupTrigger.SECONDARY_POPUP))
        assertTrue(viewModel.resolveEndCallForAll(HangupTrigger.NOTIFICATION))
        assertTrue(viewModel.resolveEndCallForAll(HangupTrigger.TELECOM))

        viewModel.isOneToOneConversation = false
        viewModel.isModerator = true
        assertFalse(viewModel.resolveEndCallForAll(HangupTrigger.PRIMARY_BUTTON))
        assertTrue(viewModel.resolveEndCallForAll(HangupTrigger.SECONDARY_POPUP))
        assertFalse(viewModel.resolveEndCallForAll(HangupTrigger.NOTIFICATION))
        assertFalse(viewModel.resolveEndCallForAll(HangupTrigger.TELECOM))

        viewModel.isOneToOneConversation = false
        viewModel.isModerator = false
        assertFalse(viewModel.resolveEndCallForAll(HangupTrigger.PRIMARY_BUTTON))
        assertFalse(viewModel.resolveEndCallForAll(HangupTrigger.SECONDARY_POPUP))
        assertFalse(viewModel.resolveEndCallForAll(HangupTrigger.NOTIFICATION))
        assertFalse(viewModel.resolveEndCallForAll(HangupTrigger.TELECOM))
    }

    @Test
    fun `isRemoteAudioPlayoutAllowed requires established connection and ready or timed-out route`() {
        viewModel.transitionTo(CallStatus.CONNECTING)
        viewModel.audio.value = CallAudioUiState(isAudioRouteReady = true)
        assertFalse(viewModel.isRemoteAudioPlayoutAllowed)

        viewModel.transitionTo(CallStatus.JOINED)
        viewModel.audio.value = CallAudioUiState(isAudioRouteReady = false, isAudioRouteReadyTimedOut = false)
        assertFalse(viewModel.isRemoteAudioPlayoutAllowed)

        viewModel.audio.value = CallAudioUiState(isAudioRouteReady = true)
        assertTrue(viewModel.isRemoteAudioPlayoutAllowed)

        viewModel.transitionTo(CallStatus.IN_CONVERSATION)
        viewModel.audio.value = CallAudioUiState(isAudioRouteReady = false, isAudioRouteReadyTimedOut = true)
        assertTrue(viewModel.isRemoteAudioPlayoutAllowed)
    }

    @Test
    fun `capability-derived permissions reflect recording, raise-hand, breakout, and E2EE`() {
        val spreedCap = SpreedCapabilityDto().apply {
            features = listOf(
                SpreedFeatures.RECORDING_V1.value,
                SpreedFeatures.RAISE_HAND.value,
                "call-end-to-end-encryption"
            )
            config = hashMapOf(
                "call" to hashMapOf<String, Any>(
                    "recording" to true,
                    "end-to-end-encryption" to true
                )
            )
        }
        val user = User(
            id = 1L,
            userId = "alice",
            username = "alice",
            baseUrl = "https://cloud.example.com",
            capabilities = CapabilitiesDto().apply { spreedCapability = spreedCap }
        )
        viewModel.conversationUser = user
        viewModel.isModerator = true
        viewModel.currentConversation.value = ConversationDto()

        assertTrue(viewModel.isAllowedToStartOrStopRecording)
        assertTrue(viewModel.isAllowedToRaiseHand)
        assertTrue(viewModel.isCallEndToEndEncryptionEnabled)

        viewModel.isModerator = false
        assertFalse(viewModel.isAllowedToStartOrStopRecording)

        val breakoutVm = CallViewModel().apply { isBreakoutRoom = true }
        assertTrue(breakoutVm.isAllowedToRaiseHand)
        assertFalse(CallViewModel().isAllowedToRaiseHand)
    }

    @Test
    fun `calling timeout triggers after 45 seconds when staying in JOINED`() =
        runTest {
            var timeoutCount = 0
            val vm = CallViewModel(
                scope = this,
                callingTimeoutMs = CallViewModel.DEFAULT_CALLING_TIMEOUT_MS,
                onTimeoutReached = { timeoutCount++ }
            )
            vm.transitionTo(CallStatus.CONNECTING)

            assertTrue(vm.transitionTo(CallStatus.JOINED))
            advanceTimeBy((CallViewModel.DEFAULT_CALLING_TIMEOUT_MS - 1L).milliseconds)
            runCurrent()
            assertEquals(CallStatus.JOINED, vm.status.value)
            assertEquals(0, timeoutCount)

            advanceTimeBy(1L.milliseconds)
            runCurrent()
            assertEquals(CallStatus.CALLING_TIMEOUT, vm.status.value)
            assertEquals(1, timeoutCount)
        }

    @Test
    fun `calling timeout is cancelled on IN_CONVERSATION and on explicit cancel`() =
        runTest {
            var timeoutCount = 0
            val vm = CallViewModel(
                scope = this,
                callingTimeoutMs = 45_000L,
                onTimeoutReached = { timeoutCount++ }
            )
            vm.transitionTo(CallStatus.CONNECTING)

            vm.transitionTo(CallStatus.JOINED)
            advanceTimeBy(20_000L.milliseconds)
            assertTrue(vm.transitionTo(CallStatus.IN_CONVERSATION))
            advanceTimeBy(45_000L.milliseconds)
            runCurrent()
            assertEquals(CallStatus.IN_CONVERSATION, vm.status.value)
            assertEquals(0, timeoutCount)

            vm.transitionTo(CallStatus.JOINED)
            vm.cancelCallingTimeout()
            advanceTimeBy(60_000L.milliseconds)
            runCurrent()
            assertEquals(CallStatus.JOINED, vm.status.value)
            assertEquals(0, timeoutCount)
        }

    @Test
    fun `duplicate state transition returns false and onCleared resets session`() =
        runTest {
            val vm = CallViewModel(scope = this)
            assertTrue(vm.transitionTo(CallStatus.CONNECTING))
            assertFalse(vm.transitionTo(CallStatus.CONNECTING))
            assertTrue(vm.transitionTo(CallStatus.IN_CONVERSATION))
            assertFalse(vm.transitionTo(CallStatus.IN_CONVERSATION))

            vm.roomToken = "room-1"
            vm.recordingConsentGiven = true
            vm.showRecordingConsentDialog.value = true
            vm.onCleared()

            assertNull(vm.status.value)
            assertEquals("", vm.roomToken)
            assertFalse(vm.recordingConsentGiven)
            assertFalse(vm.showRecordingConsentDialog.value)
        }

    private fun startSpeaking(sessionId: String) {
        val peerConnectionWrapper: PeerConnectionWrapper = mock {}
        viewModel.getParticipant(sessionId)!!.setPeerConnection(peerConnectionWrapper)
        val listenerCaptor = argumentCaptor<DataChannelMessageListener>()
        verify(peerConnectionWrapper).addListener(listenerCaptor.capture())
        val observerCaptor = argumentCaptor<PeerConnectionObserver>()
        verify(peerConnectionWrapper).addObserver(observerCaptor.capture())

        observerCaptor.firstValue.onIceConnectionStateChanged(IceConnectionState.CONNECTED)
        listenerCaptor.firstValue.onAudioOn()
        listenerCaptor.firstValue.onSpeaking()
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private fun addParticipants(vararg sessionIds: String) {
        val receiver = mock<SignalingMessageReceiver>()
        sessionIds.forEach {
            viewModel.addParticipant(baseUrl = "", roomToken = "", sessionId = it, signalingMessageReceiver = receiver)
        }
    }
}
