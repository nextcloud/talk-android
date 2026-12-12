/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.models.json.chatprobeattachmentfolder

import android.os.Parcelable
import com.nextcloud.talk.utils.serialization.LenientStringMapSerializer
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
data class ChatProbeAttachmentDataDto(
    var folder: String? = null,
    // one single entry map per file, from the desired to the final name
    var renames: List<
        @Serializable(with = LenientStringMapSerializer::class)
        Map<String, String>
        >? = null
) : Parcelable
