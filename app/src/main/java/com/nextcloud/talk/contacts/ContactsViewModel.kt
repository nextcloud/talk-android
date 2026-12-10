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
import kotlinx.coroutines.flow.combine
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
    private var searchFocused = false
    private var searchJob: Job? = null
    private val retries = MutableStateFlow(0)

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
        config.restoredSelection?.let {
            _selectedParticipants.value = it.distinctBy { participant -> participant.key() }
        }
        searchJob = viewModelScope.launch {
            val debouncedQuery = _searchQuery.debounce { query ->
                if (query.isEmpty()) 0L else SEARCH_DEBOUNCE_MILLIS
            }
            combine(debouncedQuery, retries) { query, _ -> query }
                .collectLatest { query -> loadContacts(query) }
        }
    }

    /**
     * Searches again for the current query, as after a failed search.
     */
    fun retrySearch() {
        retries.update { it + 1 }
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

    fun hasSelectionChanged(selected: List<AutocompleteUserDto>): Boolean =
        selected.map { it.key() }.toSet() != initialSelection

    /**
     * How [selected] differs from the selection the picker was opened with.
     */
    fun selectionChange(selected: List<AutocompleteUserDto>): SelectionChange {
        val selectedKeys = selected.map { it.key() }.toSet()
        return SelectionChange(
            added = (selectedKeys - initialSelection).size,
            removed = (initialSelection - selectedKeys).size
        )
    }

    /**
     * Whether the search field should take the focus, which it does only the first time the picker is shown.
     */
    fun takeInitialSearchFocus(): Boolean {
        val isFirst = !searchFocused
        searchFocused = true
        return isFirst
    }

    /**
     * The participants to hand back to the caller: the hidden existing participants followed by the selection.
     */
    fun participantsResult(): List<AutocompleteUserDto> = existingParticipants + _selectedParticipants.value

    @Suppress("Detekt.TooGenericExceptionCaught")
    private suspend fun loadContacts(query: String) {
        _isLoading.value = true
        try {
            val contacts = repository.getContacts(currentUser, query, shareTypes).ocs?.data.orEmpty()
            val existingKeys = existingParticipants.map { it.key() }.toSet()
            _contactsViewState.value = ContactsUiState.Success(
                contacts.filterNot { it.key() in existingKeys }.distinctBy { it.key() }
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

    /**
     * How many participants were added to and removed from the selection the picker was opened with.
     */
    data class SelectionChange(val added: Int, val removed: Int)

    data class ContactsConfig(
        val isAddParticipants: Boolean,
        val onlyLocal: Boolean = false,
        val participants: List<AutocompleteUserDto> = emptyList(),
        val hideParticipants: Boolean = false,
        val restoredSelection: List<AutocompleteUserDto>? = null
    )

    sealed class ContactsUiState {
        data object None : ContactsUiState()
        data class Success(val contacts: List<AutocompleteUserDto>) : ContactsUiState()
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
