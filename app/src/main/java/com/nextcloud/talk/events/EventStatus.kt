/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2021-2022 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-FileCopyrightText: 2017-2018 Mario Danic <mario@lovelyhq.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.events

data class EventStatus(val userId: Long, val eventType: EventType, val isAllGood: Boolean) {
    enum class EventType {
        PUSH_REGISTRATION,
        CAPABILITIES_FETCH,
        SIGNALING_SETTINGS,
        CONVERSATION_UPDATE,
        PARTICIPANTS_UPDATE
    }
}
