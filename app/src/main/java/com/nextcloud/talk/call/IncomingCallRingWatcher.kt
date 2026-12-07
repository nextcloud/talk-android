/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.call

import com.nextcloud.talk.models.json.participants.ParticipantDto
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicBoolean

/** What the server says about an incoming call that rings for the user. */
enum class CallRingState {
    RINGING,

    /** The call ended without the user joining it. */
    MISSED,

    /** The user joined on another device, or the call can't ring for them anymore, e.g. the conversation is gone. */
    ENDED
}

/**
 * Asks the server how long an incoming call rings. [checkRing] is called right away and then [checkIntervalMillis]
 * after each answer, until the call stops ringing on the server, stops waiting for the user on this device
 * ([isWaitingForUser]), or rang for [maxRingTimeMillis]. A [checkRing] that can't tell, e.g. because of a network
 * error, answers [CallRingState.RINGING] so that the call keeps ringing until the time is up.
 */
class IncomingCallRingWatcher(
    private val checkRing: suspend () -> CallRingState,
    private val isCallWaitingForUser: () -> Boolean,
    private val maxRingTimeMillis: Long = MAX_RING_TIME_MILLIS,
    private val checkIntervalMillis: Long = CHECK_INTERVAL_MILLIS
) {
    private val hasWaitedForUser = AtomicBoolean(false)

    /**
     * Whether the call waits for the user on this device. Posting its notification and registering it with Telecom
     * take effect asynchronously, so it counts as waiting until it did so once.
     */
    fun isWaitingForUser(): Boolean {
        if (isCallWaitingForUser()) {
            hasWaitedForUser.set(true)
            return true
        }
        return !hasWaitedForUser.get()
    }

    /**
     * Returns [CallRingState.MISSED] or [CallRingState.ENDED] when the ring has to be withdrawn, and null when the
     * call no longer waits for the user on this device, e.g. because they answered or declined it here.
     */
    suspend fun awaitRingEnd(): CallRingState? {
        val ringEnd = withTimeoutOrNull(maxRingTimeMillis) {
            var state = CallRingState.RINGING
            while (isWaitingForUser()) {
                state = checkRing()
                if (state != CallRingState.RINGING) {
                    break
                }
                delay(checkIntervalMillis)
            }
            state
        } ?: CallRingState.MISSED
        return ringEnd.takeIf { it != CallRingState.RINGING && isWaitingForUser() }
    }

    companion object {
        const val MAX_RING_TIME_MILLIS = 45_000L
        const val CHECK_INTERVAL_MILLIS = 2_000L

        /** Maps the status code of the call notification state endpoint of the server. */
        fun ringStateOfNotificationState(statusCode: Int): CallRingState =
            when (statusCode) {
                HttpURLConnection.HTTP_CREATED -> CallRingState.MISSED
                HttpURLConnection.HTTP_FORBIDDEN, HttpURLConnection.HTTP_NOT_FOUND -> CallRingState.ENDED
                else -> CallRingState.RINGING
            }

        /**
         * Maps the participants in the call, for servers without the call notification state endpoint: the call
         * ended once nobody is in it anymore, and the user joined on another device once they are in it.
         */
        fun ringStateOfPeers(statusCode: Int, participants: List<ParticipantDto>?, userId: String?): CallRingState =
            when {
                statusCode == HttpURLConnection.HTTP_FORBIDDEN || statusCode == HttpURLConnection.HTTP_NOT_FOUND ->
                    CallRingState.ENDED

                statusCode != HttpURLConnection.HTTP_OK || participants == null -> CallRingState.RINGING

                participants.any { it.actorId == userId && it.actorType == ParticipantDto.ActorType.USERS } ->
                    CallRingState.ENDED

                participants.isEmpty() -> CallRingState.MISSED

                else -> CallRingState.RINGING
            }
    }
}
