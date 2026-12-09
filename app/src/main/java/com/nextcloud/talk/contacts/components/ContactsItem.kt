/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Sowjanya Kota <sowjanya.kch@gmail.com>
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.contacts.ContactSectionTitle
import com.nextcloud.talk.contacts.ParticipantKey
import com.nextcloud.talk.contacts.groupContacts
import com.nextcloud.talk.contacts.key
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto

/**
 * The contacts in sections. With [selectedKeys] set, rows show whether they are selected.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactsItem(
    contacts: List<AutocompleteUserDto>,
    selectedKeys: Set<ParticipantKey>?,
    avatarUrl: (String) -> String,
    onContactClick: (AutocompleteUserDto) -> Unit,
    modifier: Modifier = Modifier
) {
    val sections = remember(contacts) { groupContacts(contacts) }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        sections.forEach { section ->
            stickyHeader(key = "header/${section.key}") {
                Header(
                    when (val title = section.title) {
                        is ContactSectionTitle.Initial -> title.initial
                        is ContactSectionTitle.Source -> stringResource(title.title)
                    }
                )
            }
            items(section.contacts, key = { contact -> contact.key().toString() }) { contact ->
                ContactItemRow(
                    contact = contact,
                    avatarUrl = avatarUrl,
                    isSelected = selectedKeys?.let { contact.key() in it },
                    onClick = { onContactClick(contact) }
                )
            }
        }
    }
}
