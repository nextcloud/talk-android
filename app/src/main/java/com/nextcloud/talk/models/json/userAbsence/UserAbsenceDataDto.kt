/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Sowjanya Kota <sowjanya.kch@gmail.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.models.json.userAbsence

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class UserAbsenceDataDto(
    var id: String = "",
    var userId: String = "",
    var startDate: Int = 0,
    var endDate: Int = 0,
    var shortMessage: String = "",
    var message: String = "",
    var replacementUserId: String? = null,
    var replacementUserDisplayName: String? = null
) : Parcelable
