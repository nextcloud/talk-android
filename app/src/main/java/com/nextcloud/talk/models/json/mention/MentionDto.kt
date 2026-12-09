/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Tim Krüger <t@timkrueger.me>
 * SPDX-FileCopyrightText: 2017-2018 Mario Danic <mario@lovelyhq.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.mention

import android.os.Parcelable
import com.nextcloud.talk.utils.serialization.LenientStringSerializer
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Parcelize
@Serializable
data class MentionDto(
    @Serializable(with = LenientStringSerializer::class)
    var mentionId: String? = null,
    @Serializable(with = LenientStringSerializer::class)
    var id: String? = null,
    var label: String? = null,
    // type of user (guests or users or calls)
    var source: String? = null,
    var status: String? = null,
    var statusIcon: String? = null,
    var statusMessage: String? = null,
    @Transient
    var roomToken: String? = null,
    // e.g. the email address of an email guest, or the number of participants for the mention of everyone
    @Serializable(with = LenientStringSerializer::class)
    var details: String? = null
) : Parcelable
