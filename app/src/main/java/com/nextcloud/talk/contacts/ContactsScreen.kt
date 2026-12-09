/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Sowjanya Kota <sowjanya.kch@gmail.com>
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.talk.R
import com.nextcloud.talk.contacts.components.ConfirmSelectionBar
import com.nextcloud.talk.contacts.components.ContactsAppBar
import com.nextcloud.talk.contacts.components.ContactsAppBarListenerInput
import com.nextcloud.talk.contacts.components.ContactsAppBarState
import com.nextcloud.talk.contacts.components.ContactsList
import com.nextcloud.talk.contacts.components.ConversationCreationOptions
import com.nextcloud.talk.contacts.components.ParticipantSearchField
import com.nextcloud.talk.contacts.components.SelectedParticipantsChips
import com.nextcloud.talk.contacts.components.SelectedParticipantsSheet
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import com.nextcloud.talk.utils.DisplayUtils

@Composable
fun ContactsScreen(contactsViewModel: ContactsViewModel, onConfirmSelection: () -> Unit) {
    val searchQuery by contactsViewModel.searchQuery.collectAsStateWithLifecycle()
    val isSearchActive by contactsViewModel.isSearchActive.collectAsStateWithLifecycle()
    val isAddParticipants by contactsViewModel.isAddParticipantsView.collectAsStateWithLifecycle()
    val selectedParticipants by contactsViewModel.selectedParticipants.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val isDarkMode = DisplayUtils.isDarkModeOn(context)
    val avatarUrl: (String) -> String = remember(isDarkMode) {
        { id -> contactsViewModel.getImageUri(id, true, isDarkMode) }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    RoomErrorSnackbar(contactsViewModel, snackbarHostState)

    Scaffold(
        modifier = Modifier
            .statusBarsPadding()
            .displayCutoutPadding(),
        topBar = {
            ContactsAppBar(
                state = ContactsAppBarState(
                    isAddParticipants = isAddParticipants,
                    isSearchActive = isSearchActive,
                    searchQuery = searchQuery
                ),
                listenerInput = ContactsAppBarListenerInput(
                    onStartSearch = { contactsViewModel.setSearchActive(true) },
                    onSearchQueryChange = contactsViewModel::updateSearchQuery,
                    onCloseSearch = {
                        contactsViewModel.updateSearchQuery("")
                        contactsViewModel.setSearchActive(false)
                    }
                )
            )
        },
        bottomBar = {
            if (isAddParticipants) {
                ConfirmSelectionBar(
                    selectedCount = selectedParticipants.size,
                    enabled = contactsViewModel.hasSelectionChanged(selectedParticipants),
                    onConfirm = onConfirmSelection
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { paddingValues ->
        ContactsContent(
            contactsViewModel = contactsViewModel,
            searchQuery = searchQuery,
            selectedParticipants = selectedParticipants,
            avatarUrl = avatarUrl,
            modifier = Modifier.padding(
                top = paddingValues.calculateTopPadding(),
                bottom = paddingValues.calculateBottomPadding()
            )
        )
    }
}

/**
 * Tells about a failed attempt to open a one-to-one conversation.
 */
@Composable
private fun RoomErrorSnackbar(contactsViewModel: ContactsViewModel, snackbarHostState: SnackbarHostState) {
    val roomUiState by contactsViewModel.roomViewState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(roomUiState) {
        if (roomUiState is ContactsViewModel.RoomUiState.Error) {
            contactsViewModel.clearRoomState()
            snackbarHostState.showSnackbar(context.getString(R.string.nc_common_error_sorry))
        }
    }
}

@Composable
private fun SelectedParticipants(
    contactsViewModel: ContactsViewModel,
    selectedParticipants: List<AutocompleteUserDto>,
    avatarUrl: (String) -> String
) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    if (selectedParticipants.isNotEmpty()) {
        SelectedParticipantsChips(
            participants = selectedParticipants,
            avatarUrl = avatarUrl,
            onRemove = contactsViewModel::toggleSelection,
            onShowAll = { showAll = true },
            modifier = Modifier.padding(bottom = 8.dp)
        )
    }
    if (showAll) {
        SelectedParticipantsSheet(
            participants = selectedParticipants,
            avatarUrl = avatarUrl,
            onRemove = contactsViewModel::toggleSelection,
            onClearAll = contactsViewModel::clearSelection,
            onDismiss = { showAll = false }
        )
    }
}

@Composable
private fun ContactsContent(
    contactsViewModel: ContactsViewModel,
    searchQuery: String,
    selectedParticipants: List<AutocompleteUserDto>,
    avatarUrl: (String) -> String,
    modifier: Modifier = Modifier
) {
    val uiState by contactsViewModel.contactsViewState.collectAsStateWithLifecycle()
    val isLoading by contactsViewModel.isLoading.collectAsStateWithLifecycle()
    val isAddParticipants by contactsViewModel.isAddParticipantsView.collectAsStateWithLifecycle()

    Column(modifier.background(colorResource(id = R.color.bg_default))) {
        if (isAddParticipants) {
            ParticipantSearchField(
                query = searchQuery,
                onQueryChange = contactsViewModel::updateSearchQuery,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            SelectedParticipants(contactsViewModel, selectedParticipants, avatarUrl)
        } else {
            ConversationCreationOptions(contactsViewModel.currentUser.id!!)
        }

        ContactsList(
            contactsUiState = uiState,
            isLoading = isLoading,
            selectedKeys = if (isAddParticipants) {
                selectedParticipants.map { it.key() }.toSet()
            } else {
                null
            },
            avatarUrl = avatarUrl,
            onContactClick = { contact ->
                if (isAddParticipants) {
                    contactsViewModel.toggleSelection(contact)
                } else {
                    contactsViewModel.createRoom(
                        CompanionClass.ROOM_TYPE_ONE_ONE,
                        contact.source,
                        contact.id!!,
                        null
                    )
                }
            }
        )
    }
}
