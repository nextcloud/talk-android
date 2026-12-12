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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.talk.R
import com.nextcloud.talk.contacts.components.CompactPickerBar
import com.nextcloud.talk.contacts.components.ConfirmSelectionBar
import com.nextcloud.talk.contacts.components.ConfirmSelectionButton
import com.nextcloud.talk.contacts.components.ContactsAppBar
import com.nextcloud.talk.contacts.components.ContactsAppBarListenerInput
import com.nextcloud.talk.contacts.components.ContactsAppBarState
import com.nextcloud.talk.contacts.components.ContactsList
import com.nextcloud.talk.contacts.components.ConversationCreationOptions
import com.nextcloud.talk.contacts.components.ParticipantSearchField
import com.nextcloud.talk.contacts.components.SelectedParticipantsChips
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import com.nextcloud.talk.utils.DisplayUtils

private const val COMPACT_HEIGHT_DP = 480

@OptIn(ExperimentalMaterial3Api::class)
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

    val isCompact = isAddParticipants && isCompactHeight()
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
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
            .displayCutoutPadding()
            .then(if (isCompact) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier),
        topBar = {
            if (isCompact) {
                CompactTopBar(contactsViewModel, searchQuery, selectedParticipants, scrollBehavior, onConfirmSelection)
            } else {
                ContactsTopBar(
                    contactsViewModel,
                    ContactsAppBarState(isAddParticipants, isSearchActive, searchQuery)
                )
            }
        },
        bottomBar = {
            if (isAddParticipants && !isCompact) {
                ConfirmSelectionBar(
                    change = contactsViewModel.selectionChange(selectedParticipants),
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
            modifier = Modifier.contentPadding(paddingValues, isCompact)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactTopBar(
    contactsViewModel: ContactsViewModel,
    searchQuery: String,
    selectedParticipants: List<AutocompleteUserDto>,
    scrollBehavior: TopAppBarScrollBehavior,
    onConfirmSelection: () -> Unit
) {
    CompactPickerBar(
        scrollBehavior = scrollBehavior,
        searchField = {
            ParticipantSearchField(
                initialQuery = searchQuery,
                onQueryChange = contactsViewModel::updateSearchQuery,
                takeInitialFocus = contactsViewModel::takeInitialSearchFocus,
                modifier = Modifier.padding(end = 8.dp)
            )
        },
        confirmButton = {
            ConfirmSelectionButton(
                change = contactsViewModel.selectionChange(selectedParticipants),
                enabled = contactsViewModel.hasSelectionChanged(selectedParticipants),
                onConfirm = onConfirmSelection,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
    )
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
 * Pads the content below the top bar. Without a bottom bar, as on short screens, it keeps clear of the keyboard and
 * the navigation bar itself.
 */
private fun Modifier.contentPadding(paddingValues: PaddingValues, isCompact: Boolean): Modifier =
    padding(top = paddingValues.calculateTopPadding()).then(
        if (isCompact) {
            Modifier.navigationBarsPadding().imePadding()
        } else {
            Modifier.padding(bottom = paddingValues.calculateBottomPadding())
        }
    )

/**
 * Whether the screen is too short for the search field, the selection and the confirm bar to stay in place above
 * the list, as on a phone in landscape.
 */
@Composable
private fun isCompactHeight(): Boolean {
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    return windowHeight < COMPACT_HEIGHT_DP.dp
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
    val errorMessage = stringResource(R.string.nc_common_error_sorry)
    LaunchedEffect(roomUiState) {
        if (roomUiState is ContactsViewModel.RoomUiState.Error) {
            try {
                snackbarHostState.showSnackbar(errorMessage)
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
    val isCompact = isAddParticipants && isCompactHeight()

    Column(Modifier.background(MaterialTheme.colorScheme.surface).then(modifier)) {
        if (isAddParticipants && !isCompact) {
            ParticipantSearchField(
                initialQuery = searchQuery,
                onQueryChange = contactsViewModel::updateSearchQuery,
                takeInitialFocus = contactsViewModel::takeInitialSearchFocus,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            SelectedParticipants(contactsViewModel, selectedParticipants, avatarUrl)
        } else if (!isAddParticipants) {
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
            },
            header = {
                if (isCompact) {
                    SelectedParticipants(contactsViewModel, selectedParticipants, avatarUrl)
                }
            }
        )
    }
}
