/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.call

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class RingingCallRegistryTest {

    private val registry = RingingCallRegistry()

    private class RingingCall {
        val withdrawals = mutableListOf<CallRingState>()
        var checks = 0
        var serverState = CallRingState.RINGING
        var isWaitingForUser = true

        val watcher = IncomingCallRingWatcher(
            checkRing = {
                checks++
                serverState
            },
            isCallWaitingForUser = { isWaitingForUser }
        )
    }

    private fun TestScope.ring(call: RingingCall, userId: Long = USER, notificationId: Long? = NOTIFICATION): Job =
        launch(start = CoroutineStart.UNDISPATCHED) {
            registry.watch(userId, notificationId, call.watcher) { call.withdrawals.add(it) }
        }

    @Test
    fun `a delete push withdraws the ringing call as ended and stops checking it`() =
        runTest {
            val call = RingingCall()
            val job = ring(call)
            advanceTimeBy(3 * IncomingCallRingWatcher.CHECK_INTERVAL_MILLIS)
            val checksBeforeDelete = call.checks

            assertTrue(registry.withdraw(USER, NOTIFICATION))
            advanceUntilIdle()

            assertEquals(listOf(CallRingState.ENDED), call.withdrawals)
            assertTrue(job.isCancelled)
            assertEquals(checksBeforeDelete, call.checks)
        }

    @Test
    fun `a delete push right after the call was posted withdraws it`() =
        runTest {
            val call = RingingCall()
            ring(call)

            assertTrue(registry.withdraw(USER, NOTIFICATION))

            assertEquals(listOf(CallRingState.ENDED), call.withdrawals)
        }

    @Test
    fun `a delete push for another notification or account leaves the call ringing`() =
        runTest {
            val call = RingingCall()
            val job = ring(call)

            assertFalse(registry.withdraw(USER, OTHER_NOTIFICATION))
            assertFalse(registry.withdraw(OTHER_USER, NOTIFICATION))
            registry.withdrawAll(OTHER_USER)

            assertTrue(call.withdrawals.isEmpty())
            assertTrue(job.isActive)
            job.cancel()
        }

    @Test
    fun `a delete push after the call stopped ringing withdraws nothing more`() =
        runTest {
            val call = RingingCall()
            call.serverState = CallRingState.MISSED
            ring(call)
            advanceUntilIdle()

            assertFalse(registry.withdraw(USER, NOTIFICATION))
            assertEquals(listOf(CallRingState.MISSED), call.withdrawals)
        }

    @Test
    fun `a call that no longer waits for the user is neither withdrawn nor kept registered`() =
        runTest {
            val call = RingingCall()
            ring(call)
            call.isWaitingForUser = false
            advanceUntilIdle()

            assertFalse(registry.withdraw(USER, NOTIFICATION))
            assertTrue(call.withdrawals.isEmpty())
        }

    @Test
    fun `a push delivered twice keeps both rings withdrawable`() =
        runTest {
            val first = RingingCall()
            val duplicate = RingingCall()
            ring(first)
            ring(duplicate)

            first.serverState = CallRingState.MISSED
            advanceTimeBy(IncomingCallRingWatcher.CHECK_INTERVAL_MILLIS + 1)
            assertEquals(listOf(CallRingState.MISSED), first.withdrawals)

            assertTrue(registry.withdraw(USER, NOTIFICATION))
            assertEquals(listOf(CallRingState.ENDED), duplicate.withdrawals)
        }

    @Test
    fun `a delete of all notifications withdraws all ringing calls of the account`() =
        runTest {
            val first = RingingCall()
            val second = RingingCall()
            val ofOtherAccount = RingingCall()
            ring(first)
            ring(second, notificationId = OTHER_NOTIFICATION)
            val otherJob = ring(ofOtherAccount, userId = OTHER_USER)

            registry.withdrawAll(USER)

            assertEquals(listOf(CallRingState.ENDED), first.withdrawals)
            assertEquals(listOf(CallRingState.ENDED), second.withdrawals)
            assertTrue(ofOtherAccount.withdrawals.isEmpty())
            otherJob.cancel()
        }

    @Test
    fun `a call without a server notification id can only end by itself`() =
        runTest {
            val call = RingingCall()
            ring(call, notificationId = null)
            registry.withdrawAll(USER)
            advanceUntilIdle()

            assertEquals(listOf(CallRingState.MISSED), call.withdrawals)
        }

    @Test
    fun `a delete push racing with the end of the ring withdraws the call once`() {
        repeat(RACE_ROUNDS) {
            val withdrawals = AtomicInteger()
            val isChecking = CountDownLatch(1)
            val watcher = IncomingCallRingWatcher(
                checkRing = {
                    isChecking.countDown()
                    CallRingState.MISSED
                },
                isCallWaitingForUser = { true }
            )
            val deleter = thread {
                isChecking.await()
                registry.withdraw(USER, NOTIFICATION)
            }
            // a delete push that wins cancels the watch
            runCatching {
                runBlocking { registry.watch(USER, NOTIFICATION, watcher) { withdrawals.incrementAndGet() } }
            }
            deleter.join()

            assertEquals(1, withdrawals.get())
        }
    }

    companion object {
        private const val USER = 1L
        private const val OTHER_USER = 2L
        private const val NOTIFICATION = 10L
        private const val OTHER_NOTIFICATION = 11L
        private const val RACE_ROUNDS = 500
    }
}
