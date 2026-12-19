/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.conversationlist.ui

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.talk.R
import com.nextcloud.talk.components.ColoredStatusBar
import com.nextcloud.talk.conversationlist.viewmodels.ConversationsListViewModel
import com.nextcloud.talk.conversationtags.viewmodels.ConversationTagsViewModel
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.domain.SearchMessageEntry
import com.nextcloud.talk.models.json.chat.ChatMessageDto
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.models.json.participants.ParticipantDto
import com.nextcloud.talk.models.json.tags.ConversationTagDto
import com.nextcloud.talk.chooseaccount.ChooseAccountDialogCompose
import com.nextcloud.talk.conversationlist.data.ConversationListOrder
import com.nextcloud.talk.conversationlist.ui.ConversationFilter.ARCHIVE
import com.nextcloud.talk.conversationlist.ui.ConversationFilter.DEFAULT
import com.nextcloud.talk.conversationlist.ui.ConversationFilter.EVENT
import com.nextcloud.talk.ui.theme.ViewThemeUtils
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.DisplayUtils
import com.nextcloud.talk.utils.CapabilitiesUtil.hasSpreedFeatureCapability
import com.nextcloud.talk.utils.SpreedFeatures
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private const val SEARCH_MIN_CHARS = 1
private const val OVERLAY_MARGIN = 16

@Suppress("LongParameterList")
data class ConversationsListScreenState(
    val currentUser: User?,
    val credentials: String,
    val showLogo: Boolean,
    val viewThemeUtils: ViewThemeUtils,
    val showEcosystemFlow: StateFlow<Boolean>,
    val snackbarHostState: SnackbarHostState,
    val isOnlineFlow: StateFlow<Boolean>,
    val showUnreadBubbleFlow: StateFlow<Boolean>,
    val isFabVisibleFlow: StateFlow<Boolean>,
    val showNotificationWarningFlow: StateFlow<Boolean>,
    val isRefreshingFlow: StateFlow<Boolean>,
    val showShareToFlow: StateFlow<Boolean>,
    val forwardMessageFlow: StateFlow<Boolean>,
    val hasMultipleAccountsFlow: StateFlow<Boolean>,
    val showAccountDialogFlow: StateFlow<Boolean>,
    val selectedConversationForOpsFlow: StateFlow<ConversationModel?>
)

@Suppress("LongParameterList")
data class ConversationsListScreenCallbacks(
    val onLazyListStateAvailable: (LazyListState?) -> Unit,
    val onScrollChanged: (scrolledDown: Boolean) -> Unit,
    val onScrollStopped: (lastVisibleIndex: Int) -> Unit,
    val onConversationClick: (ConversationModel) -> Unit,
    val onConversationLongClick: (ConversationModel) -> Unit,
    val onMessageResultClick: (SearchMessageEntry) -> Unit,
    val onContactClick: (ParticipantDto) -> Unit,
    val onLoadMoreClick: () -> Unit,
    val onRefresh: () -> Unit,
    val onFabClick: () -> Unit,
    val onUnreadBubbleClick: () -> Unit,
    val onNotificationWarningNotNow: () -> Unit,
    val onNotificationWarningShowSettings: () -> Unit,
    val onFederationHintClick: () -> Unit,
    val onListOrderChange: (key: String, value: String) -> Unit,
    val onThreadsClick: () -> Unit,
    val onAvatarClick: () -> Unit,
    val onNavigateBack: () -> Unit,
    val onAccountChooserClick: () -> Unit,
    val onNewConversation: () -> Unit,
    val onAccountDialogDismiss: () -> Unit,
    val onConversationOpsDismiss: () -> Unit,
    val onConversationOpsAction: (ConversationOpsAction, ConversationModel) -> Unit
)

/**
 * The one filter of [filterState] that narrows the conversation list, when no other filter chip and no tag
 * ([selectedTagId]) does; otherwise null. Only then does an empty list mean that this filter found nothing.
 */
internal fun onlyActiveFilter(filterState: Map<String, Boolean>, selectedTagId: String?): String? =
    filterState.filter { (key, isActive) -> key != DEFAULT && isActive }.keys
        .singleOrNull()
        ?.takeIf { selectedTagId == null }

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun ConversationsListScreen(
    viewModel: ConversationsListViewModel,
    tagsViewModel: ConversationTagsViewModel,
    state: ConversationsListScreenState,
    callbacks: ConversationsListScreenCallbacks,
    audioPlayer: @Composable () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as Activity
    val colorScheme = remember { state.viewThemeUtils.getColorScheme(context) }
    val coroutineScope = rememberCoroutineScope()

    // ViewModel state
    val entries by viewModel.conversationListEntriesFlow.collectAsStateWithLifecycle()
    val rooms by viewModel.getRoomsStateFlow.collectAsStateWithLifecycle()
    val visibleRooms by viewModel.visibleRoomsFlow.collectAsStateWithLifecycle()
    val isShimmerVisible by viewModel.isShimmerVisible.collectAsStateWithLifecycle()
    val isSearchActive by viewModel.isSearchActiveFlow.collectAsStateWithLifecycle()
    val searchQuery by viewModel.currentSearchQueryFlow.collectAsStateWithLifecycle()
    val isSearchLoading by viewModel.isSearchLoadingFlow.collectAsStateWithLifecycle()
    val filterState by viewModel.filterStateFlow.collectAsStateWithLifecycle()
    val showAvatarBadge by viewModel.showAvatarBadge.collectAsStateWithLifecycle()
    val threadsState by viewModel.threadsExistState.collectAsStateWithLifecycle()
    val federationHintVisible by viewModel.federationInvitationHintVisible.collectAsStateWithLifecycle()
    val conversationTags by tagsViewModel.conversationTagsFlow.collectAsStateWithLifecycle()
    val selectedTagFilter by viewModel.selectedTagFilterFlow.collectAsStateWithLifecycle()
    val conversationForTagAssignment by tagsViewModel.conversationForTagAssignment.collectAsStateWithLifecycle()
    val showManageTagsSheet by tagsViewModel.showManageTagsSheet.collectAsStateWithLifecycle()
    val tagActionState by tagsViewModel.tagActionState.collectAsStateWithLifecycle()
    val tagAssignmentSheetState = rememberModalBottomSheetState()
    val manageTagsSheetState = rememberModalBottomSheetState()

    // Activity-level state
    val isOnline by state.isOnlineFlow.collectAsStateWithLifecycle()
    val showUnreadBubble by state.showUnreadBubbleFlow.collectAsStateWithLifecycle()
    val isFabVisible by state.isFabVisibleFlow.collectAsStateWithLifecycle()
    val showNotificationWarning by state.showNotificationWarningFlow.collectAsStateWithLifecycle()
    val isRefreshing by state.isRefreshingFlow.collectAsStateWithLifecycle()
    val showShareTo by state.showShareToFlow.collectAsStateWithLifecycle()
    val isForward by state.forwardMessageFlow.collectAsStateWithLifecycle()
    val hasMultipleAccounts by state.hasMultipleAccountsFlow.collectAsStateWithLifecycle()
    val showAccountDialog by state.showAccountDialogFlow.collectAsStateWithLifecycle()
    val showEcosystem by state.showEcosystemFlow.collectAsStateWithLifecycle()
    val selectedConversationForOps by state.selectedConversationForOpsFlow.collectAsStateWithLifecycle()
    val opsSheetState = rememberModalBottomSheetState()
    val listOrder by viewModel.listOrderFlow.collectAsStateWithLifecycle()
    var showFilterSheet by remember { mutableStateOf(false) }

    // Derived state
    // A filter's own empty text ("No archived conversations") is only true when that filter alone narrows the list
    val onlyActiveFilter = onlyActiveFilter(filterState, selectedTagFilter)
    val isArchivedOnlyFilter = onlyActiveFilter == ARCHIVE
    val isMeetingsOnlyFilter = onlyActiveFilter == EVENT

    val effectiveShimmerVisible = isShimmerVisible

    val isRoomsEmpty = rooms.isEmpty() && !effectiveShimmerVisible
    val isFilteredListEmpty = entries.isEmpty() && !effectiveShimmerVisible && !isSearchActive
    val showSearchNoResults = isSearchActive && entries.isEmpty() && searchQuery.isNotEmpty() && !isSearchLoading
    val showFilterActive = filterState.any { (k, v) -> k != DEFAULT && v }
    val showThreadsButton =
        threadsState is ConversationsListViewModel.ThreadsExistUiState.Success &&
            (threadsState as ConversationsListViewModel.ThreadsExistUiState.Success).threadsExistence == true
    val hasConversationTagsCapability = state.currentUser?.capabilities?.spreedCapability?.let {
        CapabilitiesUtil.hasSpreedFeatureCapability(it, SpreedFeatures.CONVERSATION_TAGS)
    } == true
    val hasDirectMentionFlag = CapabilitiesUtil.hasSpreedFeatureCapability(
        state.currentUser?.capabilities?.spreedCapability,
        SpreedFeatures.DIRECT_MENTION_FLAG
    )
    val conversationTagChips = remember(conversationTags, visibleRooms, hasDirectMentionFlag) {
        buildConversationTagChips(conversationTags, visibleRooms, hasDirectMentionFlag)
    }
    val showConversationTagsRow = hasConversationTagsCapability &&
        conversationTagChips.isNotEmpty() &&
        !isSearchActive &&
        !showShareTo &&
        !isForward

    val isPickingConversation = showShareTo || isForward

    val mode: TopBarMode = when {
        isSearchActive -> TopBarMode.SearchActive(
            query = searchQuery,
            hint = when {
                showShareTo -> stringResource(R.string.send_to)
                isForward -> stringResource(R.string.nc_forward_to)
                else -> null
            }
        )

        showShareTo -> TopBarMode.TitleBar(
            title = stringResource(R.string.send_to_three_dots),
            showAccountChooser = hasMultipleAccounts
        )

        isForward -> TopBarMode.TitleBar(
            title = stringResource(R.string.nc_forward_to_three_dots),
            showAccountChooser = false
        )

        else -> TopBarMode.SearchBarIdle
    }

    val avatarUrl = remember(state.currentUser) {
        ApiUtils.getUrlForAvatar(
            state.currentUser?.baseUrl,
            state.currentUser?.userId,
            true,
            darkMode = DisplayUtils.isDarkModeOn(context)
        )
    }

    // Keyed on the tag filter so switching tags starts the list at the top without a visible jump.
    val lazyListState = remember(selectedTagFilter) { LazyListState() }
    DisposableEffect(lazyListState) {
        callbacks.onLazyListStateAvailable(lazyListState)
        onDispose { callbacks.onLazyListStateAvailable(null) }
    }

    LaunchedEffect(searchQuery, isPickingConversation) {
        if (searchQuery.length >= SEARCH_MIN_CHARS) {
            viewModel.getSearchQuery(context, searchQuery, conversationsOnly = isPickingConversation)
        }
    }

    MaterialTheme(colorScheme = colorScheme) {
        ColoredStatusBar()

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                    ConversationListTopBar(
                        state = ConversationListTopBarState(
                            mode = mode,
                            showAvatarBadge = showAvatarBadge,
                            avatarUrl = avatarUrl,
                            credentials = state.credentials,
                            showFilterActive = showFilterActive,
                            showThreadsButton = showThreadsButton,
                            isSearchLoading = isSearchLoading
                        ),
                        actions = ConversationListTopBarActions(
                            onSearchQueryChange = { viewModel.setSearchQuery(it) },
                            onSearchActivate = { viewModel.setIsSearchActive(true) },
                            onSearchClose = {
                                viewModel.setIsSearchActive(false)
                                coroutineScope.launch { lazyListState.scrollToItem(0) }
                            },
                            onFilterClick = { showFilterSheet = true },
                            onThreadsClick = callbacks.onThreadsClick,
                            onAvatarClick = callbacks.onAvatarClick,
                            onNavigateBack = callbacks.onNavigateBack,
                            onAccountChooserClick = callbacks.onAccountChooserClick
                        )
                    )
                    audioPlayer()
                }
            }
        ) { paddingValues ->
            val layoutDirection = LocalLayoutDirection.current
            Box(
                modifier = Modifier
                    .padding(
                        top = paddingValues.calculateTopPadding(),
                        start = paddingValues.calculateStartPadding(layoutDirection),
                        end = paddingValues.calculateEndPadding(layoutDirection)
                    )
                    .fillMaxSize()
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    NotificationWarningCard(
                        visible = showNotificationWarning,
                        onNotNow = callbacks.onNotificationWarningNotNow,
                        onShowSettings = callbacks.onNotificationWarningShowSettings
                    )
                    FederationInvitationHintCard(
                        visible = federationHintVisible,
                        onClick = callbacks.onFederationHintClick
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        when {
                            showSearchNoResults ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .imePadding(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    SearchNoResultsView()
                                }

                            state.currentUser != null ->
                                ConversationList(
                                    entries = entries,
                                    isRefreshing = isRefreshing,
                                    currentUser = state.currentUser,
                                    credentials = state.credentials,
                                    searchQuery = searchQuery,
                                    onConversationClick = callbacks.onConversationClick,
                                    onConversationLongClick = callbacks.onConversationLongClick,
                                    onMessageResultClick = callbacks.onMessageResultClick,
                                    onContactClick = callbacks.onContactClick,
                                    onLoadMoreClick = callbacks.onLoadMoreClick,
                                    onRefresh = callbacks.onRefresh,
                                    onScrollChanged = callbacks.onScrollChanged,
                                    onScrollStopped = callbacks.onScrollStopped,
                                    listState = lazyListState,
                                    contentBottomPadding = paddingValues.calculateBottomPadding(),
                                    onSwipeConversation = callbacks.onConversationOpsAction,
                                    isOnline = isOnline,
                                    tagsRowContent = if (showConversationTagsRow) {
                                        {
                                            ConversationTagsRow(
                                                tags = conversationTagChips,
                                                selectedTagId = selectedTagFilter,
                                                onTagSelected = { tagId ->
                                                    val isFavorites = conversationTags.any {
                                                        it.id == tagId && it.type == ConversationTagDto.TYPE_FAVORITES
                                                    }
                                                    viewModel.selectTagFilter(tagId, isFavorites)
                                                },
                                                onManageTagsClick = { tagsViewModel.setShowManageTagsSheet(true) },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(
                                                        vertical = dimensionResource(R.dimen.standard_half_padding)
                                                    )
                                            )
                                        }
                                    } else {
                                        null
                                    }
                                )
                        }
                        // Empty-state overlay (centered; handles its own visibility)
                        if (!effectiveShimmerVisible) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                ConversationsEmptyStateView(
                                    isListEmpty = if (isArchivedOnlyFilter || isMeetingsOnlyFilter) {
                                        isFilteredListEmpty
                                    } else {
                                        isRoomsEmpty
                                    },
                                    showNoArchivedView = isArchivedOnlyFilter,
                                    showNoMeetingsView = isMeetingsOnlyFilter,
                                    showLogo = state.showLogo,
                                    onCreateNewConversation = callbacks.onNewConversation
                                )
                            }
                        }
                        // Shimmer overlay (on top while first load is in progress)
                        ConversationListSkeleton(isVisible = effectiveShimmerVisible)
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = paddingValues.calculateBottomPadding())
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        UnreadMentionBubble(
                            visible = showUnreadBubble && !isSearchActive,
                            onClick = callbacks.onUnreadBubbleClick,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = OVERLAY_MARGIN.dp)
                        )
                        ConversationListFab(
                            isVisible = isFabVisible && !isSearchActive,
                            isEnabled = isOnline,
                            onClick = callbacks.onFabClick,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = OVERLAY_MARGIN.dp, bottom = OVERLAY_MARGIN.dp)
                        )
                    }
                    SnackbarHost(hostState = state.snackbarHostState)
                }
            }

            // Account-chooser dialog
            if (showAccountDialog) {
                val dialog = remember { ChooseAccountDialogCompose() }
                val shouldDismiss = remember { mutableStateOf(false) }
                LaunchedEffect(shouldDismiss.value) {
                    if (shouldDismiss.value) callbacks.onAccountDialogDismiss()
                }
                dialog.GetChooseAccountDialog(shouldDismiss, activity, showEcosystem)
            }

            if (showFilterSheet) {
                val spreedCapability = state.currentUser?.capabilities?.spreedCapability
                ModalBottomSheet(
                    onDismissRequest = { showFilterSheet = false },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    ConversationFilterSheetContent(
                        filterState = filterState,
                        showArchived = spreedCapability != null &&
                            hasSpreedFeatureCapability(spreedCapability, SpreedFeatures.ARCHIVE_CONVERSATIONS),
                        listOrder = listOrder.takeIf { ConversationListOrder.from(spreedCapability) != null },
                        onFilterChange = viewModel::setFilter,
                        onListOrderChange = callbacks.onListOrderChange
                    )
                }
            }

            // Conversation-operations bottom sheet
            val conv = selectedConversationForOps
            if (conv != null && state.currentUser != null) {
                ModalBottomSheet(
                    onDismissRequest = callbacks.onConversationOpsDismiss,
                    sheetState = opsSheetState,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    ConversationOperationsContent(
                        conversation = conv,
                        user = state.currentUser,
                        onAction = { action ->
                            callbacks.onConversationOpsDismiss()
                            callbacks.onConversationOpsAction(action, conv)
                        }
                    )
                }
            }

            val conversationForTags = conversationForTagAssignment
            if (conversationForTags != null) {
                ModalBottomSheet(
                    onDismissRequest = { tagsViewModel.setConversationForTagAssignment(null) },
                    sheetState = tagAssignmentSheetState,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    AssignConversationTagsSheetContent(
                        conversation = conversationForTags,
                        tags = conversationTags.filter { it.type == ConversationTagDto.TYPE_CUSTOM },
                        onToggleTag = { tagId ->
                            val newTagIds = if (conversationForTags.tagIds.contains(tagId)) {
                                conversationForTags.tagIds - tagId
                            } else {
                                conversationForTags.tagIds + tagId
                            }
                            tagsViewModel.assignConversationTags(conversationForTags, newTagIds)
                        },
                        onManageTagsClick = {
                            tagsViewModel.setConversationForTagAssignment(null)
                            tagsViewModel.setShowManageTagsSheet(true)
                        }
                    )
                }
            }

            if (showManageTagsSheet) {
                ModalBottomSheet(
                    onDismissRequest = { tagsViewModel.setShowManageTagsSheet(false) },
                    sheetState = manageTagsSheetState,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    ManageConversationTagsSheetContent(
                        tags = conversationTags,
                        tagActionState = tagActionState,
                        callbacks = ManageConversationTagsCallbacks(
                            onCreateTag = { tagsViewModel.createConversationTag(it) },
                            onRenameTag = { tagId, name -> tagsViewModel.renameConversationTag(tagId, name) },
                            onDeleteTag = { tagId ->
                                tagsViewModel.deleteConversationTag(tagId)
                                viewModel.clearTagFilterIfMatches(tagId)
                            },
                            onMoveTag = { tagId, delta ->
                                val currentOrder = conversationTags.map { it.id }
                                val fromIndex = currentOrder.indexOf(tagId)
                                val toIndex = (fromIndex + delta).coerceIn(0, currentOrder.lastIndex)
                                if (fromIndex != -1 && fromIndex != toIndex) {
                                    val reordered = currentOrder.toMutableList()
                                    reordered.add(toIndex, reordered.removeAt(fromIndex))
                                    tagsViewModel.reorderConversationTags(reordered)
                                }
                            },
                            onResetActionState = { tagsViewModel.resetTagActionState() }
                        )
                    )
                }
            }
        }
    }
}

@Suppress("LongParameterList")
private fun previewConvModel(
    displayName: String,
    token: String,
    type: ConversationEnums.ConversationType = ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL,
    unreadMessages: Int = 0,
    unreadMention: Boolean = false,
    unreadMentionDirect: Boolean = false,
    favorite: Boolean = false,
    status: String? = null,
    statusIcon: String? = null,
    remoteServer: String? = null,
    lastMessage: ChatMessageDto? = null
) = ConversationModel(
    internalId = "1@$token",
    accountId = 1L,
    token = token,
    name = displayName.lowercase(),
    displayName = displayName,
    description = "",
    type = type,
    participantType = ParticipantDto.ParticipantType.USER,
    sessionId = "",
    actorId = "user1",
    actorType = "users",
    objectType = ConversationEnums.ObjectType.DEFAULT,
    notificationLevel = ConversationEnums.NotificationLevel.DEFAULT,
    conversationReadOnlyState = ConversationEnums.ConversationReadOnlyState.CONVERSATION_READ_WRITE,
    lobbyState = ConversationEnums.LobbyState.LOBBY_STATE_ALL_PARTICIPANTS,
    lobbyTimer = 0L,
    canLeaveConversation = true,
    canDeleteConversation = false,
    unreadMentionDirect = unreadMentionDirect,
    notificationCalls = 0,
    avatarVersion = "",
    hasCustomAvatar = false,
    callStartTime = 0L,
    unreadMessages = unreadMessages,
    unreadMention = unreadMention,
    favorite = favorite,
    status = status,
    statusIcon = statusIcon,
    remoteServer = remoteServer,
    lastMessage = lastMessage,
    lastActivity = System.currentTimeMillis() / 1000L - 600L
)

private fun previewMsg(
    actorId: String = "other",
    actorDisplayName: String = "Bob",
    message: String = "Hello there",
    messageType: String = "comment",
    messageParameters: HashMap<String?, HashMap<String?, String?>>? = null
) = ChatMessageDto(
    id = 1L,
    actorId = actorId,
    actorDisplayName = actorDisplayName,
    message = message,
    messageType = messageType,
    messageParameters = messageParameters
)

private fun previewCurrentUser() =
    User(
        id = 1L,
        userId = "user1",
        username = "user1",
        baseUrl = "https://cloud.example.com",
        token = "token",
        displayName = "Test User",
        capabilities = null
    )

private fun previewConvEntries(): List<ConversationListEntry> =
    listOf(
        ConversationListEntry.ConversationEntry(
            previewConvModel(
                "Alice",
                "tok1",
                status = "online",
                unreadMessages = 2,
                unreadMention = true,
                unreadMentionDirect = true,
                lastMessage = previewMsg(message = "Did you see my message?")
            )
        ),
        ConversationListEntry.ConversationEntry(
            previewConvModel(
                "Project Team",
                "tok2",
                type = ConversationEnums.ConversationType.ROOM_GROUP_CALL,
                unreadMessages = 3,
                unreadMention = true,
                lastMessage = previewMsg(actorDisplayName = "Carol", message = "@user1 please review the PR")
            )
        ),
        ConversationListEntry.ConversationEntry(
            previewConvModel(
                "Bob",
                "tok3",
                favorite = true,
                status = "away",
                lastMessage = previewMsg(
                    actorDisplayName = "Bob",
                    message = "{file}",
                    messageParameters = hashMapOf(
                        "file" to hashMapOf("name" to "voice.mp3", "mimetype" to "audio/mpeg")
                    )
                )
            )
        ),
        ConversationListEntry.ConversationEntry(
            previewConvModel(
                "Dev Team",
                "tok4",
                type = ConversationEnums.ConversationType.ROOM_GROUP_CALL,
                unreadMessages = 1500,
                lastMessage = previewMsg(actorDisplayName = "Dave", message = "So many messages!")
            )
        )
    )

@Composable
private fun ConversationsListScreenPreviewContent(
    showThreadsButton: Boolean = false,
    showUnreadBubble: Boolean = false
) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            topBar = {
                ConversationListTopBar(
                    state = ConversationListTopBarState(
                        mode = TopBarMode.SearchBarIdle,
                        showAvatarBadge = false,
                        avatarUrl = null,
                        credentials = "",
                        showFilterActive = false,
                        showThreadsButton = showThreadsButton
                    ),
                    actions = ConversationListTopBarActions()
                )
            },
            floatingActionButton = {
                ConversationListFab(isVisible = true, isEnabled = true, onClick = {})
            }
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .padding(
                        top = paddingValues.calculateTopPadding(),
                        start = paddingValues.calculateStartPadding(LocalLayoutDirection.current),
                        end = paddingValues.calculateEndPadding(LocalLayoutDirection.current)
                    )
                    .fillMaxSize()
            ) {
                ConversationList(
                    entries = previewConvEntries(),
                    isRefreshing = false,
                    currentUser = previewCurrentUser(),
                    credentials = "",
                    onConversationClick = {},
                    onConversationLongClick = {},
                    onMessageResultClick = {},
                    onContactClick = {},
                    onLoadMoreClick = {},
                    onRefresh = {},
                    contentBottomPadding = paddingValues.calculateBottomPadding()
                )
                UnreadMentionBubble(
                    visible = showUnreadBubble,
                    onClick = {},
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp)
                )
            }
        }
    }
}

@Preview(name = "Light")
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "RTL Arabic", locale = "ar")
@Composable
private fun ConversationsListScreenDarkPreview() {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        ConversationsListScreenPreviewContent(showThreadsButton = !isSystemInDarkTheme())
    }
}
