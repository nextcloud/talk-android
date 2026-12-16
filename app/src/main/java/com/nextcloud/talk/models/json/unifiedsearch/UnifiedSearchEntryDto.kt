/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Álvaro Brey <alvaro@alvarobrey.com>
 * SPDX-FileCopyrightText: 2022 Nextcloud GmbH
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.unifiedsearch

import android.os.Parcelable
import com.nextcloud.talk.utils.serialization.LenientStringMapSerializer
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class UnifiedSearchEntryDto(
    var thumbnailUrl: String? = null,
    var title: String? = null,
    var subline: String? = null,
    var resourceUrl: String? = null,
    var icon: String? = null,
    var rounded: Boolean? = null,
    @Serializable(with = LenientStringMapSerializer::class)
    var attributes: Map<String, String>? = null
) : Parcelable
