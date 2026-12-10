/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.conversations

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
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

/**
 * Decodes the preset parameters, accepting `[]` for a preset without parameters: the server encodes an empty
 * PHP array as a JSON list instead of an object.
 */
object PresetParametersSerializer : JsonTransformingSerializer<HashMap<String, Int>>(serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonArray && element.isEmpty()) JsonObject(emptyMap()) else element
}
