/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Julius Linus <juliuslinus1@gmail.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.models.json.participants

import android.os.Parcelable
import com.nextcloud.talk.utils.serialization.LenientStringSerializer
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class TalkBanDto(
    @Serializable(with = LenientStringSerializer::class)
    var id: String? = null,
    var moderatorActorType: String? = null,
    var moderatorActorId: String? = null,
    var moderatorDisplayName: String? = null,
    var bannedActorType: String? = null,
    var bannedActorId: String? = null,
    var bannedDisplayName: String? = null,
    var bannedTime: Int? = null,
    var internalNote: String? = null
) : Parcelable
