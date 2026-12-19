/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.models.json.upcomingEvents

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class UpcomingEventDto(
    var uri: String = "",
    var recurrenceId: Long? = null,
    var calendarUri: String = "",
    var start: Long? = null,
    var summary: String? = null,
    var location: String? = null,
    var calendarAppUrl: String? = null
) : Parcelable
