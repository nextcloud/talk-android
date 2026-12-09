/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts

import androidx.annotation.StringRes
import com.nextcloud.talk.R
import com.nextcloud.talk.conversationcreation.ParticipantSource
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto

/**
 * Identifies a participant independent of its display name, as one search result and a participant handed in by the
 * caller can carry different labels.
 */
data class ParticipantKey(val source: String, val id: String?)

fun AutocompleteUserDto.key(): ParticipantKey = ParticipantKey(source ?: ParticipantSource.USERS, id)

sealed interface ContactSectionTitle {
    data class Initial(val initial: String) : ContactSectionTitle
    data class Source(@StringRes val title: Int) : ContactSectionTitle
}

data class ContactSection(val key: String, val title: ContactSectionTitle, val contacts: List<AutocompleteUserDto>)

private val sourceSections = listOf(
    ParticipantSource.GROUPS to R.string.nc_contacts_section_groups,
    ParticipantSource.CIRCLES to R.string.nc_contacts_section_teams,
    ParticipantSource.EMAILS to R.string.nc_contacts_section_emails
)

private const val OTHER_INITIAL = "#"
private const val SELECTED_SECTION_KEY = "selected"

/**
 * Sorts [contacts] by name into sections: the [pinnedSelection] if any, people grouped by their initial, followed by
 * groups, teams and email addresses.
 */
fun groupContacts(
    contacts: List<AutocompleteUserDto>,
    pinnedSelection: List<AutocompleteUserDto> = emptyList()
): List<ContactSection> {
    val byName = contacts.sortedByLabel()
    val sourceKeys = sourceSections.map { it.first }.toSet()
    val people = byName
        .filterNot { it.source in sourceKeys }
        .groupBy { initialOf(it.label) }
        .map { (initial, members) -> ContactSection(initial, ContactSectionTitle.Initial(initial), members) }
    val others = sourceSections.mapNotNull { (source, title) ->
        byName.filter { it.source == source }
            .takeIf { it.isNotEmpty() }
            ?.let { ContactSection(source, ContactSectionTitle.Source(title), it) }
    }
    val selected = pinnedSelection.takeIf { it.isNotEmpty() }?.let {
        ContactSection(
            key = SELECTED_SECTION_KEY,
            title = ContactSectionTitle.Source(R.string.nc_contacts_section_selected),
            contacts = it.sortedByLabel()
        )
    }
    return listOfNotNull(selected) + people + others
}

fun List<AutocompleteUserDto>.sortedByLabel(): List<AutocompleteUserDto> =
    sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label.orEmpty() })

private fun initialOf(label: String?): String =
    label?.firstOrNull()?.takeIf { it.isLetter() }?.uppercase() ?: OTHER_INITIAL
