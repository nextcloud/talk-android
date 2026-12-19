/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Tim Krüger <t@timkrueger.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.shareditems.model

sealed interface SharedItem {
    val id: String
    val name: String
    val actorId: String
    val actorName: String
    val dateTime: String

    /** Epoch seconds of the message, matching ChatMessage/ChatMessageDto's own timestamp convention. */
    val timestamp: Long

    /** Id of the message that shared the item, unlike [id] unique within a conversation. */
    val messageId: Long
}
