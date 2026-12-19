/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.viewmodels

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import com.nextcloud.talk.chat.data.ChatMessageRepository
import com.nextcloud.talk.chat.data.io.AudioFocusRequestManager
import com.nextcloud.talk.chat.data.io.MediaRecorderManager
import com.nextcloud.talk.chat.data.network.ChatNetworkDataSource
import com.nextcloud.talk.conversationlist.data.OfflineConversationsRepository
import com.nextcloud.talk.conversationlist.data.network.OfflineFirstConversationsRepository.ConversationResult
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.logger.Logger
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.capabilities.CapabilitiesDto
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.chat.ChatMessageDto
import com.nextcloud.talk.models.json.conversations.ConversationDto
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.models.json.generic.GenericMetaDto
import com.nextcloud.talk.models.json.generic.GenericOCS
import com.nextcloud.talk.models.json.generic.GenericOverall
import com.nextcloud.talk.models.json.participants.ParticipantDto
import com.nextcloud.talk.models.json.threads.ThreadDto
import com.nextcloud.talk.models.json.threads.ThreadInfoDto
import com.nextcloud.talk.models.json.threads.ThreadsOCS
import com.nextcloud.talk.models.json.threads.ThreadsOverall
import com.nextcloud.talk.repositories.reactions.ReactionsRepository
import com.nextcloud.talk.repositories.unifiedsearch.UnifiedSearchRepository
import com.nextcloud.talk.threadsoverview.data.ThreadsRepository
import com.nextcloud.talk.users.UserManager
import com.nextcloud.talk.utils.preferences.AppPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verifyBlocking
import org.mockito.kotlin.whenever
import org.mockito.kotlin.wheneverBlocking
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The chat joins the room once per resume of its screen and leaves it on pause. A refresh of the conversation
 * must not join the room: it is not tied to the screen being shown.
 */
@Suppress("TooManyFunctions")
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class ChatViewModelRoomJoinTest {

    @get:Rule
    val instantExecutorRule = InstantTaskExecutorRule()

    private val conversation = MutableStateFlow<ConversationResult>(ConversationResult.Found(conversationModel(1)))
    private val owner = TestOwner()

    // a join that never answers, so no join ends after the test's last check
    private val network: ChatNetworkDataSource = mock {
        onBlocking { joinRoom(any(), any(), any()) } doSuspendableAnswer { awaitCancellation() }
    }
    private var pendingLeave: CompletableDeferred<Unit>? = null

    // an initial load waits for this gate while it is set
    private var initialLoadGate: CompletableDeferred<Unit>? = null
    private var loadsRunning = 0
    private var mostLoadsRunning = 0

    private lateinit var viewModel: ChatViewModel
    private lateinit var chatRepository: ChatMessageRepository
    private lateinit var createViewModel: (threadId: Long?) -> ChatViewModel
    private val threadsRepository: ThreadsRepository = mock()
    private val incomingThreadMessages = MutableSharedFlow<List<ChatMessageDto>>()
    private var capabilitiesState: ChatViewModel.ViewState? = null
    private var initialLoads = 0
    private var joins = 0
    private var screenResumed = false
    private var initialLoadDone = false
    private val viewModelStore = ViewModelStore()
    private val viewModelJobs = mutableListOf<Job>()
    private val appScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())

    private class TestOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry

        fun send(vararg events: Lifecycle.Event) = events.forEach { registry.handleLifecycleEvent(it) }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())

        val userManager: UserManager = mock()
        whenever(userManager.userFlow(USER.id!!)).thenReturn(MutableStateFlow(USER))
        val conversations: OfflineConversationsRepository = mockWithEmptyFlows()
        whenever(conversations.observeConversation(USER.id!!, TOKEN)).thenReturn(conversation)
        wheneverBlocking { network.leaveRoom(any(), any()) }.doSuspendableAnswer {
            pendingLeave?.await()
            GenericOverall(GenericOCS(GenericMetaDto(statusCode = HTTP_OK)))
        }
        chatRepository = mockWithEmptyFlows()
        // Stubbed before any viewmodel exists: the message pipeline of a viewmodel calls the repository from
        // Dispatchers.Default, and a call between observeThreadReplies() and thenReturn() would take the stub,
        // leaving the thread's replies on the default empty flow.
        whenever(chatRepository.observeThreadReplies(any(), eq(THREAD_ID.toLong())))
            .thenReturn(flowOf(null, 3, 3, THREAD_REPLIES))
        whenever(chatRepository.incomingThreadMessageFlow).thenReturn(incomingThreadMessages)
        stubInitialLoads()
        createViewModel = { threadId ->
            val newViewModel = ChatViewModel(
                mock<Logger>(),
                mock<AppPreferences>(),
                network,
                chatRepository,
                threadsRepository,
                conversations,
                mock<ReactionsRepository>(),
                mock<UnifiedSearchRepository>(),
                mock<MediaRecorderManager>(),
                mock<AudioFocusRequestManager>(),
                userManager,
                appScope,
                USER,
                TOKEN,
                threadId
            )
            // every viewmodel goes into the store, so that tearDown clears it like the screen would
            ViewModelProvider(
                viewModelStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = newViewModel as T
                }
            )["chat-${viewModelJobs.size}", ChatViewModel::class.java]
                .also { viewModelJobs += it.viewModelScope.coroutineContext.job }
        }

        viewModel = createViewModel(null)
        owner.lifecycle.addObserver(viewModel)

        // what ChatActivity does with the state of the capabilities and with a resume of the screen
        viewModel.getCapabilitiesViewState.observeForever { state ->
            capabilitiesState = state
            if (state is ChatViewModel.GetCapabilitiesInitialLoadState) {
                initialLoads++
                initialLoadDone = true
                if (screenResumed && viewModel.claimRoomJoin()) {
                    joins++
                }
            }
        }
    }

    private fun stubInitialLoads() {
        wheneverBlocking { chatRepository.loadInitialMessages(any()) }.doSuspendableAnswer {
            loadsRunning++
            mostLoadsRunning = maxOf(mostLoadsRunning, loadsRunning)
            initialLoadGate?.await()
            loadsRunning--
            Unit
        }
    }

    private inline fun <reified T : Any> mockWithEmptyFlows(): T =
        mock(
            defaultAnswer = { invocation ->
                if (invocation.method.returnType == Flow::class.java) {
                    emptyFlow<Any>()
                } else {
                    Mockito.RETURNS_DEFAULTS.answer(invocation)
                }
            }
        )

    @After
    fun tearDown() {
        owner.send(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
        // The message pipeline of a viewmodel runs on Dispatchers.Default and hands its results to Main. Cancelled,
        // it may still be finishing there: wait for it, or it uses Main while resetMain() below replaces it.
        runBlocking { withTimeout(FLOW_TIMEOUT_MS) { viewModelJobs.joinAll() } }
        appScope.cancel()
        Dispatchers.resetMain()
    }

    private fun resumeScreen() {
        owner.send(Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME)
        screenResumed = true
        if (initialLoadDone && viewModel.claimRoomJoin()) {
            joins++
        }
    }

    private fun pauseScreen() {
        screenResumed = false
        owner.send(Lifecycle.Event.ON_PAUSE)
    }

    private fun leaveRoom() {
        viewModel.leaveRoom("credentials", "https://server.example.com/leave", null)
    }

    private fun refreshConversation(lastReadMessage: Int) {
        conversation.value = ConversationResult.Found(conversationModel(lastReadMessage))
    }

    @Test
    fun `a refresh of the conversation after leaving the room is not an initial load`() {
        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()
        assertEquals(1, joins)

        pauseScreen()
        leaveRoom()
        refreshConversation(lastReadMessage = 2)

        assertFalse(capabilitiesState is ChatViewModel.GetCapabilitiesInitialLoadState)
        assertEquals(1, initialLoads)
        assertEquals(1, joins)
    }

    @Test
    fun `leaving, saving the state without a configuration change and returning joins once`() {
        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()
        assertEquals(1, joins)

        pauseScreen()
        leaveRoom()
        refreshConversation(lastReadMessage = 2)
        owner.send(Lifecycle.Event.ON_STOP)
        // onSaveInstanceState of a stopped screen that is not rotating does not touch the state of the viewmodel

        resumeScreen()
        refreshConversation(lastReadMessage = 3)
        refreshConversation(lastReadMessage = 4)

        assertEquals(2, joins)
        assertEquals(1, initialLoads)
        assertTrue(capabilitiesState is ChatViewModel.GetCapabilitiesUpdateState)
    }

    @Test
    fun `a configuration change gives the new screen one initial load and one join`() {
        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()
        assertEquals(1, joins)

        // the old screen is paused without leaving the room and saves its state while it is recreated
        pauseScreen()
        viewModel.handleOrientationChange()
        owner.send(Lifecycle.Event.ON_STOP)

        // the new screen collects the conversation again in onCreate and resumes
        initialLoadDone = false
        viewModel.initData()
        resumeScreen()
        refreshConversation(lastReadMessage = 2)

        assertEquals(2, initialLoads)
        assertEquals(2, joins)
        assertTrue(capabilitiesState is ChatViewModel.GetCapabilitiesUpdateState)
    }

    @Test
    fun `a configuration change does not start a second message polling`() {
        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()

        pauseScreen()
        viewModel.handleOrientationChange()
        owner.send(Lifecycle.Event.ON_STOP)
        viewModel.initData()
        resumeScreen()

        // each polling loop keeps its own request open, one per rotation would pile up on the server
        verifyBlocking(chatRepository, times(1)) { startMessagePolling(any()) }
    }

    @Test
    fun `the room is claimed once per resume and the claim is released on pause`() {
        resumeScreen()

        assertTrue(viewModel.claimRoomJoin())
        assertFalse(viewModel.claimRoomJoin())

        pauseScreen()
        resumeScreen()

        assertTrue(viewModel.claimRoomJoin())
    }

    @Test
    fun `a return to the chat during the leave joins only after the leave`() {
        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()

        pendingLeave = CompletableDeferred()
        pauseScreen()
        leaveRoom()
        resumeScreen()
        viewModel.joinRoom(USER, TOKEN, "")

        verifyBlocking(network, never()) { joinRoom(any(), any(), any()) }

        pendingLeave!!.complete(Unit)

        verifyBlocking(network, times(1)) { joinRoom(any(), any(), any()) }
    }

    @Test
    fun `a pause while the join waits for the leave cancels the join`() {
        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()

        pendingLeave = CompletableDeferred()
        pauseScreen()
        leaveRoom()
        resumeScreen()
        viewModel.joinRoom(USER, TOKEN, "")
        pauseScreen()

        pendingLeave!!.complete(Unit)

        verifyBlocking(network, never()) { joinRoom(any(), any(), any()) }
    }

    @Test
    fun `a failed first load of federated capabilities is retried as the initial load`() {
        wheneverBlocking { network.getCapabilities(any(), any()) }
            .thenThrow(RuntimeException("federated server not reachable"))
            .thenThrow(RuntimeException("federated server not reachable"))
            .thenReturn(SpreedCapabilityDto())
        // the conversation flow ignores a conversation with an unchanged lastReadMessage
        conversation.value = ConversationResult.Found(conversationModel(5, remoteServer = REMOTE_SERVER))

        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()

        assertTrue(capabilitiesState is ChatViewModel.GetCapabilitiesErrorState)
        assertEquals(0, joins)

        conversation.value = ConversationResult.Found(conversationModel(6, remoteServer = REMOTE_SERVER))

        assertEquals(1, initialLoads)
        assertEquals(1, joins)
    }

    @Test
    fun `a failed refresh of federated capabilities after the initial load is not an initial load`() {
        wheneverBlocking { network.getCapabilities(any(), any()) }
            .thenReturn(SpreedCapabilityDto(), SpreedCapabilityDto())
            .thenThrow(RuntimeException("federated server not reachable"))
            .thenReturn(SpreedCapabilityDto())
        // the conversation flow ignores a conversation with an unchanged lastReadMessage
        conversation.value = ConversationResult.Found(conversationModel(5, remoteServer = REMOTE_SERVER))

        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()
        assertEquals(1, initialLoads)

        conversation.value = ConversationResult.Found(conversationModel(6, remoteServer = REMOTE_SERVER))
        assertTrue(capabilitiesState is ChatViewModel.GetCapabilitiesErrorState)

        conversation.value = ConversationResult.Found(conversationModel(7, remoteServer = REMOTE_SERVER))

        assertEquals(1, initialLoads)
        assertTrue(capabilitiesState is ChatViewModel.GetCapabilitiesUpdateState)
    }

    @Test
    fun `refreshes during a slow load of federated capabilities do not cancel it`() {
        val requests = mutableListOf<CompletableDeferred<SpreedCapabilityDto>>()
        wheneverBlocking { network.getCapabilities(any(), any()) }.doSuspendableAnswer {
            CompletableDeferred<SpreedCapabilityDto>().also { requests += it }.await()
        }
        // the conversation flow ignores a conversation with an unchanged lastReadMessage
        conversation.value = ConversationResult.Found(conversationModel(5, remoteServer = REMOTE_SERVER))

        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()
        conversation.value = ConversationResult.Found(conversationModel(6, remoteServer = REMOTE_SERVER))
        conversation.value = ConversationResult.Found(conversationModel(7, remoteServer = REMOTE_SERVER))

        assertEquals(1, requests.size)

        requests[0].complete(SpreedCapabilityDto())

        assertEquals(1, initialLoads)
        assertEquals(1, joins)
        // the refreshes that came in meanwhile are loaded once more, for the latest conversation
        assertEquals(2, requests.size)

        requests[1].complete(SpreedCapabilityDto())

        assertEquals(2, requests.size)
        assertEquals(1, initialLoads)
        assertTrue(capabilitiesState is ChatViewModel.GetCapabilitiesUpdateState)
    }

    @Test
    fun `a failed load of federated capabilities with a refresh waiting reports no error`() {
        val requests = mutableListOf<CompletableDeferred<SpreedCapabilityDto>>()
        wheneverBlocking { network.getCapabilities(any(), any()) }.doSuspendableAnswer {
            CompletableDeferred<SpreedCapabilityDto>().also { requests += it }.await()
        }
        // the conversation flow ignores a conversation with an unchanged lastReadMessage
        conversation.value = ConversationResult.Found(conversationModel(5, remoteServer = REMOTE_SERVER))
        val states = mutableListOf<ChatViewModel.ViewState>()
        viewModel.getCapabilitiesViewState.observeForever { states += it }

        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()
        conversation.value = ConversationResult.Found(conversationModel(6, remoteServer = REMOTE_SERVER))

        requests[0].completeExceptionally(RuntimeException("federated server not reachable"))
        requests[1].complete(SpreedCapabilityDto())

        assertFalse(states.any { it is ChatViewModel.GetCapabilitiesErrorState })
        assertEquals(1, initialLoads)
        assertEquals(1, joins)
    }

    @Test
    fun `lifting the lobby loads the initial messages again`() {
        wheneverBlocking { network.getCapabilities(any(), any()) }.thenReturn(
            SpreedCapabilityDto(features = listOf("webinary-lobby"), config = null, version = "")
        )
        conversation.value = ConversationResult.Found(
            conversationModel(5, REMOTE_SERVER, ConversationEnums.LobbyState.LOBBY_STATE_MODERATORS_ONLY)
        )

        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()

        assertTrue(viewModel.uiState.value.isInLobby)
        verifyBlocking(chatRepository, times(1)) { loadInitialMessages(any()) }

        Mockito.clearInvocations(chatRepository)
        val liftedConversation = conversationModel(5, REMOTE_SERVER)
        conversation.value = ConversationResult.Found(liftedConversation)

        assertFalse(viewModel.uiState.value.isInLobby)
        // the repository learns the conversation of the lifted lobby first, and the polling, paused in the lobby,
        // starts only after the load: a long poll before it would store the oldest messages as the newest ones
        val order = Mockito.inOrder(chatRepository)
        order.verify(chatRepository).updateConversation(liftedConversation)
        verifyBlocking(chatRepository, times(1)) { loadInitialMessages(any()) }
        runBlocking {
            order.verify(chatRepository).loadInitialMessages(any())
            order.verify(chatRepository).startMessagePolling(any())
        }
    }

    @Test
    fun `a lobby lifted during the initial load loads the messages again only after it`() {
        val gate = CompletableDeferred<Unit>()
        initialLoadGate = gate
        wheneverBlocking { network.getCapabilities(any(), any()) }.thenReturn(
            SpreedCapabilityDto(features = listOf("webinary-lobby"), config = null, version = "")
        )
        // the cached conversation still has the lobby that the server has already lifted
        conversation.value = ConversationResult.Found(
            conversationModel(5, REMOTE_SERVER, ConversationEnums.LobbyState.LOBBY_STATE_MODERATORS_ONLY)
        )

        owner.send(Lifecycle.Event.ON_CREATE)
        resumeScreen()
        viewModel.initData()
        assertTrue(viewModel.uiState.value.isInLobby)

        conversation.value = ConversationResult.Found(conversationModel(5, REMOTE_SERVER))
        verifyBlocking(chatRepository, times(1)) { loadInitialMessages(any()) }

        gate.complete(Unit)

        verifyBlocking(chatRepository, times(2)) { loadInitialMessages(any()) }
        assertEquals(1, mostLoadsRunning)
    }

    @Test
    fun `opening the main chat writes the reply counts of the recent threads into the cached thread roots`() {
        wheneverBlocking { network.getCapabilities(any(), any()) }.thenReturn(
            SpreedCapabilityDto(features = listOf("threads"), config = null, version = "")
        )
        wheneverBlocking { threadsRepository.getThreads(any(), any(), any()) }.doReturn(
            ThreadsOverall(
                ThreadsOCS(
                    meta = null,
                    data = listOf(
                        ThreadInfoDto(thread = ThreadDto(id = THREAD_ID, numReplies = THREAD_REPLIES))
                    )
                )
            )
        )
        conversation.value = ConversationResult.Found(conversationModel(5, remoteServer = REMOTE_SERVER))

        owner.send(Lifecycle.Event.ON_CREATE)
        viewModel.initData()

        verifyBlocking(threadsRepository) { getThreads(any(), any(), eq(MAX_RECENT_THREADS)) }
        verifyBlocking(chatRepository) { updateThreadReplies(mapOf(THREAD_ID.toLong() to THREAD_REPLIES)) }
    }

    @Test
    fun `a thread reply that arrives while the recent threads are fetched is kept`() =
        runBlocking {
            wheneverBlocking { network.getCapabilities(any(), any()) }.thenReturn(
                SpreedCapabilityDto(features = listOf("threads"), config = null, version = "")
            )
            val requestStarted = CompletableDeferred<Unit>()
            val response = CompletableDeferred<ThreadsOverall>()
            wheneverBlocking { threadsRepository.getThreads(any(), any(), any()) }.doSuspendableAnswer {
                requestStarted.complete(Unit)
                response.await()
            }
            conversation.value = ConversationResult.Found(conversationModel(5, remoteServer = REMOTE_SERVER))

            owner.send(Lifecycle.Event.ON_CREATE)
            viewModel.initData()
            withTimeout(FLOW_TIMEOUT_MS) { requestStarted.await() }

            val reply = ChatMessageDto(id = 200, token = TOKEN, threadId = OTHER_THREAD_ID.toLong(), hasThread = true)
            incomingThreadMessages.emit(listOf(reply))
            withTimeout(FLOW_TIMEOUT_MS) { viewModel.recentThreads.first { it.isNotEmpty() } }
            response.complete(
                ThreadsOverall(
                    ThreadsOCS(
                        meta = null,
                        data = listOf(
                            ThreadInfoDto(thread = ThreadDto(id = THREAD_ID, lastMessageId = 150)),
                            ThreadInfoDto(thread = ThreadDto(id = OTHER_THREAD_ID, lastMessageId = 120))
                        )
                    )
                )
            )

            val threads = withTimeout(FLOW_TIMEOUT_MS) {
                viewModel.recentThreads.first { it.size == 2 }
            }
            assertEquals(listOf(OTHER_THREAD_ID, THREAD_ID), threads.map { it.thread?.id })
            assertEquals(200L, threads[0].last?.id)
        }

    @Test
    fun `opening the main chat does not ask for threads when the server has none`() {
        wheneverBlocking { network.getCapabilities(any(), any()) }.thenReturn(SpreedCapabilityDto())
        conversation.value = ConversationResult.Found(conversationModel(5, remoteServer = REMOTE_SERVER))

        owner.send(Lifecycle.Event.ON_CREATE)
        viewModel.initData()

        verifyBlocking(threadsRepository, never()) { getThreads(any(), any(), any()) }
    }

    @Test
    fun `inside a thread the reply count follows the cached thread messages`() =
        runBlocking {
            owner.send(Lifecycle.Event.ON_CREATE)

            // the flow never completes, so without the timeout too few values would hang the test
            val replies = withTimeout(FLOW_TIMEOUT_MS) {
                createViewModel(THREAD_ID.toLong()).cachedThreadReplies.take(2).toList()
            }

            assertEquals(listOf(3, THREAD_REPLIES), replies)
        }

    @Test
    fun `the main chat has no thread reply count`() =
        runBlocking {
            owner.send(Lifecycle.Event.ON_CREATE)

            assertEquals(emptyList<Int>(), viewModel.cachedThreadReplies.toList())
        }

    private fun conversationModel(
        lastReadMessage: Int,
        remoteServer: String = "",
        lobbyState: ConversationEnums.LobbyState = ConversationEnums.LobbyState.LOBBY_STATE_ALL_PARTICIPANTS
    ): ConversationModel =
        ConversationModel.mapToConversationModel(
            ConversationDto(
                token = TOKEN,
                remoteServer = remoteServer,
                name = "room",
                displayName = "room",
                description = "",
                type = ConversationEnums.ConversationType.ROOM_GROUP_CALL,
                participantType = ParticipantDto.ParticipantType.USER,
                sessionId = "0",
                actorId = "me",
                actorType = "users",
                objectType = ConversationEnums.ObjectType.DEFAULT,
                notificationLevel = ConversationEnums.NotificationLevel.DEFAULT,
                conversationReadOnlyState = ConversationEnums.ConversationReadOnlyState.CONVERSATION_READ_WRITE,
                lobbyState = lobbyState,
                lobbyTimer = 0,
                lastReadMessage = lastReadMessage,
                canLeaveConversation = true,
                canDeleteConversation = true,
                unreadMentionDirect = false,
                notificationCalls = 0,
                avatarVersion = "",
                hasCustomAvatar = false,
                callStartTime = 0
            ),
            USER
        )

    companion object {
        private const val TOKEN = "room-token"
        private const val HTTP_OK = 200
        private const val REMOTE_SERVER = "https://remote.example.com"
        private const val THREAD_ID = 100
        private const val OTHER_THREAD_ID = 101
        private const val THREAD_REPLIES = 23
        private const val MAX_RECENT_THREADS = 50
        private const val FLOW_TIMEOUT_MS = 5000L
        private val USER = User(
            id = 1,
            userId = "me",
            username = "me",
            token = "app-password",
            baseUrl = "https://server.example.com",
            capabilities = CapabilitiesDto().apply { spreedCapability = SpreedCapabilityDto() }
        )
    }
}
