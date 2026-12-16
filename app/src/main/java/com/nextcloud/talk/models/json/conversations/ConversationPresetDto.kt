/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.conversations

import android.os.Parcelable
import com.nextcloud.talk.utils.serialization.PhpArrayAsObjectSerializer
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

/**
 * A conversation type offered by the server, with the parameters it applies on creation.
 */
@Parcelize
@Serializable
data class ConversationPresetDto(
    var identifier: String? = null,
    var name: String? = null,
    var description: String? = null,
    @Serializable(with = PresetParametersSerializer::class)
    var parameters: HashMap<String, Int>? = null
) : Parcelable

/** Decodes the preset parameters, accepting `[]` for a preset without parameters. */
object PresetParametersSerializer : PhpArrayAsObjectSerializer<HashMap<String, Int>>(serializer())
