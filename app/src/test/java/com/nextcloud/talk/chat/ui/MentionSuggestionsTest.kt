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

    private val labels = MentionSublineLabels(everyone = "Everyone", group = "Group", team = "Team", guest = "Guest")

    @Test
    fun userWithStatusShowsStatusMessage() {
        val user = MentionDto("admin", "admin", "Admin", "users", "dnd", "\uD83C\uDF34", "On vacation", null)
        assertEquals("On vacation", mentionSubline(user, labels))
    }

    @Test
    fun userWithoutStatusMessageHasNoSubline() {
        assertNull(mentionSubline(MentionDto("admin", "admin", "Admin", "users", "online", null, null, null), labels))
        assertNull(mentionSubline(mention("admin", "users"), labels))
    }

    @Test
    fun otherSourcesShowWhatTheyAre() {
        assertEquals("Team", mentionSubline(mention("team/RFu2UR8oOhEaI6OKUlQ", MENTION_SOURCE_TEAMS), labels))
        assertEquals("Group", mentionSubline(mention("admins", MENTION_SOURCE_GROUPS), labels))
        assertEquals("Guest", mentionSubline(mention("guest/abc", MENTION_SOURCE_GUESTS), labels))
        assertEquals("Everyone", mentionSubline(mention("all", MENTION_SOURCE_CALLS), labels))
        assertNull(mentionSubline(mention("alice@other.example.com", MENTION_SOURCE_FEDERATION), labels))
    }

    @Test
    fun detailsAreShownForEveryoneAndEmailGuests() {
        val email = mention("email/abc", MENTION_SOURCE_EMAILS).apply { details = "jane@example.com" }
        val everyone = mention("all", MENTION_SOURCE_CALLS).apply { details = "All 5 participants" }
        assertEquals("jane@example.com", mentionSubline(email, labels))
        assertEquals("All 5 participants", mentionSubline(everyone, labels))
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
    fun everyoneMentionShowsConversationAvatarWithCredentials() {
        val chip = mention("all", MENTION_SOURCE_CALLS).toChipModel("Team chat", avatarSource, "alice", false)
        assertEquals("call", chip.type)
        assertTrue(chip.avatarUrl!!.contains("/room/room1/avatar"))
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
