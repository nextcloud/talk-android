/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.opengraph

import android.os.Parcelable
import com.nextcloud.talk.utils.serialization.PhpArrayAsObjectSerializer
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

@Parcelize
@Serializable
data class OpenGraphResponseDto(
    // a reference the server could not resolve has a null value
    @Serializable(with = ReferencesSerializer::class)
    var references: HashMap<String, ReferenceDto?>? = null
) : Parcelable

/** Decodes the references, accepting `[]` when the server resolved none. */
object ReferencesSerializer : PhpArrayAsObjectSerializer<HashMap<String, ReferenceDto?>>(serializer())
