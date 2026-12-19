/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.models.json.chatpostattachment

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

@OptIn(ExperimentalSerializationApi::class)
@Serializable
class PostConversationAttachmentRequestDto {

    var filePath: String? = null

    var referenceId: String? = null

    var talkMetaData: String? = null

    var fileName: String? = null

    @EncodeDefault
    var allowUpdate: Boolean? = false
}
