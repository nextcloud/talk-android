/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Sowjanya Kota <sowjanya.kch@gmail.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.logger.Logger
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import com.nextcloud.talk.models.json.conversations.ConversationDto
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Suppress("TooManyFunctions")
class ContactsViewModel @AssistedInject constructor(
    private val repository: ContactsRepository,
    private val logger: Logger,
    @Assisted val currentUser: User
) : ViewModel() {

    private val _contactsViewState = MutableStateFlow<ContactsUiState>(ContactsUiState.None)
    val contactsViewState: StateFlow<ContactsUiState> = _contactsViewState.asStateFlow()
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    private val _roomViewState = MutableStateFlow<RoomUiState>(RoomUiState.None)
    val roomViewState: StateFlow<RoomUiState> = _roomViewState
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _isSearchActive = MutableStateFlow(false)
    val isSearchActive: StateFlow<Boolean> = _isSearchActive.asStateFlow()
    private val _isAddParticipantsView = MutableStateFlow(false)
    val isAddParticipantsView: StateFlow<Boolean> = _isAddParticipantsView.asStateFlow()
    private val _selectedParticipants = MutableStateFlow<List<AutocompleteUserDto>>(emptyList())
    val selectedParticipants: StateFlow<List<AutocompleteUserDto>> = _selectedParticipants.asStateFlow()

    private var shareTypes: List<String> = listOf(ShareType.User.shareType)
    private var existingParticipants: List<AutocompleteUserDto> = emptyList()
    private var initialSelection: Set<ParticipantKey> = emptySet()
    private var searchJob: Job? = null

    @AssistedFactory
    interface Factory {
        fun build(user: User): ContactsViewModel
    }

    /**
     * Configures the screen and starts searching. Later calls are ignored, so the selection survives a recreated
     * activity.
     */
    @OptIn(FlowPreview::class)
    fun start(config: ContactsConfig) {
        if (searchJob != null) {
            return
        }
        _isAddParticipantsView.value = config.isAddParticipants
        if (config.isAddParticipants) {
            shareTypes = buildList {
                add(ShareType.User.shareType)
                add(ShareType.Group.shareType)
                add(ShareType.Circle.shareType)
                if (!config.onlyLocal) {
                    add(ShareType.Email.shareType)
                }
            }
        }
        val distinctParticipants = config.participants.distinctBy { it.key() }
        if (config.hideParticipants) {
            existingParticipants = distinctParticipants
        } else {
            _selectedParticipants.value = distinctParticipants
            initialSelection = distinctParticipants.map { it.key() }.toSet()
        }
        searchJob = viewModelScope.launch {
            _searchQuery
                .debounce { query -> if (query.isEmpty()) 0L else SEARCH_DEBOUNCE_MILLIS }
                .collectLatest { query -> loadContacts(query) }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSearchActive(searchState: Boolean) {
        _isSearchActive.value = searchState
    }

    fun toggleSelection(contact: AutocompleteUserDto) {
        val key = contact.key()
        _selectedParticipants.update { selected ->
            if (selected.any { it.key() == key }) {
                selected.filterNot { it.key() == key }
            } else {
                selected + contact
            }
        }
    }

    fun clearSelection() {
        _selectedParticipants.value = emptyList()
    }

    fun hasSelectionChanged(selected: List<AutocompleteUserDto>): Boolean =
        selected.map { it.key() }.toSet() != initialSelection

    /**
     * The participants to hand back to the caller: the hidden existing participants followed by the selection.
     */
    fun participantsResult(): List<AutocompleteUserDto> = existingParticipants + _selectedParticipants.value

    @Suppress("Detekt.TooGenericExceptionCaught")
    private suspend fun loadContacts(query: String) {
        _isLoading.value = true
        try {
            val contacts = repository.getContacts(currentUser, query, shareTypes).ocs?.data.orEmpty()
            val pinnedSelection = if (query.isEmpty() && _isAddParticipantsView.value) {
                _selectedParticipants.value
            } else {
                emptyList()
            }
            val hiddenKeys = (existingParticipants + pinnedSelection).map { it.key() }.toSet()
            _contactsViewState.value = ContactsUiState.Success(
                contacts = contacts.filterNot { it.key() in hiddenKeys }.distinctBy { it.key() },
                pinnedSelection = pinnedSelection
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            logger.e(TAG, "Failed to fetch contacts for search", exception)
            _contactsViewState.value = ContactsUiState.Error(exception.message.orEmpty())
        } finally {
            _isLoading.value = false
        }
    }

    /**
     * Resets [roomViewState] once its result was handled, so a recreated screen doesn't handle it again.
     */
    fun clearRoomState() {
        _roomViewState.value = RoomUiState.None
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun createRoom(roomType: String, sourceType: String?, userId: String, conversationName: String?) {
        val user = currentUser
        viewModelScope.launch {
            try {
                val room = repository.createRoom(
                    user,
                    roomType,
                    sourceType,
                    userId,
                    conversationName
                )

                val conversation: ConversationDto? = room.ocs?.data
                _roomViewState.value = RoomUiState.Success(user.id!!, conversation)
            } catch (exception: Exception) {
                logger.e(TAG, "Failed to create room", exception)
                _roomViewState.value = RoomUiState.Error(exception.message ?: "")
            }
        }
    }

    fun getImageUri(avatarId: String, requestBigSize: Boolean, isDarkMode: Boolean): String =
        repository.getImageUri(
            currentUser,
            avatarId,
            requestBigSize,
            isDarkMode
        )

    data class ContactsConfig(
        val isAddParticipants: Boolean,
        val onlyLocal: Boolean = false,
        val participants: List<AutocompleteUserDto> = emptyList(),
        val hideParticipants: Boolean = false
    )

    sealed class ContactsUiState {
        data object None : ContactsUiState()

        /**
         * [pinnedSelection] is the selection at the time of a search without query. It is listed separately, and its
         * rows stay when they are deselected.
         */
        data class Success(
            val contacts: List<AutocompleteUserDto>,
            val pinnedSelection: List<AutocompleteUserDto> = emptyList()
        ) : ContactsUiState()
        data class Error(val message: String) : ContactsUiState()
    }

    sealed class RoomUiState {
        data object None : RoomUiState()
        data class Success(val userId: Long, val conversation: ConversationDto?) : RoomUiState()
        data class Error(val message: String) : RoomUiState()
    }

    companion object {
        private val TAG = ContactsViewModel::class.java.simpleName
        const val SEARCH_DEBOUNCE_MILLIS = 300L
    }
}
