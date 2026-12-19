/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.status.predefined

import android.os.Parcelable
import com.nextcloud.talk.models.json.status.ClearAtDto
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class PredefinedStatusDto(
    var id: String = "",
    var icon: String? = null,
    var message: String = "",
    var clearAt: ClearAtDto? = null
) : Parcelable
