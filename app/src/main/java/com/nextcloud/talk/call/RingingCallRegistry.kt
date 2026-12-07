/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.call

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The incoming calls that ring on this device, by account and by the id of their notification on the server. The
 * server deletes that notification once the user joined the call, e.g. on another device, and the delete push for it
 * is handled in another run of the NotificationWorker than the one that rings: this registry lets it withdraw the call.
 */
@Singleton
class RingingCallRegistry @Inject constructor() {

    // one entry per watch, so that a push delivered twice can't replace the registration of the other ring
    private val calls = ConcurrentHashMap.newKeySet<Registration>()

    /**
     * Watches a ringing call with [ringWatcher] and withdraws it once through [withdraw]: when it stops ringing, or as
     * [CallRingState.ENDED] when the notification [notificationId] of the account [userId] is deleted (see
     * [withdraw]), which also cancels the calling coroutine. Without [notificationId], only [ringWatcher] can end it.
     */
    suspend fun watch(
        userId: Long,
        notificationId: Long?,
        ringWatcher: IncomingCallRingWatcher,
        withdraw: (CallRingState) -> Unit
    ) {
        val ringing = currentCoroutineContext().job
        val registration = notificationId?.let {
            Registration(userId, it) {
                ringing.cancel()
                withdraw(CallRingState.ENDED)
            }.also(calls::add)
        }
        try {
            val ringEnd = ringWatcher.awaitRingEnd()
            // a delete push that withdrew the call meanwhile has unregistered it already
            if (ringEnd != null && registration?.unregister() != false) {
                withdraw(ringEnd)
            }
        } finally {
            registration?.unregister()
        }
    }

    /** Withdraws the ringing call whose notification was deleted; returns whether there was one. */
    fun withdraw(userId: Long, notificationId: Long): Boolean =
        withdrawMatching { it.userId == userId && it.notificationId == notificationId }

    /** Withdraws all ringing calls of the account [userId], whose notifications were all deleted. */
    fun withdrawAll(userId: Long) {
        withdrawMatching { it.userId == userId }
    }

    private fun withdrawMatching(predicate: (Registration) -> Boolean): Boolean {
        // only whoever removes a registration withdraws its call
        val withdrawn = calls.filter(predicate).filter { calls.remove(it) }
        withdrawn.forEach { it.withdraw() }
        return withdrawn.isNotEmpty()
    }

    private inner class Registration(val userId: Long, val notificationId: Long, val withdraw: () -> Unit) {
        /** Returns false when the call was unregistered already, e.g. withdrawn because of a delete push. */
        fun unregister(): Boolean = calls.remove(this)
    }
}
