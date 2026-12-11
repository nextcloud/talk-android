/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.call

import com.nextcloud.talk.call.IncomingCallRingWatcher.Companion.CHECK_INTERVAL_MILLIS
import com.nextcloud.talk.call.IncomingCallRingWatcher.Companion.MAX_RING_TIME_MILLIS
import com.nextcloud.talk.call.IncomingCallRingWatcher.Companion.ringStateOfNotificationState
import com.nextcloud.talk.call.IncomingCallRingWatcher.Companion.ringStateOfPeers
import com.nextcloud.talk.models.json.participants.ParticipantDto
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingCallRingWatcherTest {

    private fun TestScope.watcher(
        isWaitingForUser: () -> Boolean = { true },
        requestDurationMillis: Long = 0,
        answers: (Int) -> CallRingState
    ): Pair<IncomingCallRingWatcher, MutableList<Long>> {
        val checkTimes = mutableListOf<Long>()
        val watcher = IncomingCallRingWatcher(
            checkRing = {
                checkTimes.add(currentTime)
                delay(requestDurationMillis)
                answers(checkTimes.size)
            },
            isCallWaitingForUser = isWaitingForUser
        )
        return watcher to checkTimes
    }

    @Test
    fun `checks right away and then the check interval after each answer`() =
        runTest {
            val requestDuration = 300L
            val (watcher, checkTimes) = watcher(requestDurationMillis = requestDuration) { check ->
                if (check == 3) CallRingState.ENDED else CallRingState.RINGING
            }

            assertEquals(CallRingState.ENDED, watcher.awaitRingEnd())
            val step = requestDuration + CHECK_INTERVAL_MILLIS
            assertEquals(listOf(0L, step, 2 * step), checkTimes)
        }

    @Test
    fun `keeps checking while the call notification is not posted yet`() =
        runTest {
            var isPosted = false
            val (watcher, checkTimes) = watcher(isWaitingForUser = { isPosted }) { check ->
                isPosted = true
                if (check == 2) CallRingState.ENDED else CallRingState.RINGING
            }

            assertEquals(CallRingState.ENDED, watcher.awaitRingEnd())
            assertEquals(2, checkTimes.size)
        }

    @Test
    fun `reports a missed call when the server says so`() =
        runTest {
            val (watcher, _) = watcher { check ->
                if (check == 2) CallRingState.MISSED else CallRingState.RINGING
            }

            assertEquals(CallRingState.MISSED, watcher.awaitRingEnd())
        }

    @Test
    fun `ends as missed after ringing for the maximum ring time`() =
        runTest {
            val (watcher, checkTimes) = watcher { CallRingState.RINGING }

            assertEquals(CallRingState.MISSED, watcher.awaitRingEnd())
            assertEquals(MAX_RING_TIME_MILLIS, currentTime)
            assertEquals(
                (0L until MAX_RING_TIME_MILLIS step CHECK_INTERVAL_MILLIS).toList(),
                checkTimes.filter { it < MAX_RING_TIME_MILLIS }
            )
        }

    @Test
    fun `stops without withdrawing once the call no longer waits for the user`() =
        runTest {
            var isWaiting = true
            val (watcher, checkTimes) = watcher(isWaitingForUser = { isWaiting }) { check ->
                if (check == 2) isWaiting = false
                CallRingState.RINGING
            }

            assertNull(watcher.awaitRingEnd())
            assertEquals(2, checkTimes.size)
        }

    @Test
    fun `ignores the server state when the user answered on this device meanwhile`() =
        runTest {
            var isWaiting = true
            val (watcher, _) = watcher(isWaitingForUser = { isWaiting }) {
                // the user joined on this device, which the server reports as joined elsewhere
                isWaiting = false
                CallRingState.ENDED
            }

            assertNull(watcher.awaitRingEnd())
        }

    @Test
    fun `does not report a missed call on timeout once the call no longer waits for the user`() =
        runTest {
            var isWaiting = true
            val (watcher, _) = watcher(
                isWaitingForUser = { isWaiting },
                requestDurationMillis =
                2 * MAX_RING_TIME_MILLIS
            ) {
                CallRingState.RINGING
            }
            watcher.isWaitingForUser()
            isWaiting = false

            assertNull(watcher.awaitRingEnd())
        }

    @Test
    fun `maps the call notification state`() {
        assertEquals(CallRingState.RINGING, ringStateOfNotificationState(200))
        assertEquals(CallRingState.MISSED, ringStateOfNotificationState(201))
        assertEquals(CallRingState.ENDED, ringStateOfNotificationState(403))
        assertEquals(CallRingState.ENDED, ringStateOfNotificationState(404))
        assertEquals(CallRingState.RINGING, ringStateOfNotificationState(500))
        assertEquals(CallRingState.RINGING, ringStateOfNotificationState(401))
    }

    @Test
    fun `maps the participants in the call`() {
        val caller = ParticipantDto(actorId = "caller", actorType = ParticipantDto.ActorType.USERS)
        val user = ParticipantDto(actorId = "user", actorType = ParticipantDto.ActorType.USERS)
        val guestWithUserId = ParticipantDto(actorId = "user", actorType = ParticipantDto.ActorType.GUESTS)

        assertEquals(CallRingState.RINGING, ringStateOfPeers(200, listOf(caller), "user"))
        assertEquals(CallRingState.RINGING, ringStateOfPeers(200, listOf(caller, guestWithUserId), "user"))
        assertEquals(CallRingState.ENDED, ringStateOfPeers(200, listOf(caller, user), "user"))
        assertEquals(CallRingState.MISSED, ringStateOfPeers(200, emptyList(), "user"))
        assertEquals(CallRingState.ENDED, ringStateOfPeers(404, null, "user"))
        assertEquals(CallRingState.ENDED, ringStateOfPeers(403, null, "user"))
        assertEquals(CallRingState.RINGING, ringStateOfPeers(503, null, "user"))
    }
}
