/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.chat.ui

import com.nextcloud.talk.models.json.mention.MentionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MentionSuggestionsTest {

    @Test
    fun teamSourceShowsTeamLabelInsteadOfObjectId() {
        assertEquals("Team", mentionSecondaryText(MENTION_SOURCE_TEAMS, "team/RFu2UR8oOhEaI6OKUlQ", "Team"))
    }

    @Test
    fun nonTeamSourceShowsMentionHandle() {
        assertEquals("@admin", mentionSecondaryText("users", "admin", "Team"))
    }

    private val avatarSource = MentionAvatarSource("https://cloud.example.com", "Basic abc", "room1")

    private fun mention(id: String, source: String) = MentionDto(id, id, id, source, null, null, null, null)

    @Test
    fun ownUserMentionIsShownAsSelfChip() {
        val chip = mention("alice", "users").toChipModel("Alice", avatarSource, "alice", darkTheme = false)
        assertTrue(chip.isSelfMention)
        assertEquals("user", chip.type)
        assertEquals("Alice", chip.name)
    }

    @Test
    fun otherUserMentionIsNotSelfChipAndHasAvatar() {
        val chip = mention("bob", "users").toChipModel("Bob", avatarSource, "alice", darkTheme = false)
        assertFalse(chip.isSelfMention)
        assertTrue(chip.avatarUrl!!.startsWith("https://cloud.example.com"))
        assertNull(chip.avatarAuthHeader)
    }

    @Test
    fun federatedMentionSendsCredentialsForItsAvatar() {
        val chip = mention("alice@other.example.com", MENTION_SOURCE_FEDERATION)
            .toChipModel("Alice", avatarSource, "alice", darkTheme = false)
        assertTrue(chip.isFederated)
        assertFalse(chip.isSelfMention)
        assertEquals("Basic abc", chip.avatarAuthHeader)
    }

    @Test
    fun groupAndTeamMentionsUseIconsInsteadOfAvatars() {
        val group = mention("admins", MENTION_SOURCE_GROUPS).toChipModel("Admins", avatarSource, "alice", false)
        val team = mention("team/abc", MENTION_SOURCE_TEAMS).toChipModel("Team", avatarSource, "alice", false)
        assertEquals("user-group", group.type)
        assertNull(group.avatarUrl)
        assertEquals("circle", team.type)
        assertNull(team.avatarUrl)
    }
}
