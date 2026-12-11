/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-FileCopyrightText: 2021 Tim Krüger <t@timkrueger.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.status

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class StatusDto(
    var userId: String? = null,
    var message: String? = null,
    /* TODO Change to enum */
    var messageId: String? = null,
    var messageIsPredefined: Boolean = false,
    var icon: String? = null,
    var clearAt: Long = 0,
    /* TODO Change to enum */
    var status: String = "offline",
    var statusIsUserDefined: Boolean = false
) : Parcelable
