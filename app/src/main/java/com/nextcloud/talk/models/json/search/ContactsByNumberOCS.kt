/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-FileCopyrightText: 2020 Tobias Kaminsky <tobias.kaminsky@nextcloud.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.search

import android.os.Parcelable
import com.nextcloud.talk.models.json.generic.GenericMetaDto
import com.nextcloud.talk.utils.serialization.LenientStringMapSerializer
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class ContactsByNumberOCS(
    var meta: GenericMetaDto? = null,
    @SerialName("data")
    @Serializable(with = LenientStringMapSerializer::class)
    var map: Map<String, String>? = HashMap()
) : Parcelable
