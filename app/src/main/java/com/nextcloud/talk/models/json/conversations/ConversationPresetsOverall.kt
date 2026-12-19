/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.models.json.conversations

import android.os.Parcelable
import com.nextcloud.talk.models.json.generic.GenericMetaDto
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class ConversationPresetsOverall(var ocs: ConversationPresetsOCS? = null) : Parcelable

@Parcelize
@Serializable
data class ConversationPresetsOCS(var meta: GenericMetaDto? = null, var data: List<ConversationPresetDto>? = null) :
    Parcelable
