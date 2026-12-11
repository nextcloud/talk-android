/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.utils.serialization

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LenientStringSerializerTest {

    @Serializable
    private data class Model(
        @Serializable(with = LenientStringSerializer::class)
        val value: String
    )

    private fun decode(json: String): Model = KotlinxJson.decodeFromString(Model.serializer(), json)

    @Test
    fun decodesPrimitivesAsString() {
        assertEquals("abc", decode("""{"value":"abc"}""").value)
        assertEquals("42", decode("""{"value":42}""").value)
        assertEquals("true", decode("""{"value":true}""").value)
    }

    @Test
    fun rejectsNonPrimitivesWithSerializationException() {
        assertThrows(SerializationException::class.java) { decode("""{"value":{"nested":1}}""") }
        assertThrows(SerializationException::class.java) { decode("""{"value":[1]}""") }
        assertThrows(SerializationException::class.java) { decode("""{"value":null}""") }
    }
}
