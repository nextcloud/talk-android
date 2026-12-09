/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts

import com.nextcloud.talk.R
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import org.junit.Assert.assertEquals
import org.junit.Test

class ContactSectionsTest {

    @Test
    fun `people come first by initial, then groups, teams and email addresses`() {
        val sections = groupContacts(
            listOf(
                AutocompleteUserDto("leon@example.com", "leon@example.com", "emails"),
                AutocompleteUserDto("bob", "bob", "users"),
                AutocompleteUserDto("design", "Design", "circles"),
                AutocompleteUserDto("admin", "Admins", "groups"),
                AutocompleteUserDto("alice", "Alice", "users"),
                AutocompleteUserDto("anna", "anna", "users"),
                AutocompleteUserDto("bert", "Bert", "users")
            )
        )

        assertEquals(
            listOf(
                ContactSectionTitle.Initial("A"),
                ContactSectionTitle.Initial("B"),
                ContactSectionTitle.Source(R.string.nc_contacts_section_groups),
                ContactSectionTitle.Source(R.string.nc_contacts_section_teams),
                ContactSectionTitle.Source(R.string.nc_contacts_section_emails)
            ),
            sections.map { it.title }
        )
        assertEquals(listOf("alice", "anna"), sections[0].contacts.map { it.id })
        assertEquals(listOf("bert", "bob"), sections[1].contacts.map { it.id })
    }

    @Test
    fun `names not starting with a letter are grouped under a hash`() {
        val sections = groupContacts(
            listOf(
                AutocompleteUserDto("empty", "", "users"),
                AutocompleteUserDto("number", "42", "users"),
                AutocompleteUserDto("missing", null, "users")
            )
        )

        assertEquals(listOf(ContactSectionTitle.Initial("#")), sections.map { it.title })
        assertEquals(3, sections.single().contacts.size)
    }

    @Test
    fun `the pinned selection comes first, sorted by name`() {
        val sections = groupContacts(
            contacts = listOf(AutocompleteUserDto("alice", "Alice", "users")),
            pinnedSelection = listOf(
                AutocompleteUserDto("zoe", "Zoe", "users"),
                AutocompleteUserDto("admin", "Admins", "groups")
            )
        )

        assertEquals(
            listOf(ContactSectionTitle.Source(R.string.nc_contacts_section_selected), ContactSectionTitle.Initial("A")),
            sections.map { it.title }
        )
        assertEquals(listOf("admin", "zoe"), sections[0].contacts.map { it.id })
    }
}
