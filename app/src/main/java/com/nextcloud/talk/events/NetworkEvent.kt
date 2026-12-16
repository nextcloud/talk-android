/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2017-2019 Mario Danic <mario@lovelyhq.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.events

data class NetworkEvent(val networkConnectionEvent: NetworkConnectionEvent) {
    enum class NetworkConnectionEvent {
        NETWORK_CONNECTED,
        NETWORK_DISCONNECTED
    }
}
