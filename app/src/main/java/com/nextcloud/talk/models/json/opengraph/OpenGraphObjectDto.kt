/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.opengraph

import android.os.Parcelable
import com.nextcloud.talk.utils.serialization.LenientStringSerializer
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class OpenGraphObjectDto(
    @Serializable(with = LenientStringSerializer::class)
    var id: String = "",
    var name: String = "",
    var description: String? = null,
    var thumb: String? = null,
    var link: String? = null
) : Parcelable
