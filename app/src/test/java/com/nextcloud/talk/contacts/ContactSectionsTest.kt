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
import java.util.Locale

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
    fun `accented names are sorted and grouped with their base letter`() {
        val sections = groupContacts(
            listOf(
                AutocompleteUserDto("zoe", "Zoe", "users"),
                AutocompleteUserDto("oezturk", "Öztürk", "users"),
                AutocompleteUserDto("oscar", "oscar", "users"),
                AutocompleteUserDto("emile", "Émile", "users"),
                AutocompleteUserDto("olaf", "Olaf", "users"),
                AutocompleteUserDto("eva", "Eva", "users")
            ),
            Locale.GERMAN
        )

        assertEquals(
            listOf("E", "O", "Z").map { ContactSectionTitle.Initial(it) },
            sections.map { it.title }
        )
        assertEquals(listOf("emile", "eva"), sections[0].contacts.map { it.id })
        assertEquals(listOf("olaf", "oscar", "oezturk"), sections[1].contacts.map { it.id })
    }
}
