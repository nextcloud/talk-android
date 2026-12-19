/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-FileCopyrightText: 2022 Tim Krüger <t@timkrueger.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.status

import android.os.Parcelable
import com.nextcloud.talk.utils.serialization.LenientStringSerializer
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class ClearAtDto(
    var type: String = "",
    // seconds for type "period", a keyword such as "day" for type "end-of"
    @Serializable(with = LenientStringSerializer::class)
    var time: String = ""
) : Parcelable
