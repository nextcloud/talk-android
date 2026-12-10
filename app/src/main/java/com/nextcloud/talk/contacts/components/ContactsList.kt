/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Sowjanya Kota <sowjanya.kch@gmail.com>
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.R
import com.nextcloud.talk.contacts.ContactsViewModel.ContactsUiState
import com.nextcloud.talk.contacts.ParticipantKey
import com.nextcloud.talk.contacts.groupContacts
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto

/**
 * The search results. Results already shown stay visible while a new search runs, with a progress bar above them.
 */
@Suppress("LongParameterList")
@Composable
fun ContactsList(
    contactsUiState: ContactsUiState,
    isLoading: Boolean,
    selectedKeys: Set<ParticipantKey>?,
    avatarUrl: (String) -> String,
    onRetry: () -> Unit,
    onContactClick: (AutocompleteUserDto) -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {}
) {
    val showsList = contactsUiState is ContactsUiState.Success && contactsUiState.contacts.isNotEmpty()
    Column(modifier = modifier.fillMaxSize()) {
        if (!showsList) {
            header()
        }
        ContactsListBody(contactsUiState, isLoading, selectedKeys, avatarUrl, onRetry, onContactClick, header)
    }
}

@Suppress("LongParameterList")
@Composable
private fun ColumnScope.ContactsListBody(
    contactsUiState: ContactsUiState,
    isLoading: Boolean,
    selectedKeys: Set<ParticipantKey>?,
    avatarUrl: (String) -> String,
    onRetry: () -> Unit,
    onContactClick: (AutocompleteUserDto) -> Unit,
    header: @Composable () -> Unit
) {
    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        when (contactsUiState) {
            is ContactsUiState.None -> if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }

            is ContactsUiState.Success -> if (contactsUiState.contacts.isEmpty()) {
                if (!isLoading) {
                    CenteredMessage(stringResource(R.string.nc_no_search_results_headline))
                }
            } else {
                val sections = remember(contactsUiState) { groupContacts(contactsUiState.contacts) }
                ContactsItem(
                    sections = sections,
                    selectedKeys = selectedKeys,
                    avatarUrl = avatarUrl,
                    onContactClick = onContactClick,
                    header = header
                )
            }

            is ContactsUiState.Error -> CenteredMessage(stringResource(R.string.nc_common_error_sorry)) {
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.nc_retry))
                }
            }
        }
        if (isLoading && contactsUiState !is ContactsUiState.None) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun CenteredMessage(text: String, action: @Composable () -> Unit = {}) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        action()
    }
}
