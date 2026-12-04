/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.services

import com.nextcloud.talk.R
import com.nextcloud.talk.activities.CallStatus
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.json.capabilities.CapabilitiesDto
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.conversations.ConversationDto
import com.nextcloud.talk.utils.SpreedFeatures
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class CallSessionStateHolderTest {

    @Test
    fun `overlay maps every call status consistently`() {
        val ringing = CallUiState(status = CallStatus.CONNECTING, isIncomingCallFromNotification = false).overlay
        assertEquals(R.string.nc_call_ringing, ringing.statusTextRes)
        assertTrue(ringing.showOverlay)
        assertTrue(ringing.showProgress)
        assertFalse(ringing.showParticipantGrid)
        assertNull(ringing.errorIconRes)

        val incoming = CallUiState(status = CallStatus.JOINED, isIncomingCallFromNotification = true).overlay
        assertEquals(R.string.nc_call_incoming, incoming.statusTextRes)
        assertTrue(incoming.showOverlay)
        assertTrue(incoming.showProgress)
        assertFalse(incoming.showParticipantGrid)

        val inCall = CallUiState(status = CallStatus.IN_CONVERSATION).overlay
        assertNull(inCall.statusTextRes)
        assertFalse(inCall.showOverlay)
        assertFalse(inCall.showProgress)
        assertTrue(inCall.showParticipantGrid)

        val reconnecting = CallUiState(status = CallStatus.RECONNECTING).overlay
        assertEquals(R.string.nc_call_reconnecting, reconnecting.statusTextRes)
        assertTrue(reconnecting.showProgress)
        assertFalse(reconnecting.showParticipantGrid)

        val publisherFailed = CallUiState(status = CallStatus.PUBLISHER_FAILED).overlay
        assertEquals(R.string.nc_call_reconnecting, publisherFailed.statusTextRes)
        assertTrue(publisherFailed.showProgress)

        val timeout = CallUiState(status = CallStatus.CALLING_TIMEOUT).overlay
        assertEquals(R.string.nc_call_timeout, timeout.statusTextRes)
        assertFalse(timeout.showProgress)
        assertEquals(R.drawable.ic_av_timer_timer_24dp, timeout.errorIconRes)

        val offline = CallUiState(status = CallStatus.OFFLINE).overlay
        assertEquals(R.string.nc_offline, offline.statusTextRes)
        assertFalse(offline.showProgress)
        assertEquals(R.drawable.ic_signal_wifi_off_white_24dp, offline.errorIconRes)

        val leaving = CallUiState(status = CallStatus.LEAVING).overlay
        assertEquals(R.string.nc_leaving_call, leaving.statusTextRes)
        assertTrue(leaving.showOverlay)
        assertTrue(leaving.showProgress)
        assertFalse(leaving.showParticipantGrid)
    }

    @Test
    fun `derived status flags reflect session lifecycle`() {
        assertFalse(CallUiState().isSessionAttached)
        assertTrue(CallUiState(status = CallStatus.CONNECTING).isSessionAttached)
        assertTrue(CallUiState(status = CallStatus.CONNECTING).isConnectingOrEstablished)
        assertFalse(CallUiState(status = CallStatus.CONNECTING).isConnectionEstablished)

        assertTrue(CallUiState(status = CallStatus.JOINED).isConnectionEstablished)
        assertTrue(CallUiState(status = CallStatus.IN_CONVERSATION).isConnectionEstablished)
        assertTrue(CallUiState(status = CallStatus.IN_CONVERSATION).isConnectingOrEstablished)

        assertTrue(CallUiState(status = CallStatus.RECONNECTING).isReconnecting)
        assertTrue(CallUiState(status = CallStatus.PUBLISHER_FAILED).isReconnecting)
        assertFalse(CallUiState(status = CallStatus.IN_CONVERSATION).isReconnecting)

        assertTrue(CallUiState(status = CallStatus.LEAVING).isLeaving)
        assertFalse(CallUiState(status = CallStatus.IN_CONVERSATION).isLeaving)
    }

    @Test
    fun `canRefreshRoomSession allows bounded refreshes only before IN_CONVERSATION`() {
        assertTrue(CallUiState(status = CallStatus.CONNECTING, roomJoinRefreshes = 0).canRefreshRoomSession)
        assertTrue(CallUiState(status = CallStatus.JOINED, roomJoinRefreshes = 0).canRefreshRoomSession)
        assertTrue(CallUiState(status = CallStatus.RECONNECTING, roomJoinRefreshes = 0).canRefreshRoomSession)
        assertTrue(CallUiState(status = CallStatus.CONNECTING, roomJoinRefreshes = 1).canRefreshRoomSession)

        assertFalse(CallUiState(status = CallStatus.IN_CONVERSATION, roomJoinRefreshes = 0).canRefreshRoomSession)
        assertFalse(
            CallUiState(
                status = CallStatus.CONNECTING,
                roomJoinRefreshes = CallUiState.MAX_ROOM_JOIN_REFRESHES
            ).canRefreshRoomSession
        )
        assertFalse(CallUiState(status = CallStatus.CONNECTING, roomJoinRefreshes = 3).canRefreshRoomSession)
    }

    @Test
    fun `hangupPopupTextRes maps 1-to-1, group moderator, and group participant`() {
        assertEquals(
            R.string.leave_call,
            CallUiState(isOneToOneConversation = true, isModerator = false).hangupPopupTextRes
        )
        assertEquals(
            R.string.end_call_for_everyone,
            CallUiState(isOneToOneConversation = false, isModerator = true).hangupPopupTextRes
        )
        assertNull(CallUiState(isOneToOneConversation = false, isModerator = false).hangupPopupTextRes)
    }

    @Test
    fun `resolveNewIntent routes leaving, empty, same-call, cross-account, and cross-room intents`() {
        val active = CallUiState(status = CallStatus.IN_CONVERSATION, roomToken = "room-a", userId = 10L)

        assertEquals(NewIntentDecision.KEEP_CURRENT, active.resolveNewIntent(null, 10L))
        assertEquals(NewIntentDecision.KEEP_CURRENT, active.resolveNewIntent("", 10L))
        assertEquals(NewIntentDecision.UPDATE_CURRENT_INTENT, active.resolveNewIntent("room-a", 10L))
        assertEquals(NewIntentDecision.SWITCH_ROOM, active.resolveNewIntent("room-a", 20L))
        assertEquals(NewIntentDecision.SWITCH_ROOM, active.resolveNewIntent("room-b", 10L))

        val leaving = active.copy(status = CallStatus.LEAVING)
        assertEquals(NewIntentDecision.IGNORE_LEAVING, leaving.resolveNewIntent("room-b", 10L))
    }

    @Test
    fun `resolveEndCallForAll enforces 1-to-1 and group hangup policy across all triggers`() {
        val oneToOne = CallUiState(isOneToOneConversation = true, isModerator = true)
        assertTrue(oneToOne.resolveEndCallForAll(HangupTrigger.PRIMARY_BUTTON))
        assertFalse(oneToOne.resolveEndCallForAll(HangupTrigger.SECONDARY_POPUP))
        assertTrue(oneToOne.resolveEndCallForAll(HangupTrigger.NOTIFICATION))

        val groupModerator = CallUiState(isOneToOneConversation = false, isModerator = true)
        assertFalse(groupModerator.resolveEndCallForAll(HangupTrigger.PRIMARY_BUTTON))
        assertTrue(groupModerator.resolveEndCallForAll(HangupTrigger.SECONDARY_POPUP))
        assertFalse(groupModerator.resolveEndCallForAll(HangupTrigger.NOTIFICATION))

        val groupParticipant = CallUiState(isOneToOneConversation = false, isModerator = false)
        assertFalse(groupParticipant.resolveEndCallForAll(HangupTrigger.PRIMARY_BUTTON))
        assertFalse(groupParticipant.resolveEndCallForAll(HangupTrigger.SECONDARY_POPUP))
        assertFalse(groupParticipant.resolveEndCallForAll(HangupTrigger.NOTIFICATION))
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
        val state = CallUiState(conversationUser = user, isModerator = true, currentConversation = ConversationDto())

        assertTrue(state.isAllowedToStartOrStopRecording)
        assertTrue(state.isAllowedToRaiseHand)
        assertTrue(state.isCallEndToEndEncryptionEnabled)
        assertFalse(state.copy(isModerator = false).isAllowedToStartOrStopRecording)
        assertTrue(CallUiState(isBreakoutRoom = true).isAllowedToRaiseHand)
        assertFalse(CallUiState().isAllowedToRaiseHand)
    }

    @Test
    fun `calling timeout triggers after 45 seconds when staying in JOINED`() =
        runTest {
            var timeoutCount = 0
            val holder = CallSessionStateHolder(
                scope = this,
                callingTimeoutMs = CallSessionStateHolder.DEFAULT_CALLING_TIMEOUT_MS,
                onTimeoutReached = { timeoutCount++ }
            )
            holder.attachSession(CallUiState(roomToken = "room-1", userId = 1L))

            assertTrue(holder.transitionTo(CallStatus.JOINED))
            advanceTimeBy((CallSessionStateHolder.DEFAULT_CALLING_TIMEOUT_MS - 1L).milliseconds)
            runCurrent()
            assertEquals(CallStatus.JOINED, holder.uiState.value.status)
            assertEquals(0, timeoutCount)

            advanceTimeBy(1L.milliseconds)
            runCurrent()
            assertEquals(CallStatus.CALLING_TIMEOUT, holder.uiState.value.status)
            assertEquals(1, timeoutCount)
        }

    @Test
    fun `calling timeout is cancelled on IN_CONVERSATION and on explicit cancel`() =
        runTest {
            var timeoutCount = 0
            val holder = CallSessionStateHolder(
                scope = this,
                callingTimeoutMs = 45_000L,
                onTimeoutReached = { timeoutCount++ }
            )
            holder.attachSession(CallUiState(roomToken = "room-1", userId = 1L))

            holder.transitionTo(CallStatus.JOINED)
            advanceTimeBy(20_000L.milliseconds)
            assertTrue(holder.transitionTo(CallStatus.IN_CONVERSATION))
            advanceTimeBy(45_000L.milliseconds)
            runCurrent()
            assertEquals(CallStatus.IN_CONVERSATION, holder.uiState.value.status)
            assertEquals(0, timeoutCount)

            holder.transitionTo(CallStatus.JOINED)
            holder.cancelCallingTimeout()
            advanceTimeBy(60_000L.milliseconds)
            runCurrent()
            assertEquals(CallStatus.JOINED, holder.uiState.value.status)
            assertEquals(0, timeoutCount)
        }

    @Test
    fun `duplicate state transition returns false`() =
        runTest {
            val holder = CallSessionStateHolder(scope = this)
            holder.attachSession(CallUiState(roomToken = "room-1", userId = 1L))
            assertFalse(holder.transitionTo(CallStatus.CONNECTING))
            assertTrue(holder.transitionTo(CallStatus.IN_CONVERSATION))
            assertFalse(holder.transitionTo(CallStatus.IN_CONVERSATION))
        }

    @Test
    fun `update modifies state atomically and clear resets session`() =
        runTest {
            val holder = CallSessionStateHolder(scope = this)
            holder.attachSession(CallUiState(roomToken = "room-1", userId = 1L))

            holder.update { it.copy(showRecordingConsentDialog = true) }
            assertTrue(holder.uiState.value.showRecordingConsentDialog)
            assertFalse(holder.uiState.value.recordingConsentGiven)

            holder.update { it.copy(recordingConsentGiven = true, showRecordingConsentDialog = false) }
            assertFalse(holder.uiState.value.showRecordingConsentDialog)
            assertTrue(holder.uiState.value.recordingConsentGiven)

            holder.clear()
            assertNull(holder.uiState.value.status)
            assertEquals("", holder.uiState.value.roomToken)
            assertFalse(holder.uiState.value.recordingConsentGiven)
        }
}
