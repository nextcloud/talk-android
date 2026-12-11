/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Tim Krüger <t@timkrueger.me>
 * SPDX-FileCopyrightText: 2017-2018 Mario Danic <mario@lovelyhq.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.autocomplete

import android.os.Parcelable
import com.nextcloud.talk.utils.serialization.LenientStringSerializer
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class AutocompleteUserDto(
    // a numeric user id is sent as a number, also where it is used as label or unique name
    @Serializable(with = LenientStringSerializer::class)
    var id: String? = null,
    @Serializable(with = LenientStringSerializer::class)
    var label: String? = null,
    var source: String? = null,
    @Serializable(with = LenientStringSerializer::class)
    var shareWithDisplayNameUnique: String? = null
) : Parcelable
