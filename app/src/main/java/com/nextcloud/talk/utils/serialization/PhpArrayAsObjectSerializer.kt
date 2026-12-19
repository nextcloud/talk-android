/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.utils.serialization

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer

/**
 * Decodes a JSON object with [serializer], also accepting a JSON list: the server encodes a PHP array as a list when
 * it is empty or its keys are 0..n-1. The items of a list become the values of an object keyed by their index.
 */
open class PhpArrayAsObjectSerializer<T : Any>(serializer: KSerializer<T>) :
    JsonTransformingSerializer<T>(serializer) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonArray) {
            JsonObject(element.withIndex().associate { (index, item) -> index.toString() to item })
        } else {
            element
        }
}

/**
 * A map of strings to strings that may be sent as a PHP array list, with values of any primitive type. Entries with a
 * null, object or list value are left out, so one unusable value does not fail the whole response.
 */
object LenientStringMapSerializer :
    PhpArrayAsObjectSerializer<Map<String, String>>(MapSerializer(String.serializer(), LenientStringSerializer)) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        val map = super.transformDeserialize(element)
        return if (map is JsonObject) JsonObject(map.filterValues { it is JsonPrimitive && it != JsonNull }) else map
    }
}
