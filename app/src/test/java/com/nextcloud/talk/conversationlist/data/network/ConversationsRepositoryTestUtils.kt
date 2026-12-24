/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.conversationlist.data.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking

/**
 * Cancels the coroutines the repository runs in the background and waits until they are done. Call it before closing
 * the database the repository works on.
 */
internal fun OfflineFirstConversationsRepository.stopBackgroundWork() {
    val scope = OfflineFirstConversationsRepository::class.java.getDeclaredField("scope")
        .apply { isAccessible = true }
        .get(this) as CoroutineScope
    runBlocking { scope.coroutineContext.job.cancelAndJoin() }
}
