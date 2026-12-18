/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Álvaro Brey <alvaro@alvarobrey.com>
 * SPDX-FileCopyrightText: 2022 Tim Krüger <t@timkrueger.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.shareditems.viewmodels

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.talk.conversationlist.data.OfflineConversationsRepository
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.shareditems.model.SharedItem
import com.nextcloud.talk.shareditems.model.SharedItemType
import com.nextcloud.talk.shareditems.model.SharedItems
import com.nextcloud.talk.shareditems.model.SharedPinnedItem
import com.nextcloud.talk.shareditems.repositories.SharedItemsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Suppress("TooManyFunctions")
class SharedItemsViewModel @Inject constructor(
    private val repository: SharedItemsRepository,
    private val conversationsRepository: OfflineConversationsRepository
) : ViewModel() {

    private lateinit var user: User
    private lateinit var repositoryParameters: SharedItemsRepository.Parameters

    /** Ids of the pinned messages being unpinned. */
    private val unpinningIds = mutableSetOf<String>()

    private var typesJob: Job? = null
    private var itemsJob: Job? = null

    sealed interface ViewState
    object InitialState : ViewState
    object TypesErrorState : ViewState
    object NoSharedItemsState : ViewState
    open class TypesLoadedState(val types: Set<SharedItemType>, val selectedType: SharedItemType) : ViewState
    class LoadingItemsState(types: Set<SharedItemType>, selectedType: SharedItemType) :
        TypesLoadedState(types, selectedType)

    class ItemsErrorState(types: Set<SharedItemType>, selectedType: SharedItemType) :
        TypesLoadedState(types, selectedType)

    enum class NextPageState { IDLE, LOADING, FAILED }

    /**
     * [nextPageState] tells whether the page following [items] is being loaded or failed to load.
     */
    class LoadedState(
        types: Set<SharedItemType>,
        selectedType: SharedItemType,
        val items: SharedItems,
        val nextPageState: NextPageState = NextPageState.IDLE
    ) : TypesLoadedState(types, selectedType)

    private val _viewState = MutableStateFlow<ViewState>(InitialState)
    val viewState: StateFlow<ViewState> = _viewState.asStateFlow()

    private val _loadedItems = MutableStateFlow<Map<SharedItemType, SharedItems>>(emptyMap())

    /** The items loaded so far per type. A type selected again shows them instead of loading them again. */
    val loadedItems: StateFlow<Map<SharedItemType, SharedItems>> = _loadedItems.asStateFlow()

    sealed interface Event {
        data object UnpinFailed : Event
    }

    private val _events = Channel<Event>(Channel.BUFFERED)

    /** One-off events to show to the user, kept until they are collected. */
    val events: Flow<Event> = _events.receiveAsFlow()

    /**
     * Starts loading the shared items. Requests that are running or have finished are kept, so a recreated activity
     * keeps the loaded pages and the selected type. Failed requests are repeated by [retry].
     */
    fun initialize(user: User, roomToken: String) {
        this.user = user
        repositoryParameters = SharedItemsRepository.Parameters(
            // The login name, as it authenticates the requests. The user id can differ from it.
            user.username!!,
            user.token!!,
            user.baseUrl!!,
            roomToken
        )
        if (_viewState.value == InitialState && typesJob?.isActive != true) {
            loadAvailableTypes()
        }
    }

    /**
     * Repeats the request that failed: the available types, the first page of the selected type or the next page.
     */
    fun retry() {
        when (val state = _viewState.value) {
            TypesErrorState -> {
                _viewState.value = InitialState
                loadAvailableTypes()
            }
            is ItemsErrorState -> loadFirstPage(state.types, state.selectedType)
            is LoadedState -> if (state.nextPageState == NextPageState.FAILED) requestNextPage(state)
            else -> Unit
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun loadAvailableTypes() {
        typesJob = viewModelScope.launch {
            val types = try {
                repository.availableTypes(repositoryParameters)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "An error occurred when loading available types", e)
                _viewState.value = TypesErrorState
                return@launch
            }

            if (types.isEmpty()) {
                _viewState.value = NoSharedItemsState
            } else {
                loadFirstPage(types, chooseInitialType(types))
            }
        }
    }

    private fun chooseInitialType(newTypes: Set<SharedItemType>): SharedItemType =
        when {
            newTypes.contains(SharedItemType.MEDIA) -> SharedItemType.MEDIA
            else -> newTypes.toList().first()
        }

    /** Shows the items of [type], loading its first page unless its items were loaded before. */
    fun selectType(type: SharedItemType) {
        val state = _viewState.value as? TypesLoadedState ?: return
        if (type != state.selectedType) {
            showType(state.types, type)
        }
    }

    private fun showType(types: Set<SharedItemType>, type: SharedItemType) {
        val items = _loadedItems.value[type]
        if (items != null) {
            itemsJob?.cancel()
            _viewState.value = LoadedState(types, type, items)
        } else {
            loadFirstPage(types, type)
        }
    }

    private fun loadFirstPage(types: Set<SharedItemType>, type: SharedItemType) {
        itemsJob?.cancel()
        _viewState.value = LoadingItemsState(types, type)
        itemsJob = viewModelScope.launch {
            val firstPage = loadItems(type, null)
            if (firstPage != null) {
                onFirstPageLoaded(type, firstPage)
            } else {
                onFirstPageFailed(type)
            }
        }
    }

    /** Shows [state] and keeps its items for when its type is selected again. */
    private fun showLoaded(state: LoadedState) {
        _loadedItems.update { it + (state.selectedType to state.items) }
        _viewState.value = state
    }

    /**
     * Whether [loadNextItems] would request a page: more items exist, and no request is running or has failed.
     */
    fun canLoadNextItems(): Boolean {
        val state = _viewState.value as? LoadedState ?: return false
        return state.items.moreItemsExisting &&
            state.items.lastSeenId != null &&
            state.nextPageState == NextPageState.IDLE
    }

    /**
     * Requests the page following the currently loaded items, if [canLoadNextItems]. After a failure, the next
     * page is only requested again by [retry].
     */
    fun loadNextItems() {
        val state = _viewState.value as? LoadedState ?: return
        if (canLoadNextItems()) {
            requestNextPage(state)
        }
    }

    private fun requestNextPage(state: LoadedState) {
        val cursor = state.items.lastSeenId ?: return
        setNextPageState(NextPageState.LOADING)
        itemsJob = viewModelScope.launch {
            val nextPage = loadItems(state.selectedType, cursor)
            if (nextPage != null) {
                onNextPageLoaded(state.selectedType, cursor, nextPage)
            } else {
                setNextPageState(NextPageState.FAILED)
            }
        }
    }

    private fun setNextPageState(nextPageState: NextPageState) {
        val state = _viewState.value as? LoadedState ?: return
        if (state.nextPageState != nextPageState) {
            showLoaded(LoadedState(state.types, state.selectedType, state.items, nextPageState))
        }
    }

    /**
     * Loads the page after [cursor]. Pages without any displayable item are skipped while the server reports more,
     * as an unchanged list would not trigger another load from the UI.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun loadItems(type: SharedItemType, cursor: Int?): SharedItems? {
        var pageCursor = cursor
        while (true) {
            val page = try {
                repository.media(repositoryParameters, type, pageCursor)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "An error occurred when loading shared items", e)
                return null
            }
            val nextCursor = page.lastSeenId
            if (page.items.isNotEmpty() || !page.moreItemsExisting || nextCursor == null || nextCursor == pageCursor) {
                return page
            }
            pageCursor = nextCursor
        }
    }

    /**
     * Unpins [item] for everyone and removes it once the server confirmed it. A failure is reported by
     * [Event.UnpinFailed].
     */
    @Suppress("TooGenericExceptionCaught")
    fun unpinMessage(item: SharedPinnedItem) {
        if (!unpinningIds.add(item.id)) return
        viewModelScope.launch {
            try {
                repository.unpinMessage(repositoryParameters, item.id)
                removeItem(item, SharedItemType.PINNED)
                // Updates the stored conversation, so the chat no longer shows the message as pinned.
                conversationsRepository.getRoom(user, repositoryParameters.roomToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "An error occurred when unpinning a message", e)
                _events.send(Event.UnpinFailed)
            } finally {
                unpinningIds.remove(item.id)
            }
        }
    }

    /**
     * Removes [item] from the loaded items of its [type]. Without items left, the type is no longer offered while it
     * is shown.
     */
    private fun removeItem(item: SharedItem, type: SharedItemType) {
        val items = _loadedItems.value[type] ?: return
        if (item !in items.items) return
        val remaining = SharedItems(items.items - item, items.type, items.lastSeenId, items.moreItemsExisting)
        val state = _viewState.value as? LoadedState
        if (state == null || state.selectedType != type) {
            _loadedItems.update { it + (type to remaining) }
        } else if (remaining.items.isEmpty() && !remaining.moreItemsExisting) {
            _loadedItems.update { it - type }
            val types = state.types - type
            if (types.isEmpty()) {
                _viewState.value = NoSharedItemsState
            } else {
                showType(types, chooseInitialType(types))
            }
        } else {
            showLoaded(LoadedState(state.types, type, remaining, state.nextPageState))
        }
    }

    private fun onFirstPageLoaded(type: SharedItemType, firstPage: SharedItems) {
        val state = _viewState.value
        if (state is LoadingItemsState && state.selectedType == type) {
            showLoaded(LoadedState(state.types, type, firstPage))
        }
    }

    private fun onFirstPageFailed(type: SharedItemType) {
        val state = _viewState.value
        if (state is LoadingItemsState && state.selectedType == type) {
            _viewState.value = ItemsErrorState(state.types, type)
        }
    }

    private fun onNextPageLoaded(type: SharedItemType, cursor: Int, nextPage: SharedItems) {
        val state = _viewState.value
        // Only append to the list the page was requested for, so a page can never be added twice
        // or end up in the list of another type.
        if (state is LoadedState && state.selectedType == type && state.items.lastSeenId == cursor) {
            showLoaded(
                LoadedState(
                    state.types,
                    type,
                    SharedItems(
                        // the lists are keyed by message, so a message the pages share is shown once
                        (state.items.items + nextPage.items).distinctBy { it.messageId },
                        state.items.type,
                        nextPage.lastSeenId,
                        nextPage.moreItemsExisting
                    )
                )
            )
        }
    }

    companion object {
        private val TAG = SharedItemsViewModel::class.simpleName
    }
}
