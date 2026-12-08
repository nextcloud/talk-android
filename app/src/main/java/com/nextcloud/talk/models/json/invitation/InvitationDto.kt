/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.invitation

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class InvitationDto(
    var id: Int = 0,
    var state: Int = 0,
    var localCloudId: String? = null,
    var localToken: String? = null,
    var remoteAttendeeId: Int = 0,
    var remoteServerUrl: String? = null,
    var remoteToken: String? = null,
    var roomName: String? = null,
    var userId: String? = null,
    var inviterCloudId: String? = null,
    var inviterDisplayName: String? = null
) : Parcelable
