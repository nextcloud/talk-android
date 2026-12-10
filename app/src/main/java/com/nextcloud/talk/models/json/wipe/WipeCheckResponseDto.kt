/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.models.json.wipe

import kotlinx.serialization.Serializable

@Serializable
data class WipeCheckResponseDto(var wipe: Boolean = false)
