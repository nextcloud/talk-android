/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.repositories.reactions

import com.nextcloud.talk.models.json.reactions.ReactionVoterDto

/**
 * Someone who reacted to a message with [emoji]. [isSelf] marks the reactions of the current account.
 */
data class ReactionVoter(
    val emoji: String,
    val actorType: ReactionVoterDto.ReactionActorType?,
    val actorId: String?,
    val displayName: String?,
    val timestamp: Long,
    val isSelf: Boolean = false
)
