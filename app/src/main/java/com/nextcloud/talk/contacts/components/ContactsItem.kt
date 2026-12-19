/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Sowjanya Kota <sowjanya.kch@gmail.com>
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.contacts.ContactSection
import com.nextcloud.talk.contacts.ContactSectionTitle
import com.nextcloud.talk.contacts.ParticipantKey
import com.nextcloud.talk.contacts.key
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto

private const val LIST_HEADER_KEY = "list-header"

/**
 * The contacts by section, a new list of sections shown from its top. With [selectedKeys] set, rows show whether
 * they are selected.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactsItem(
    sections: List<ContactSection>,
    selectedKeys: Set<ParticipantKey>?,
    avatarUrl: (String) -> String,
    onContactClick: (AutocompleteUserDto) -> Unit,
    header: @Composable () -> Unit
) {
    val listState = rememberSaveable(sections, saver = LazyListState.Saver) { LazyListState() }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item(key = LIST_HEADER_KEY) {
            // Never empty, so the list stays at its top when the header grows from nothing.
            Box(Modifier.heightIn(min = 1.dp)) { header() }
        }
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
