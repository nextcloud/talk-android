/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2025 Julius Linus <juliuslinus1@gmail.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.models.json.profile

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class ProfileDto(
    var userId: String? = null,
    var address: String? = null,
    var biography: String? = null,
    @SerialName("displayname")
    var displayName: String? = null,
    var headline: String? = null,
    @SerialName("organisation")
    var company: String? = null,
    var pronouns: String? = null,
    var role: String? = null,
    var actions: List<CoreProfileActionDto>? = null,
    var timezone: String? = null,
    var timezoneOffset: Int? = null
) : Parcelable
