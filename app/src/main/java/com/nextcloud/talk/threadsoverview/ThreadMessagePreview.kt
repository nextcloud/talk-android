/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.threadsoverview

import com.nextcloud.talk.data.database.mappers.toDomainModel
import com.nextcloud.talk.models.json.threads.ThreadInfoDto

/** The latest message of a thread as shown in thread lists: the author's first name and the message text. */
data class ThreadMessagePreview(val author: String, val text: String)

fun ThreadInfoDto.messagePreview(): ThreadMessagePreview {
    val message = (last ?: first)?.toDomainModel()
    return ThreadMessagePreview(
        author = message?.actorDisplayName?.substringBefore(' ').orEmpty(),
        text = message?.getRichText().orEmpty()
    )
}
