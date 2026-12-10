/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Sowjanya Kota <sowjanya.kch@gmail.com>
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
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
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import com.nextcloud.talk.utils.DisplayUtils

@Composable
fun ContactsScreen(
    contactsViewModel: ContactsViewModel,
    onConfirmSelection: () -> Unit,
    onDiscardSelection: () -> Unit
) {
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
    UnsavedSelectionDialog(
        enabled = isAddParticipants && contactsViewModel.hasSelectionChanged(selectedParticipants),
        onSave = onConfirmSelection,
        onDiscard = onDiscardSelection
    )

    Scaffold(
        modifier = Modifier
            .statusBarsPadding()
            .displayCutoutPadding(),
        topBar = {
            ContactsTopBar(
                contactsViewModel,
                ContactsAppBarState(isAddParticipants, isSearchActive, searchQuery)
            )
        },
        bottomBar = {
            if (isAddParticipants) {
                ConfirmSelectionBar(
                    addedCount = contactsViewModel.addedCount(selectedParticipants),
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

@Composable
private fun ContactsTopBar(contactsViewModel: ContactsViewModel, state: ContactsAppBarState) {
    ContactsAppBar(
        state = state,
        listenerInput = ContactsAppBarListenerInput(
            onStartSearch = { contactsViewModel.setSearchActive(true) },
            onSearchQueryChange = contactsViewModel::updateSearchQuery,
            onCloseSearch = {
                contactsViewModel.updateSearchQuery("")
                contactsViewModel.setSearchActive(false)
            }
        )
    )
}

/**
 * Asks on navigating back whether to save or discard the changed selection. Dismissing the dialog stays on the screen.
 */
@Composable
private fun UnsavedSelectionDialog(enabled: Boolean, onSave: () -> Unit, onDiscard: () -> Unit) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = enabled) { showDialog = true }
    if (showDialog) {
        AlertDialog(
            containerColor = colorResource(id = R.color.dialog_background),
            onDismissRequest = { showDialog = false },
            title = { Text(text = stringResource(R.string.nc_save_participant_changes_title)) },
            text = { Text(text = stringResource(R.string.nc_save_participant_changes_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showDialog = false
                    onSave()
                }) {
                    Text(text = stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDialog = false
                    onDiscard()
                }) {
                    Text(text = stringResource(R.string.nc_discard))
                }
            }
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
            try {
                snackbarHostState.showSnackbar(context.getString(R.string.nc_common_error_sorry))
            } finally {
                contactsViewModel.clearRoomState()
            }
        }
    }
}

@Composable
private fun SelectedParticipants(
    contactsViewModel: ContactsViewModel,
    selectedParticipants: List<AutocompleteUserDto>,
    avatarUrl: (String) -> String
) {
    if (selectedParticipants.isNotEmpty()) {
        SelectedParticipantsChips(
            participants = selectedParticipants,
            avatarUrl = avatarUrl,
            onRemove = contactsViewModel::toggleSelection,
            modifier = Modifier.padding(bottom = 8.dp)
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
                initialQuery = searchQuery,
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
            onRetry = contactsViewModel::retrySearch,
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
