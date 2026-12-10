/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Sowjanya Kota <sowjanya.kch@gmail.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts

import androidx.lifecycle.ViewModelStore
import com.nextcloud.talk.contacts.ContactsViewModel.ContactsConfig
import com.nextcloud.talk.contacts.ContactsViewModel.SelectionChange
import com.nextcloud.talk.contacts.ContactsViewModel.ContactsUiState
import com.nextcloud.talk.contacts.apiService.FakeItem
import com.nextcloud.talk.contacts.repository.FakeRepositoryError
import com.nextcloud.talk.contacts.repository.FakeRepositorySuccess
import com.nextcloud.talk.data.user.UsersDao
import com.nextcloud.talk.data.user.UsersRepository
import com.nextcloud.talk.data.user.UsersRepositoryImpl
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.logger.Logger
import com.nextcloud.talk.models.json.autocomplete.AutocompleteOCS
import com.nextcloud.talk.models.json.autocomplete.AutocompleteOverall
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import com.nextcloud.talk.users.UserManager
import com.nextcloud.talk.utils.preview.DummyUserDaoImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions")
class ContactsViewModelTest {
    private lateinit var viewModel: ContactsViewModel
    private val repository: ContactsRepository = FakeRepositorySuccess()
    private val viewModelStore = ViewModelStore()

    private val dispatcher: TestDispatcher = StandardTestDispatcher()

    private val usersDao: UsersDao
        get() = DummyUserDaoImpl()

    private val userRepository: UsersRepository
        get() = UsersRepositoryImpl(usersDao)

    private val userManager: UserManager
        get() = UserManager(userRepository)

    private var viewModelCount = 0

    private fun createViewModel(repo: ContactsRepository): ContactsViewModel {
        val user = runBlocking { userManager.getDefaultUser() }!!
        return ContactsViewModel(repo, mock<Logger>(), user).also {
            viewModelStore.put("contactsViewModel${viewModelCount++}", it)
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = createViewModel(repository)
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun `fetch contacts`() =
        runTest {
            viewModel.start(ContactsConfig(isAddParticipants = false))
            advanceUntilIdle()
            val successState = viewModel.contactsViewState.value as ContactsUiState.Success
            assertEquals(FakeItem.contacts, successState.contacts)
            assertFalse(viewModel.isLoading.value)
        }

    @Test
    fun `test error contacts state`() =
        runTest {
            viewModel = createViewModel(FakeRepositoryError())
            viewModel.start(ContactsConfig(isAddParticipants = false))
            advanceUntilIdle()
            val errorState = viewModel.contactsViewState.value as ContactsUiState.Error
            assertEquals("unable to fetch contacts", errorState.message)
        }

    @Test
    fun `update search query`() {
        viewModel.updateSearchQuery("Ma")
        assertEquals("Ma", viewModel.searchQuery.value)
    }

    @Test
    fun `new conversation searches users only`() =
        runTest {
            val recording = RecordingRepository()
            viewModel = createViewModel(recording)
            viewModel.start(ContactsConfig(isAddParticipants = false))
            advanceUntilIdle()
            assertEquals(listOf(listOf(ShareType.User.shareType)), recording.requests.map { it.shareTypes })
        }

    @Test
    fun `adding participants searches once for users, groups, teams and email addresses`() =
        runTest {
            val recording = RecordingRepository()
            viewModel = createViewModel(recording)
            viewModel.start(ContactsConfig(isAddParticipants = true))
            advanceUntilIdle()
            assertEquals(
                listOf(
                    listOf(
                        ShareType.User.shareType,
                        ShareType.Group.shareType,
                        ShareType.Circle.shareType,
                        ShareType.Email.shareType
                    )
                ),
                recording.requests.map { it.shareTypes }
            )
        }

    @Test
    fun `adding local participants leaves out email addresses`() =
        runTest {
            val recording = RecordingRepository()
            viewModel = createViewModel(recording)
            viewModel.start(ContactsConfig(isAddParticipants = true, onlyLocal = true))
            advanceUntilIdle()
            assertFalse(recording.requests.single().shareTypes.contains(ShareType.Email.shareType))
        }

    @Test
    fun `starting again keeps the selection and does not search again`() =
        runTest {
            val recording = RecordingRepository()
            viewModel = createViewModel(recording)
            viewModel.start(ContactsConfig(isAddParticipants = true))
            advanceUntilIdle()
            viewModel.toggleSelection(alice)
            viewModel.start(ContactsConfig(isAddParticipants = true))
            advanceUntilIdle()
            assertEquals(listOf(alice), viewModel.selectedParticipants.value)
            assertEquals(1, recording.requests.size)
        }

    @Test
    fun `typing searches once for the final query`() =
        runTest {
            val recording = RecordingRepository()
            viewModel = createViewModel(recording)
            viewModel.start(ContactsConfig(isAddParticipants = true))
            advanceUntilIdle()
            viewModel.updateSearchQuery("A")
            advanceTimeBy(DEBOUNCE_GAP)
            viewModel.updateSearchQuery("Al")
            advanceTimeBy(DEBOUNCE_GAP)
            viewModel.updateSearchQuery("Ali")
            advanceUntilIdle()
            assertEquals(listOf("", "Ali"), recording.requests.map { it.query })
        }

    @Test
    fun `results of an outdated search are never shown`() =
        runTest {
            val recording = RecordingRepository(
                responseDelay = { query -> if (query == "slow") SLOW_RESPONSE_MILLIS else 0L },
                results = { query -> listOf(AutocompleteUserDto(query, query, "users")) }
            )
            viewModel = createViewModel(recording)
            viewModel.start(ContactsConfig(isAddParticipants = true))
            advanceUntilIdle()

            val shownQueries = mutableListOf<String>()
            backgroundScope.launch(dispatcher) {
                viewModel.contactsViewState.collect { state ->
                    (state as? ContactsUiState.Success)?.contacts?.forEach { shownQueries.add(it.id!!) }
                }
            }
            viewModel.updateSearchQuery("slow")
            advanceTimeBy(ContactsViewModel.SEARCH_DEBOUNCE_MILLIS + 1)
            runCurrent()
            viewModel.updateSearchQuery("fast")
            advanceUntilIdle()

            assertFalse(shownQueries.contains("slow"))
            assertEquals("fast", (viewModel.contactsViewState.value as ContactsUiState.Success).contacts.single().id)
        }

    @Test
    fun `toggling a contact selects and deselects it`() =
        runTest {
            viewModel.toggleSelection(alice)
            assertEquals(listOf(alice), viewModel.selectedParticipants.value)
            viewModel.toggleSelection(alice.copy(label = "Alice A."))
            assertTrue(viewModel.selectedParticipants.value.isEmpty())
        }

    @Test
    fun `participants handed in are selected and only a change counts as one`() =
        runTest {
            viewModel.start(ContactsConfig(isAddParticipants = true, participants = listOf(alice)))
            assertEquals(listOf(alice), viewModel.selectedParticipants.value)
            assertFalse(viewModel.hasSelectionChanged(viewModel.selectedParticipants.value))
            viewModel.toggleSelection(bob)
            assertTrue(viewModel.hasSelectionChanged(viewModel.selectedParticipants.value))
            viewModel.toggleSelection(bob)
            assertFalse(viewModel.hasSelectionChanged(viewModel.selectedParticipants.value))
        }

    @Test
    fun `the selection change counts participants added and removed in the picker`() =
        runTest {
            viewModel.start(ContactsConfig(isAddParticipants = true, participants = listOf(alice)))
            assertEquals(SelectionChange(0, 0), viewModel.selectionChange(viewModel.selectedParticipants.value))
            viewModel.toggleSelection(bob)
            assertEquals(SelectionChange(1, 0), viewModel.selectionChange(viewModel.selectedParticipants.value))
            viewModel.toggleSelection(alice)
            assertEquals(SelectionChange(1, 1), viewModel.selectionChange(viewModel.selectedParticipants.value))
            viewModel.toggleSelection(bob)
            assertEquals(SelectionChange(0, 1), viewModel.selectionChange(viewModel.selectedParticipants.value))
        }

    @Test
    fun `a restored selection replaces the one handed in but changes are still counted against it`() =
        runTest {
            viewModel.start(
                ContactsConfig(isAddParticipants = true, participants = listOf(alice), restoredSelection = listOf(bob))
            )
            assertEquals(listOf(bob), viewModel.selectedParticipants.value)
            assertEquals(SelectionChange(1, 1), viewModel.selectionChange(viewModel.selectedParticipants.value))
        }

    @Test
    fun `the search field takes the focus only once`() {
        assertTrue(viewModel.takeInitialSearchFocus())
        assertFalse(viewModel.takeInitialSearchFocus())
    }

    @Test
    fun `hidden participants are left out of the results but handed back`() =
        runTest {
            val existing = AutocompleteUserDto("android", "Android (renamed)", "users")
            viewModel.start(
                ContactsConfig(isAddParticipants = true, participants = listOf(existing), hideParticipants = true)
            )
            advanceUntilIdle()
            val contacts = (viewModel.contactsViewState.value as ContactsUiState.Success).contacts
            assertFalse(contacts.any { it.id == "android" })
            assertTrue(viewModel.selectedParticipants.value.isEmpty())

            viewModel.toggleSelection(bob)
            assertEquals(listOf(existing, bob), viewModel.participantsResult())
        }

    @Test
    fun `a failed search can be retried`() =
        runTest {
            var isOffline = true
            val repo = object : ContactsRepository by FakeRepositorySuccess() {
                override suspend fun getContacts(
                    user: User,
                    searchQuery: String?,
                    shareTypes: List<String>
                ): AutocompleteOverall {
                    check(!isOffline) { "offline" }
                    return FakeItem.contactsOverall
                }
            }
            viewModel = createViewModel(repo)
            viewModel.start(ContactsConfig(isAddParticipants = true))
            advanceUntilIdle()
            assertTrue(viewModel.contactsViewState.value is ContactsUiState.Error)

            isOffline = false
            viewModel.retrySearch()
            advanceUntilIdle()
            assertTrue(viewModel.contactsViewState.value is ContactsUiState.Success)
        }

    @Test
    fun `initial room state is none`() =
        runTest {
            assertTrue(viewModel.roomViewState.value is ContactsViewModel.RoomUiState.None)
        }

    @Test
    fun `test success room state`() =
        runTest {
            viewModel.createRoom("1", "users", "s@gmail.com", null)
            advanceUntilIdle()
            val successState = viewModel.roomViewState.value as ContactsViewModel.RoomUiState.Success
            assertEquals(FakeItem.roomOverall.ocs!!.data, successState.conversation)
        }

    @Test
    fun `a handled room state is cleared`() =
        runTest {
            viewModel.createRoom("1", "users", "s@gmail.com", null)
            advanceUntilIdle()
            viewModel.clearRoomState()
            assertTrue(viewModel.roomViewState.value is ContactsViewModel.RoomUiState.None)
        }

    @Test
    fun `test failure room state`() =
        runTest {
            viewModel = createViewModel(FakeRepositoryError())
            viewModel.createRoom("1", "users", "s@gmail.com", null)
            advanceUntilIdle()
            val errorState = viewModel.roomViewState.value as ContactsViewModel.RoomUiState.Error
            assertEquals("unable to create room", errorState.message)
        }

    @Test
    fun `test image uri`() {
        val expectedImageUri = "https://mydomain.com/index.php/avatar/vidya/512"
        val imageUri = viewModel.getImageUri("vidya", false, false)
        assertEquals(expectedImageUri, imageUri)
    }

    private class Request(val query: String?, val shareTypes: List<String>)

    private class RecordingRepository(
        private val responseDelay: (String?) -> Long = { 0L },
        private val results: (String?) -> List<AutocompleteUserDto> = { FakeItem.contacts }
    ) : ContactsRepository by FakeRepositorySuccess() {
        val requests = mutableListOf<Request>()

        override suspend fun getContacts(
            user: User,
            searchQuery: String?,
            shareTypes: List<String>
        ): AutocompleteOverall {
            requests.add(Request(searchQuery, shareTypes))
            delay(responseDelay(searchQuery))
            return AutocompleteOverall(AutocompleteOCS(FakeItem.contactsOverall.ocs!!.meta, results(searchQuery)))
        }
    }

    companion object {
        private const val DEBOUNCE_GAP = 100L
        private const val SLOW_RESPONSE_MILLIS = 5_000L
        private val alice = AutocompleteUserDto("alice", "Alice", "users")
        private val bob = AutocompleteUserDto("bob", "Bob", "users")
    }
}
