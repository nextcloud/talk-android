/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.shareditems.viewmodels

import com.nextcloud.talk.conversationlist.data.OfflineConversationsRepository
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.shareditems.model.SharedItem
import com.nextcloud.talk.shareditems.model.SharedItemType
import com.nextcloud.talk.shareditems.model.SharedItems
import com.nextcloud.talk.shareditems.model.SharedOtherItem
import com.nextcloud.talk.shareditems.model.SharedPinnedItem
import com.nextcloud.talk.shareditems.repositories.SharedItemsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyBlocking
import org.mockito.kotlin.wheneverBlocking

@Suppress("TooManyFunctions")
class SharedItemsViewModelTest {

    private val repository: SharedItemsRepository = mock()
    private val conversationsRepository: OfflineConversationsRepository = mock()
    private lateinit var viewModel: SharedItemsViewModel

    private val user = User(username = "user", token = "token", baseUrl = "https://example.com")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        wheneverBlocking { repository.availableTypes(any()) }
            .thenReturn(setOf(SharedItemType.FILE, SharedItemType.POLL))
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), isNull()) }
            .thenReturn(page(SharedItemType.FILE, 1..3, lastSeenId = 1))
        viewModel = SharedItemsViewModel(repository, conversationsRepository)
        viewModel.initialize(user, "roomToken")
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `next page is requested only once while a request is running`() {
        val nextPage = CompletableDeferred<SharedItems>()
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), eq(1)) }
            .doSuspendableAnswer { nextPage.await() }

        viewModel.loadNextItems()
        viewModel.loadNextItems()
        nextPage.complete(page(SharedItemType.FILE, 4..6, lastSeenId = 4))

        verifyBlocking(repository, times(1)) { media(any(), eq(SharedItemType.FILE), eq(1)) }
        assertEquals(listOf("3", "2", "1", "6", "5", "4"), loadedItemIds())
    }

    @Test
    fun `message on two pages is shown once`() {
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), eq(1)) }
            .thenReturn(page(SharedItemType.FILE, 1..2, lastSeenId = 0, moreItemsExisting = false))

        viewModel.loadNextItems()

        assertEquals(listOf("3", "2", "1"), loadedItemIds())
    }

    @Test
    fun `page of a previously selected type is discarded`() {
        val nextPage = CompletableDeferred<SharedItems>()
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), eq(1)) }
            .doSuspendableAnswer { nextPage.await() }
        wheneverBlocking { repository.media(any(), eq(SharedItemType.POLL), isNull()) }
            .thenReturn(page(SharedItemType.POLL, 10..11, lastSeenId = 10))

        viewModel.loadNextItems()
        viewModel.selectType(SharedItemType.POLL)
        nextPage.complete(page(SharedItemType.FILE, 4..6, lastSeenId = 4))

        val state = viewModel.viewState.value as SharedItemsViewModel.LoadedState
        assertEquals(SharedItemType.POLL, state.selectedType)
        assertEquals(listOf("11", "10"), loadedItemIds())
    }

    @Test
    fun `unpinned message is not shown again after loading the next page`() {
        val viewModel = pinnedViewModel(pinnedPage(1..3, lastSeenId = 1, moreItemsExisting = true))
        wheneverBlocking { repository.media(any(), eq(SharedItemType.PINNED), eq(1)) }
            .thenReturn(pinnedPage(4..4, lastSeenId = 4, moreItemsExisting = false))

        viewModel.unpinMessage(pinnedItem(3))
        viewModel.loadNextItems()

        verifyBlocking(repository) { unpinMessage(any(), eq("3")) }
        assertEquals(listOf("2", "1", "4"), loadedItemIds(viewModel))
        assertFalse((viewModel.viewState.value as SharedItemsViewModel.LoadedState).items.moreItemsExisting)
    }

    @Test
    fun `unpinning refreshes the conversation`() {
        val viewModel = pinnedViewModel(pinnedPage(1..2, lastSeenId = 1, moreItemsExisting = false))

        viewModel.unpinMessage(pinnedItem(2))

        verify(conversationsRepository).getRoom(user, "roomToken")
    }

    @Test
    fun `failed unpinning keeps the message and is reported`() =
        runTest {
            val viewModel = pinnedViewModel(pinnedPage(1..2, lastSeenId = 1, moreItemsExisting = false))
            wheneverBlocking { repository.unpinMessage(any(), any()) }.thenThrow(RuntimeException("failed"))

            viewModel.unpinMessage(pinnedItem(2))

            assertEquals(listOf("2", "1"), loadedItemIds(viewModel))
            assertEquals(SharedItemsViewModel.Event.UnpinFailed, viewModel.events.first())
            verify(conversationsRepository, never()).getRoom(any(), any())
        }

    @Test
    fun `message is unpinned only once while the request is running`() {
        val viewModel = pinnedViewModel(pinnedPage(1..2, lastSeenId = 1, moreItemsExisting = false))
        val response = CompletableDeferred<Unit>()
        wheneverBlocking { repository.unpinMessage(any(), any()) }.doSuspendableAnswer { response.await() }

        viewModel.unpinMessage(pinnedItem(2))
        viewModel.unpinMessage(pinnedItem(2))
        response.complete(Unit)

        verifyBlocking(repository, times(1)) { unpinMessage(any(), eq("2")) }
    }

    @Test
    fun `unpinning that finishes after switching the type leaves the other type alone`() {
        val viewModel = pinnedViewModel(pinnedPage(1..1, lastSeenId = 1, moreItemsExisting = false))
        val response = CompletableDeferred<Unit>()
        wheneverBlocking { repository.unpinMessage(any(), any()) }.doSuspendableAnswer { response.await() }
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), isNull()) }
            .thenReturn(page(SharedItemType.FILE, 1..0, lastSeenId = 1, moreItemsExisting = false))

        viewModel.unpinMessage(pinnedItem(1))
        viewModel.selectType(SharedItemType.FILE)
        response.complete(Unit)

        val state = viewModel.viewState.value as SharedItemsViewModel.LoadedState
        assertEquals(setOf(SharedItemType.FILE, SharedItemType.PINNED), state.types)
        assertEquals(SharedItemType.FILE, state.selectedType)
    }

    @Test
    fun `type selected again shows its loaded items without loading them again`() {
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), eq(1)) }
            .thenReturn(page(SharedItemType.FILE, 4..6, lastSeenId = 4))
        wheneverBlocking { repository.media(any(), eq(SharedItemType.POLL), isNull()) }
            .thenReturn(page(SharedItemType.POLL, 10..11, lastSeenId = 10))
        viewModel.loadNextItems()

        viewModel.selectType(SharedItemType.POLL)
        viewModel.selectType(SharedItemType.FILE)
        viewModel.selectType(SharedItemType.POLL)

        verifyBlocking(repository, times(1)) { media(any(), eq(SharedItemType.FILE), isNull()) }
        verifyBlocking(repository, times(1)) { media(any(), eq(SharedItemType.POLL), isNull()) }
        assertEquals(listOf("11", "10"), loadedItemIds())
        val fileItems = viewModel.loadedItems.value.getValue(SharedItemType.FILE).items
        assertEquals(listOf("3", "2", "1", "6", "5", "4"), fileItems.map(SharedItem::id))
    }

    @Test
    fun `message unpinned after switching the type is not shown when switching back`() {
        val viewModel = pinnedViewModel(pinnedPage(1..2, lastSeenId = 1, moreItemsExisting = false))
        val response = CompletableDeferred<Unit>()
        wheneverBlocking { repository.unpinMessage(any(), any()) }.doSuspendableAnswer { response.await() }

        viewModel.unpinMessage(pinnedItem(2))
        viewModel.selectType(SharedItemType.FILE)
        response.complete(Unit)
        viewModel.selectType(SharedItemType.PINNED)

        assertEquals(listOf("1"), loadedItemIds(viewModel))
    }

    @Test
    fun `unpinning the last message selects another type`() {
        val viewModel = pinnedViewModel(pinnedPage(1..1, lastSeenId = 1, moreItemsExisting = false))

        viewModel.unpinMessage(pinnedItem(1))

        val state = viewModel.viewState.value as SharedItemsViewModel.LoadedState
        assertEquals(setOf(SharedItemType.FILE), state.types)
        assertEquals(SharedItemType.FILE, state.selectedType)
    }

    @Test
    fun `unpinning the last message of the only type shows that there are no shared items`() {
        val viewModel = pinnedViewModel(
            pinnedPage(1..1, lastSeenId = 1, moreItemsExisting = false),
            types = setOf(SharedItemType.PINNED)
        )

        viewModel.unpinMessage(pinnedItem(1))

        assertEquals(SharedItemsViewModel.NoSharedItemsState, viewModel.viewState.value)
    }

    @Test
    fun `initializing again keeps the loaded pages`() {
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), eq(1)) }
            .thenReturn(page(SharedItemType.FILE, 4..6, lastSeenId = 4))
        viewModel.loadNextItems()

        viewModel.initialize(user, "roomToken")

        verifyBlocking(repository, times(1)) { availableTypes(any()) }
        assertEquals(listOf("3", "2", "1", "6", "5", "4"), loadedItemIds())
    }

    @Test
    fun `failed first page is reported and loaded again by retry`() {
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), isNull()) }
            .thenThrow(RuntimeException("network"))
            .thenReturn(page(SharedItemType.FILE, 1..3, lastSeenId = 1))
        val viewModel = SharedItemsViewModel(repository, conversationsRepository)
        viewModel.initialize(user, "roomToken")
        assertTrue(viewModel.viewState.value is SharedItemsViewModel.ItemsErrorState)

        viewModel.retry()

        val state = viewModel.viewState.value as SharedItemsViewModel.LoadedState
        assertEquals(listOf("3", "2", "1"), state.items.items.map(SharedItem::id))
    }

    @Test
    fun `failed types request is reported and loaded again by retry`() {
        wheneverBlocking { repository.availableTypes(any()) }
            .thenThrow(RuntimeException("network"))
            .thenReturn(setOf(SharedItemType.FILE))
        val viewModel = SharedItemsViewModel(repository, conversationsRepository)
        viewModel.initialize(user, "roomToken")
        assertEquals(SharedItemsViewModel.TypesErrorState, viewModel.viewState.value)

        viewModel.retry()

        val state = viewModel.viewState.value as SharedItemsViewModel.LoadedState
        assertEquals(listOf("3", "2", "1"), state.items.items.map(SharedItem::id))
    }

    @Test
    fun `initializing again while the types are loading does not load them twice`() {
        clearInvocations(repository)
        val types = CompletableDeferred<Set<SharedItemType>>()
        wheneverBlocking { repository.availableTypes(any()) }.doSuspendableAnswer { types.await() }
        val viewModel = SharedItemsViewModel(repository, conversationsRepository)
        viewModel.initialize(user, "roomToken")

        viewModel.initialize(user, "roomToken")
        types.complete(setOf(SharedItemType.FILE))

        verifyBlocking(repository, times(1)) { availableTypes(any()) }
        verifyBlocking(repository, times(1)) { media(any(), eq(SharedItemType.FILE), isNull()) }
    }

    @Test
    fun `first page without displayable items loads the following page`() {
        wheneverBlocking { repository.media(any(), eq(SharedItemType.POLL), isNull()) }
            .thenReturn(page(SharedItemType.POLL, IntRange.EMPTY, lastSeenId = 20))
        wheneverBlocking { repository.media(any(), eq(SharedItemType.POLL), eq(20)) }
            .thenReturn(page(SharedItemType.POLL, 10..11, lastSeenId = 10))

        viewModel.selectType(SharedItemType.POLL)

        assertEquals(listOf("11", "10"), loadedItemIds())
        assertEquals(10, (viewModel.viewState.value as SharedItemsViewModel.LoadedState).items.lastSeenId)
    }

    @Test
    fun `next page without displayable items loads the following page`() {
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), eq(1)) }
            .thenReturn(page(SharedItemType.FILE, IntRange.EMPTY, lastSeenId = 0))
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), eq(0)) }
            .thenReturn(page(SharedItemType.FILE, 4..5, lastSeenId = -1, moreItemsExisting = false))

        viewModel.loadNextItems()

        assertEquals(listOf("3", "2", "1", "5", "4"), loadedItemIds())
    }

    @Test
    fun `loading more is reported while the next page is loading`() {
        val nextPage = CompletableDeferred<SharedItems>()
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), eq(1)) }
            .doSuspendableAnswer { nextPage.await() }

        viewModel.loadNextItems()
        assertEquals(SharedItemsViewModel.NextPageState.LOADING, nextPageState())

        nextPage.complete(page(SharedItemType.FILE, 4..4, lastSeenId = 4))
        assertEquals(SharedItemsViewModel.NextPageState.IDLE, nextPageState())
    }

    @Test
    fun `failed next page is only requested again by retry`() {
        wheneverBlocking { repository.media(any(), eq(SharedItemType.FILE), eq(1)) }
            .thenThrow(RuntimeException("network"))
            .thenReturn(page(SharedItemType.FILE, 4..4, lastSeenId = 4))

        viewModel.loadNextItems()
        viewModel.loadNextItems()

        verifyBlocking(repository, times(1)) { media(any(), eq(SharedItemType.FILE), eq(1)) }
        assertEquals(SharedItemsViewModel.NextPageState.FAILED, nextPageState())
        assertFalse(viewModel.canLoadNextItems())

        viewModel.retry()

        assertEquals(listOf("3", "2", "1", "4"), loadedItemIds())
        assertEquals(SharedItemsViewModel.NextPageState.IDLE, nextPageState())
    }

    private fun nextPageState(): SharedItemsViewModel.NextPageState =
        (viewModel.viewState.value as SharedItemsViewModel.LoadedState).nextPageState

    private fun loadedItemIds(viewModel: SharedItemsViewModel = this.viewModel): List<String> =
        (viewModel.viewState.value as SharedItemsViewModel.LoadedState).items.items.map(SharedItem::id)

    /** A view model showing [firstPage] in the pinned tab, besides the other [types]. */
    private fun pinnedViewModel(
        firstPage: SharedItems,
        types: Set<SharedItemType> = setOf(SharedItemType.FILE, SharedItemType.PINNED)
    ): SharedItemsViewModel {
        wheneverBlocking { repository.availableTypes(any()) }.thenReturn(types)
        wheneverBlocking { repository.media(any(), eq(SharedItemType.PINNED), isNull()) }.thenReturn(firstPage)
        val viewModel = SharedItemsViewModel(repository, conversationsRepository)
        viewModel.initialize(user, "roomToken")
        viewModel.selectType(SharedItemType.PINNED)
        return viewModel
    }

    private fun pinnedItem(id: Int) =
        SharedPinnedItem(id.toString(), "message $id", "actor", "Actor", "", 0L, id.toLong())

    private fun pinnedPage(ids: IntRange, lastSeenId: Int, moreItemsExisting: Boolean): SharedItems =
        SharedItems(ids.reversed().map(::pinnedItem), SharedItemType.PINNED, lastSeenId, moreItemsExisting)

    private fun page(
        type: SharedItemType,
        ids: IntRange,
        lastSeenId: Int,
        moreItemsExisting: Boolean = true
    ): SharedItems =
        SharedItems(
            ids.reversed().map { SharedOtherItem(it.toString(), "item $it", "actor", "Actor", "", 0L, it.toLong()) },
            type,
            lastSeenId,
            moreItemsExisting
        )
}
