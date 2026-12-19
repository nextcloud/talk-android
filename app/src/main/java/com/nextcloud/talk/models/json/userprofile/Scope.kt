/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-FileCopyrightText: 2021 Tobias Kaminsky <tobias.kaminsky@nextcloud.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.userprofile

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable(with = ScopeSerializer::class)
enum class Scope(val id: String) {
    PRIVATE("v2-private"),
    LOCAL("v2-local"),
    FEDERATED("v2-federated"),
    PUBLISHED("v2-published")
}

/**
 * Maps a scope to its server id. Unknown ids fall back to [Scope.PRIVATE].
 */
object ScopeSerializer : KSerializer<Scope> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.nextcloud.talk.models.json.userprofile.Scope", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Scope {
        val id = decoder.decodeString()
        return Scope.entries.firstOrNull { it.id == id } ?: Scope.PRIVATE
    }

    override fun serialize(encoder: Encoder, value: Scope) = encoder.encodeString(value.id)
}
