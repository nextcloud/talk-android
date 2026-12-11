/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Christian Reiner <foss@christian-reiner.info>
 * SPDX-FileCopyrightText: 2024 Parneet Singh <gurayaparneet@gmail.com>
 * SPDX-FileCopyrightText: 2024 Giacomo Pacini <giacomo@paciosoft.com>
 * SPDX-FileCopyrightText: 2023 Ezhil Shanmugham <ezhil56x.contact@gmail.com>
 * SPDX-FileCopyrightText: 2021-2022 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-FileCopyrightText: 2021-2022 Tim Krüger <t@timkrueger.me>
 * SPDX-FileCopyrightText: 2021 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-FileCopyrightText: 2017-2019 Mario Danic <mario@lovelyhq.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Outline
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.text.TextUtils
import android.util.Log
import android.view.Surface
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.PermissionChecker
import androidx.core.content.PermissionChecker.PERMISSION_GRANTED
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.emoji2.text.EmojiCompat
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.work.Data
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import autodagger.AutoInjector
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.nextcloud.android.common.ui.color.ColorUtil
import com.nextcloud.talk.BuildConfig
import com.nextcloud.talk.R
import com.nextcloud.talk.activities.BaseActivity
import com.nextcloud.talk.activities.CallActivity
import com.nextcloud.talk.adapters.messages.CallStartedMessageInterface
import com.nextcloud.talk.api.NcApiCoroutines
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.attachmentpreview.FileAttachmentPreviewFragment
import com.nextcloud.talk.attachmentsheet.AttachmentAction
import com.nextcloud.talk.attachmentsheet.AttachmentSheet
import com.nextcloud.talk.attachmentsheet.AttachmentSheetCallbacks
import com.nextcloud.talk.attachmentsheet.AttachmentSheetModel
import com.nextcloud.talk.attachmentsheet.AttachmentVisibilityInput
import com.nextcloud.talk.attachmentsheet.isShareFileRequestGranted
import com.nextcloud.talk.attachmentsheet.resolveAttachmentActions
import com.nextcloud.talk.attachmentsheet.shareFilePermissionsToRequest
import com.nextcloud.talk.camera.TakePhotoInApp
import com.nextcloud.talk.chat.audio.ChatAudioError
import com.nextcloud.talk.chat.audio.ChatAudioKey
import com.nextcloud.talk.chat.audio.ChatAudioKind
import com.nextcloud.talk.chat.audio.ChatAudioPlayer
import com.nextcloud.talk.chat.audio.ChatAudioQueue
import com.nextcloud.talk.chat.audio.ChatAudioSpeeds
import com.nextcloud.talk.chat.audio.ChatAudioStore
import com.nextcloud.talk.chat.audio.openMessageIntent
import com.nextcloud.talk.chat.audio.toChatAudioTrack
import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.chat.data.model.FileParameters
import com.nextcloud.talk.chat.ui.ChatEmptyState
import com.nextcloud.talk.chat.ui.ChatEmptyStateType
import com.nextcloud.talk.chat.ui.ChatToolbar
import com.nextcloud.talk.chat.ui.ChatToolbarAvatarType
import com.nextcloud.talk.chat.ui.ChatToolbarCallbacks
import com.nextcloud.talk.chat.ui.ChatToolbarState
import com.nextcloud.talk.chat.ui.MessageActionsBottomSheet
import com.nextcloud.talk.chat.ui.MessageActionsState
import com.nextcloud.talk.chat.ui.ProfileModalBottomSheet
import com.nextcloud.talk.chat.ui.RecentThreadMenuItem
import com.nextcloud.talk.chat.ui.ShowReactionsModalBottomSheet
import com.nextcloud.talk.chat.ui.TempMessageActionsBottomSheet
import com.nextcloud.talk.chat.ui.TypingIndicatorBanner
import com.nextcloud.talk.chat.ui.buildMessageActionsState
import com.nextcloud.talk.chat.viewmodels.ChatViewModel
import com.nextcloud.talk.chat.viewmodels.MessageInputViewModel
import com.nextcloud.talk.chat.viewmodels.SelectionLimit
import com.nextcloud.talk.chat.viewmodels.forwardTextsOrNull
import com.nextcloud.talk.chat.viewmodels.forwardedTextOrNull
import com.nextcloud.talk.chat.viewmodels.loadSelected
import com.nextcloud.talk.conversationinfo.ConversationInfoActivity
import com.nextcloud.talk.conversationinfo.viewmodel.ConversationInfoViewModel
import com.nextcloud.talk.conversationlist.ConversationsListActivity
import com.nextcloud.talk.dagger.modules.assistedViewModels
import com.nextcloud.talk.data.database.model.SendStatus
import com.nextcloud.talk.data.network.NetworkMonitor
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.databinding.ActivityChatBinding
import com.nextcloud.talk.events.UserMentionClickEvent
import com.nextcloud.talk.events.WebSocketCommunicationEvent
import com.nextcloud.talk.jobs.DeleteConversationWorker
import com.nextcloud.talk.jobs.DownloadFileToCacheWorker
import com.nextcloud.talk.jobs.ShareOperationWorker
import com.nextcloud.talk.mediaviewer.model.MediaViewerChatAction
import com.nextcloud.talk.mediaviewer.model.MediaViewerChatRequest
import com.nextcloud.talk.mediaviewer.model.PendingFileForward
import com.nextcloud.talk.mediaviewer.model.isInsideDirectory
import com.nextcloud.talk.mediaviewer.model.isMediaActionAllowed
import com.nextcloud.talk.mediaviewer.model.remoteSharePath
import com.nextcloud.talk.jobs.UploadAndShareFilesWorker
import com.nextcloud.talk.location.LocationPickerActivity
import com.nextcloud.talk.mediaviewer.activities.MediaViewerActivity
import com.nextcloud.talk.mediaviewer.model.capSeedAroundMessage
import com.nextcloud.talk.models.ExternalSignalingServer
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.chat.ChatMessageDto
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.models.json.participants.ParticipantDto
import com.nextcloud.talk.models.json.threads.ThreadInfoDto
import com.nextcloud.talk.polls.ui.PollCreateDialogFragment
import com.nextcloud.talk.polls.ui.PollMainDialogFragment
import com.nextcloud.talk.remotefilebrowser.activities.RemoteFileBrowserActivity
import com.nextcloud.talk.shareditems.activities.SharedItemsActivity
import com.nextcloud.talk.signaling.SignalingMessageReceiver
import com.nextcloud.talk.signaling.SignalingMessageSender
import com.nextcloud.talk.threadsoverview.ThreadsOverviewActivity
import com.nextcloud.talk.threadsoverview.messagePreview
import com.nextcloud.talk.translate.ui.TranslateActivity
import com.nextcloud.talk.ui.ConversationDeleteNoticeView
import com.nextcloud.talk.ui.ConversationDeleteNoticeViewData
import com.nextcloud.talk.ui.OutOfOfficeView
import com.nextcloud.talk.ui.OutOfOfficeViewData
import com.nextcloud.talk.ui.PinnedMessageView
import com.nextcloud.talk.ui.PlaybackSpeed
import com.nextcloud.talk.ui.UpcomingEventView
import com.nextcloud.talk.ui.chat.ChatAudioPlayerHost
import com.nextcloud.talk.ui.chat.ChatAudioUi
import com.nextcloud.talk.ui.chat.ChatMessageCallbacks
import com.nextcloud.talk.ui.chat.ChatView
import com.nextcloud.talk.ui.chat.ChatViewCallbacks
import com.nextcloud.talk.ui.chat.ChatViewState
import com.nextcloud.talk.ui.chat.LocalChatAudioUi
import com.nextcloud.talk.ui.chat.LocalUploadProgressProvider
import com.nextcloud.talk.ui.chat.LocalUploadedLocalPreviewProvider
import com.nextcloud.talk.ui.chat.chatAudioPlayerCallbacks
import com.nextcloud.talk.ui.dialog.DateTimeCompose
import com.nextcloud.talk.ui.dialog.GetPinnedOptionsDialog
import com.nextcloud.talk.ui.dialog.SaveToStorageDialogFragment
import com.nextcloud.talk.ui.theme.LocalMessageUtils
import com.nextcloud.talk.ui.theme.LocalOpenGraphFetcher
import com.nextcloud.talk.ui.theme.LocalViewThemeUtils
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.CapabilitiesUtil.hasSpreedFeatureCapability
import com.nextcloud.talk.utils.CapabilitiesUtil.retentionOfClassifiedRoom
import com.nextcloud.talk.utils.CapabilitiesUtil.retentionOfEventRooms
import com.nextcloud.talk.utils.CapabilitiesUtil.retentionOfInstantMeetingRoom
import com.nextcloud.talk.utils.CapabilitiesUtil.retentionOfSIPRoom
import com.nextcloud.talk.utils.ConversationUtils
import com.nextcloud.talk.utils.ConversationUtils.checkIfVoiceRoom
import com.nextcloud.talk.utils.DateConstants
import com.nextcloud.talk.utils.DateUtils
import com.nextcloud.talk.utils.DeepLinkHandler
import com.nextcloud.talk.utils.DisplayUtils
import com.nextcloud.talk.utils.FileUtils
import com.nextcloud.talk.utils.FileViewerUtils
import com.nextcloud.talk.utils.Mimetype
import com.nextcloud.talk.utils.NotificationUtils
import com.nextcloud.talk.utils.ParticipantPermissions
import com.nextcloud.talk.utils.SpreedFeatures
import com.nextcloud.talk.utils.UriUtils
import com.nextcloud.talk.utils.VibrationUtils
import com.nextcloud.talk.utils.bundle.BundleKeys
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CALL_VOICE_ONLY
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CONVERSATION_NAME
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_FILE_PATHS
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_INTERNAL_USER_ID
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_IS_BREAKOUT_ROOM
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_IS_MODERATOR
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_OPENED_VIA_NOTIFICATION
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_RECORDING_STATE
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_START_CALL_AFTER_ROOM_SWITCH
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_SWITCH_TO_ROOM
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_THREAD_ID
import com.nextcloud.talk.utils.keepContentOutOfDisplayCutout
import com.nextcloud.talk.utils.permissions.PlatformPermissionUtil
import com.nextcloud.talk.utils.setExpeditedIfSupported
import com.nextcloud.talk.utils.singletons.ApplicationWideCurrentRoomHolder
import com.nextcloud.talk.webrtc.Globals
import com.nextcloud.talk.webrtc.WebSocketConnectionHelper
import com.nextcloud.talk.webrtc.WebSocketInstance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutionException
import javax.inject.Inject
import kotlin.math.abs

@Suppress("TooManyFunctions", "LargeClass", "LongMethod")
@AutoInjector(NextcloudTalkApplication::class)
class ChatActivity :
    BaseActivity(),
    CallStartedMessageInterface {

    var active = false

    private lateinit var binding: ActivityChatBinding

    private val orientationTracker by lazy { DeviceOrientationTracker(this) }

    @Inject
    lateinit var ncApiCoroutines: NcApiCoroutines

    @Inject
    lateinit var permissionUtil: PlatformPermissionUtil

    @Inject
    lateinit var dateUtils: DateUtils

    @Inject
    lateinit var colorUtil: ColorUtil

    @Inject
    lateinit var viewModelFactory: ViewModelProvider.Factory

    @Inject
    lateinit var networkMonitor: NetworkMonitor

    @Inject
    lateinit var chatAudioStore: ChatAudioStore

    @Inject
    lateinit var chatAudioSpeeds: ChatAudioSpeeds

    @Inject
    lateinit var chatViewModelFactory: ChatViewModel.ChatViewModelFactory

    /**
     * The user of this chat as loaded in [onCreate], used to create [chatViewModel]. Afterwards use
     * [conversationUser], which reflects later changes of the stored user.
     */
    private lateinit var initialUser: User

    val chatViewModel: ChatViewModel by assistedViewModels {
        chatViewModelFactory.build(
            initialUser,
            roomToken,
            conversationThreadId
        )
    }

    private val voiceRecordingInterrupter = VoiceRecordingInterrupter(this) {
        chatViewModel.interruptAudioRecording()
    }

    lateinit var conversationInfoViewModel: ConversationInfoViewModel
    val messageInputViewModel: MessageInputViewModel by viewModels()

    private var hasScheduledMessages: Boolean = false

    private var chatToolbarState by mutableStateOf(ChatToolbarState())
    private var typingParticipantNames by mutableStateOf<List<String>>(emptyList())
    private val chatEmptyStateType = mutableStateOf<ChatEmptyStateType?>(null)
    private val upcomingEventUiState =
        mutableStateOf<ChatViewModel.UpcomingEventUIState>(ChatViewModel.UpcomingEventUIState.None)
    private val overflowContainerHeightPx = mutableIntStateOf(0)

    private lateinit var chatAudioPlayer: ChatAudioPlayer
    private val voiceMessageSpeed = MutableStateFlow(PlaybackSpeed.NORMAL)
    private val chatAudioUi by lazy {
        ChatAudioUi(
            playbackState = chatAudioPlayer.state,
            metadata = chatAudioStore.metadata,
            voiceSpeed = voiceMessageSpeed,
            internalUserId = { if (::initialUser.isInitialized) conversationUser.id else null },
            loadMetadata = { chatAudioStore.load(it) }
        )
    }

    private val startSelectContactForResult = registerForActivityResult(
        ActivityResultContracts
            .StartActivityForResult()
    ) {
        executeIfResultOk(it) { intent ->
            onSelectContactResult(intent)
        }
    }

    private val startChooseFileIntentForResult = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        executeIfResultOk(it) { intent ->
            onChooseFileResult(intent)
        }
    }

    private val startRemoteFileBrowsingForResult = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        executeIfResultOk(it) { intent ->
            onRemoteFileBrowsingResult(intent)
        }
    }

    private val startPickCameraIntentForResult = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        executeIfResultOk(it) { intent ->
            onPickCameraResult(intent)
        }
    }

    private val takePhotoInApp = registerForActivityResult(TakePhotoInApp()) { uri ->
        uri?.let { showCapturedFile(it) }
    }

    override val view: View
        get() = binding.root

    var sessionIdAfterRoomJoined: String? = null

    val roomToken: String by lazy {
        intent.getStringExtra(KEY_ROOM_TOKEN)
            ?: error("roomToken missing")
    }

    val conversationUserId: Long by lazy { resolveUserIdFromIntent() }

    val conversationThreadId: Long? by lazy {
        if (intent.hasExtra(KEY_THREAD_ID)) {
            intent.getLongExtra(KEY_THREAD_ID, 0L)
        } else {
            null
        }
    }

    var openedViaNotification: Boolean = false
    var conversationThreadInfo: ThreadInfoDto? = null

    // Reply count of the open thread from its cached messages, which follows the chat while it is open
    private var cachedThreadReplies: Int? = null
    val conversationUser: User
        get() = chatViewModel.currentUser
    lateinit var spreedCapabilities: SpreedCapabilityDto
    var chatApiVersion: Int = 1
    private var roomPassword: String = ""
    var credentials: String? = null
    var currentConversation: ConversationModel? = null
    private var lastMessageClickTime = 0L
    private var lastMessageId = 0
    var layoutManager: LinearLayoutManager? = null
    var pullChatMessagesPending = false
    var startCallFromRoomSwitch: Boolean = false

    var voiceOnly: Boolean = true
    private lateinit var path: String

    var myFirstMessage: CharSequence? = null
    private var isLeavingRoom: Boolean = false
    private var isScreenResumed: Boolean = false
    private var hasBeenPaused: Boolean = false
    private var isInitialLoadDone: Boolean = false

    private var lastHandledHighlightNonce: Long? = null
    private var pendingHighlightedMessageId: Long? = null
    private var lastNoMoreResultsToastTime: Long = 0L
    private var pendingHighlightRetryJob: Job? = null
    private var recentThreadsRefreshJob: Job? = null
    private var centerSelectedMessageJob: Job? = null
    private var chatListComposeScope: CoroutineScope? = null
    private var pendingScrollToNewestMessage: Boolean = false

    var webSocketInstance: WebSocketInstance? = null
    var signalingMessageSender: SignalingMessageSender? = null
    var externalSignalingServer: ExternalSignalingServer? = null

    var getRoomInfoTimerHandler: Handler? = null

    private val filesToUpload: MutableList<String> = ArrayList()
    lateinit var sharedText: String
    private var forwardedTexts: List<String> = emptyList()
    private var forwardSelectionJob: Job? = null
    private var deleteSelectionJob: Job? = null
    private var sharedFilePaths: List<String> = emptyList()

    // Whether the shared text and files of the intent were taken. A chat recreated after its process was killed gets
    // the intent it was started with again, with the shared content, as changes to the intent aren't kept.
    private var isSharedTextTaken = false
    private var areSharedFilesTaken = false

    private val _participantPermissionsFlow = MutableStateFlow<ParticipantPermissions?>(null)
    val participantPermissionsFlow: StateFlow<ParticipantPermissions?> = _participantPermissionsFlow.asStateFlow()

    private var pendingCameraUri: Uri? = null
    private var attachmentSheetModel by mutableStateOf<AttachmentSheetModel?>(null)
    private var pendingTargetMessageId: Long? = null

    /** An action the media viewer handed over (reply, delete, forward, draw); runs once the room is joined. */
    private var pendingMediaRequest: MediaViewerChatRequest? = null
    private var pendingTargetThreadId: Long? = null
    private var pendingTargetSearchQuery: String? = null

    private lateinit var pickMultipleMedia: ActivityResultLauncher<PickVisualMediaRequest>

    private val onBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (chatViewModel.messageSelection.consumeBack()) {
                return
            }

            // a picker in a hidden input, e.g. in the lobby, must not swallow the back press
            if (binding.messageInputComposeView.isShown && chatMessageInput.consumeBack()) {
                return
            }

            if (chatViewModel.chatMode.value == ChatViewModel.ChatMode.SEARCH_MODE) {
                chatViewModel.exitSearchMode()
                chatToolbarState = chatToolbarState.copy(isSearchMode = false, searchQuery = "")
                return
            }

            navigateUp()
        }
    }

    private fun navigateUp() {
        if (!openedViaNotification && isChatThread()) {
            onBackPressedCallback.isEnabled = false
            onBackPressedDispatcher.onBackPressed()
        } else {
            startActivity(
                ConversationsListActivity.createInPlaceAccountSwitchIntent(this, conversationUserId)
            )
            finish()
        }
    }

    private lateinit var chatMessageInput: ChatMessageInput
    private var isMessageInputLoaded by mutableStateOf(false)

    val typingParticipants = HashMap<String, TypingParticipant>()

    private val leaveRoomObserver = androidx.lifecycle.Observer<ChatViewModel.ViewState> { state ->
        when (state) {
            is ChatViewModel.LeaveRoomSuccessState -> {
                logConversationInfos("leaveRoom#onNext")

                // a return to the chat during the leave resets isLeavingRoom and starts the room timer again
                if (isLeavingRoom) {
                    getRoomInfoTimerHandler?.removeCallbacksAndMessages(null)
                }
                isLeavingRoom = false
            }

            else -> {}
        }
    }

    private val localParticipantMessageListener = SignalingMessageReceiver.LocalParticipantMessageListener { token ->
        if (CallActivity.active) {
            Log.d(TAG, "CallActivity is running. Ignore to switch chat in ChatActivity...")
        } else {
            switchToRoom(
                token = token,
                startCallAfterRoomSwitch = false,
                isVoiceOnlyCall = false
            )
        }
    }

    private val conversationMessageListener = object : SignalingMessageReceiver.ConversationMessageListener {
        override fun onStartTyping(userId: String?, session: String?) {
            if (session == null) {
                return
            }
            val userIdOrGuestSession = userId ?: session

            if (isTypingStatusEnabled() &&
                conversationUser.userId != userIdOrGuestSession &&
                webSocketInstance?.isSessionInRoom(session, roomToken) == true
            ) {
                var displayName = webSocketInstance?.getDisplayNameForSession(session).orEmpty()
                if (displayName == "") {
                    displayName = context.resources?.getString(R.string.nc_guest)!!
                }

                runOnUiThread {
                    val typingParticipant = typingParticipants[userIdOrGuestSession]
                    if (typingParticipant != null) {
                        typingParticipant.addSession(session)
                    } else {
                        typingParticipants[userIdOrGuestSession] =
                            TypingParticipant(userIdOrGuestSession, displayName, session) { participant ->
                                typingParticipants.remove(userIdOrGuestSession, participant)
                                updateTypingIndicator()
                            }
                        updateTypingIndicator()
                    }
                }
            }
        }

        override fun onStopTyping(userId: String?, session: String?) {
            if (session == null) {
                return
            }

            if (isTypingStatusEnabled() &&
                conversationUser.userId != userId &&
                webSocketInstance?.isSessionInRoom(session, roomToken) == true
            ) {
                runOnUiThread {
                    if (TypingParticipant.stopTyping(typingParticipants, userId ?: session, session)) {
                        updateTypingIndicator()
                    }
                }
            }
        }

        override fun onSessionsLeft(sessions: List<String>) {
            runOnUiThread {
                if (TypingParticipant.removeSessions(typingParticipants, sessions)) {
                    updateTypingIndicator()
                }
            }
        }

        override fun onChatMessagesReceived(chatMessages: List<ChatMessageDto>) {
            chatViewModel.onSignalingChatMessageReceived(chatMessages)
            Log.d(TAG, "received signaling message in ChatActivity")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NextcloudTalkApplication.sharedApplication!!.componentApplication.inject(this)
        // Not loaded in a coroutine: initData() must have run before onResume() (activity and ChatViewModel),
        // and registerForActivityResult() must be called before the activity is started.
        // before initialUser is set, as onDestroy() then cleans up the chat of that room token
        if (intent.getStringExtra(KEY_ROOM_TOKEN)?.let(DeepLinkHandler::isValidToken) != true) {
            Log.e(TAG, "Started without a valid room token")
            finish()
            return
        }
        initialUser = setUpBoundUserOrFinish() ?: return
        registerAttachmentPreviewResultListener()
        // The request of the media viewer comes from the intent only on a fresh start. When the activity is restored
        // (rotation, process death) the system hands over the original intent again, which must not run it twice:
        // then only what was saved, i.e. not yet run, counts.
        pendingMediaRequest = if (savedInstanceState == null) {
            readMediaRequest(intent)
        } else {
            MediaViewerChatRequest.parse(
                savedInstanceState.getString(MediaViewerChatRequest.KEY_ACTION),
                savedInstanceState.getLong(MediaViewerChatRequest.KEY_MESSAGE_ID),
                savedInstanceState.getString(MediaViewerChatRequest.KEY_LOCAL_PATH)
            )
        }

        chatAudioPlayer = ChatAudioPlayer(this, chatAudioStore, lifecycleScope)
        lifecycle.addObserver(chatAudioPlayer)

        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        keepContentOutOfDisplayCutout()

        setupChatToolbarView()
        setupChatEmptyStateView()
        setupTypingIndicatorView()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            ViewCompat.setOnApplyWindowInsetsListener(binding.chatContainer) { view, insets ->
                val systemBarInsets = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout()
                )
                val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())

                val isKeyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
                val bottomPadding = if (isKeyboardVisible) imeInsets.bottom else systemBarInsets.bottom

                view.setPadding(
                    systemBarInsets.left,
                    systemBarInsets.top,
                    systemBarInsets.right,
                    bottomPadding
                )
                WindowInsetsCompat.CONSUMED
            }
        } else {
            colorizeStatusBar()
            colorizeNavigationBar()
        }

        conversationInfoViewModel = ViewModelProvider(this, viewModelFactory)[ConversationInfoViewModel::class.java]

        setChatListContent()

        setPinnedMessageContent()

        setAudioPlayerBarContent()

        setUpcomingEventContent()

        binding.chatOverflowContainer.viewTreeObserver.addOnGlobalLayoutListener {
            overflowContainerHeightPx.intValue = binding.chatOverflowContainer.height
        }

        initialUser.userId?.let {
            voiceMessageSpeed.value = chatAudioSpeeds.speedFor(it, ChatAudioKind.VOICE_MESSAGE)
            chatAudioSpeeds.speedFlow(it, ChatAudioKind.VOICE_MESSAGE)
                .onEach { speed -> voiceMessageSpeed.value = speed }
                .launchIn(lifecycleScope)
        }
        handleIntent(intent)
        isSharedTextTaken = savedInstanceState?.getBoolean(KEY_SHARED_TEXT_TAKEN) == true
        areSharedFilesTaken = savedInstanceState?.getBoolean(KEY_SHARED_FILES_TAKEN) == true
        if (isSharedTextTaken) sharedText = ""
        if (areSharedFilesTaken) sharedFilePaths = emptyList()
        chatViewModel.initData()
        voiceRecordingInterrupter.register()
        if (sharedText.isNotEmpty()) {
            chatViewModel.messageDraft.messageText = sharedText
            chatViewModel.saveMessageDraft()
            isSharedTextTaken = true
        }

        conversationThreadId?.let {
            val threadUrl = ApiUtils.getUrlForThread(
                version = 1,
                baseUrl = conversationUser.baseUrl,
                token = roomToken,
                threadId = it.toInt()
            )
            chatViewModel.getThread(conversationUser.getCredentials(), threadUrl)
        }

        chatMessageInput = ChatMessageInput(this, hasSharedText = sharedText.isNotEmpty())
        messageInputViewModel.setData(chatViewModel.getChatRepository())
        messageInputViewModel.onTemporaryMessageAdded = chatViewModel::registerSendSequence
        if (savedInstanceState == null) {
            sendForwardedMessages()
        }

        initObservers()
        chatMessageInput.start()
        setupMessageInputView()
        resumeRecordingAfterRecreation()

        openPendingTargetMessage()

        pickMultipleMedia = registerForActivityResult(
            ActivityResultContracts.PickMultipleVisualMedia(MAX_AMOUNT_MEDIA_FILE_PICKER)
        ) { uris ->
            if (uris.isNotEmpty()) {
                onChooseFileResult(uris)
            }
        }

        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)
    }

    private fun setUpcomingEventContent() {
        chatViewModel.upcomingEventViewState.observe(this) { state ->
            if (state is ChatViewModel.UpcomingEventUIState.Error) {
                Log.e(TAG, "Error fetching upcoming events", state.exception)
            }
            upcomingEventUiState.value = state
        }
        binding.upcomingEventComposeView.setContent {
            MaterialTheme(colorScheme = viewThemeUtils.getColorScheme(this@ChatActivity)) {
                val uiState = upcomingEventUiState.value
                val successState = uiState as? ChatViewModel.UpcomingEventUIState.Success
                val event = successState?.event
                val hiddenEventKey = event?.let { "${it.uri}${it.start}${it.summary}" }
                if (event != null && hiddenEventKey != chatViewModel.hiddenUpcomingEvent) {
                    UpcomingEventView(
                        event = event,
                        viewThemeUtils = viewThemeUtils,
                        onDismiss = {
                            upcomingEventUiState.value = ChatViewModel.UpcomingEventUIState.None
                            chatViewModel.saveHiddenUpcomingEvent(hiddenEventKey!!)
                            Snackbar.make(binding.root, R.string.nc_upcoming_event_dismissed, Snackbar.LENGTH_LONG)
                                .show()
                        }
                    )
                }
            }
        }
    }

    private fun setPinnedMessageContent() {
        binding.pinnedMessageComposeView.setContent {
            MaterialTheme(colorScheme = viewThemeUtils.getColorScheme(this@ChatActivity)) {
                CompositionLocalProvider(LocalViewThemeUtils provides viewThemeUtils) {
                    val uiState by chatViewModel.uiState.collectAsStateWithLifecycle()
                    val pinnedMessage = uiState.pinnedMessage
                    binding.pinnedMessageContainer.visibility = if (pinnedMessage != null) View.VISIBLE else View.GONE
                    if (pinnedMessage != null) {
                        PinnedMessageView(
                            message = pinnedMessage,
                            user = conversationUser,
                            viewThemeUtils = viewThemeUtils,
                            currentConversation = uiState.conversation,
                            scrollToMessageWithIdWithOffset = { messageId ->
                                chatViewModel.jumpToQuotedMessage(messageId.toLong())
                            },
                            hidePinnedMessage = ::hidePinnedMessage,
                            unPinMessage = ::unPinMessage
                        )
                    }
                }
            }
        }
    }

    private var chatListState: LazyListState? = null

    fun requestScrollToNewestMessage() {
        val listState = chatListState
        val composeScope = chatListComposeScope

        if (listState != null && composeScope != null) {
            pendingScrollToNewestMessage = false
            chatViewModel.switchToDefaultMode()
            composeScope.launch {
                listState.scrollToItem(0)
            }
        } else {
            pendingScrollToNewestMessage = true
        }
    }

    private fun scrollToMessageById(messageId: Long, logMiss: Boolean = true): Boolean {
        val items = chatViewModel.uiState.value.items
        val targetIndex = items.indexOfFirst { it.containsMessage(messageId.toInt()) }
        val listState = chatListState
        val composeScope = chatListComposeScope
        val isReadyToScroll = targetIndex >= 0 && listState != null && composeScope != null

        if (isReadyToScroll) {
            logSearchNavigation("scroll hit messageId=$messageId index=$targetIndex")
            centerSelectedMessageJob?.cancel()
            val readyListState = requireNotNull(listState)
            val readyComposeScope = requireNotNull(composeScope)
            centerSelectedMessageJob = readyComposeScope.launch {
                stabilizeHighlightedMessagePosition(
                    listState = readyListState,
                    messageId = messageId,
                    initialIndex = targetIndex
                )
            }
        } else if (targetIndex >= 0 && listState != null) {
            if (logMiss) {
                logSearchNavigation("scroll miss messageId=$messageId reason=composeScope-null")
            }
        } else if (targetIndex >= 0) {
            if (logMiss) {
                logSearchNavigation("scroll miss messageId=$messageId reason=listState-null")
            }
        } else if (logMiss) {
            logSearchNavigation("scroll miss messageId=$messageId items=${items.size}")
        }

        return isReadyToScroll
    }

    private suspend fun centerItemInViewportIfVisible(listState: LazyListState, index: Int) {
        val layoutInfo = listState.layoutInfo
        val target = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
        val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
        val itemCenter = target.offset + (target.size / 2f)
        val distanceToCenter = itemCenter - viewportCenter

        if (abs(distanceToCenter) > SEARCH_CENTER_TOLERANCE_PX) {
            listState.scrollBy(distanceToCenter)
        }
    }

    private suspend fun stabilizeHighlightedMessagePosition(
        listState: LazyListState,
        messageId: Long,
        initialIndex: Int
    ) {
        var targetIndex = initialIndex
        repeat(SEARCH_CENTER_STABILIZE_ATTEMPTS) { attempt ->
            if (chatViewModel.uiState.value.highlightedMessageId != messageId.toInt()) {
                return
            }

            if (targetIndex < 0) {
                return
            }

            val isVisible = listState.layoutInfo.visibleItemsInfo.any { it.index == targetIndex }
            if (!isVisible) {
                listState.scrollToItem(index = targetIndex)
            }
            centerItemInViewportIfVisible(listState, targetIndex)

            if (attempt < SEARCH_CENTER_STABILIZE_ATTEMPTS - 1) {
                delay(SEARCH_CENTER_STABILIZE_DELAY_MS)
                targetIndex = chatViewModel.uiState.value.items.indexOfFirst { it.containsMessage(messageId.toInt()) }
            }
        }
    }

    private fun schedulePendingHighlightRetry(messageId: Long) {
        pendingHighlightRetryJob?.cancel()
        pendingHighlightRetryJob = lifecycleScope.launch {
            repeat(SEARCH_PENDING_SCROLL_RETRY_MAX) { attempt ->
                if (pendingHighlightedMessageId != messageId) {
                    return@launch
                }

                if (scrollToMessageById(messageId, logMiss = false)) {
                    logSearchNavigation("pending retry resolved messageId=$messageId attempt=${attempt + 1}")
                    pendingHighlightedMessageId = null
                    return@launch
                }

                delay(SEARCH_PENDING_SCROLL_RETRY_DELAY_MS)
            }

            if (pendingHighlightedMessageId == messageId) {
                logSearchNavigation("pending retry timeout messageId=$messageId")
            }
        }
    }

    private fun setChatListContent() {
        binding.messagesListViewCompose.setContent {
            MaterialTheme(colorScheme = viewThemeUtils.getColorScheme(this@ChatActivity)) {
                val uiState by chatViewModel.uiState.collectAsStateWithLifecycle()
                val chatMode by chatViewModel.chatMode.collectAsStateWithLifecycle()
                val participantPermissions by participantPermissionsFlow.collectAsStateWithLifecycle()
                currentConversation = uiState.conversation

                LaunchedEffect(uiState.isInLobby, uiState.conversation?.lobbyTimer, uiState.conversation?.description) {
                    if (uiState.isInLobby) {
                        binding.messagesListViewCompose.visibility = View.GONE
                        showLobbyView()
                    } else {
                        binding.messagesListViewCompose.visibility = View.VISIBLE
                        binding.chatEmptyStateComposeView.visibility = View.GONE
                        binding.typingIndicatorComposeView.visibility = View.VISIBLE
                        chatEmptyStateType.value = null
                        if (participantPermissions != null) {
                            checkShowMessageInputView()
                        }
                    }
                }

                val listState = rememberLazyListState()
                val composeScope = rememberCoroutineScope()
                SideEffect {
                    chatListState = listState
                    chatListComposeScope = composeScope
                    if (pendingScrollToNewestMessage) {
                        requestScrollToNewestMessage()
                    }
                }

                SideEffect { chatListState = listState }

                val uploadProgressMap by chatViewModel.uploadProgressMap.collectAsStateWithLifecycle()
                val uploadedLocalPreviewMap by chatViewModel.uploadedLocalPreviewMap.collectAsStateWithLifecycle()

                CompositionLocalProvider(
                    LocalViewThemeUtils provides viewThemeUtils,
                    LocalMessageUtils provides messageUtils,
                    LocalOpenGraphFetcher provides { url -> chatViewModel.fetchOpenGraph(url) },
                    LocalUploadProgressProvider provides { refId -> uploadProgressMap[refId] },
                    LocalUploadedLocalPreviewProvider provides { refId -> uploadedLocalPreviewMap[refId] },
                    LocalChatAudioUi provides chatAudioUi
                ) {
                    val isOneToOneConversation = uiState.isOneToOneConversation

                    // list of the file ids of messages being downloaded
                    val downloadingFileState = remember { mutableStateOf(listOf<String>()) }

                    // openWhenDownloaded is a derived boolean state of the visible chat message list on the condition
                    // that if any of the messages that are present contain a fileId that is within downloadingFileState
                    val openWhenDownloadState = remember { mutableStateOf(false) }

                    val visibleIds = listState.visibleItemsWithThreshold()
                    LaunchedEffect(visibleIds, downloadingFileState.value) {
                        openWhenDownloadState.value = (downloadingFileState.value.intersect(visibleIds).isNotEmpty())
                    }

                    val overflowHeightDp = with(LocalDensity.current) {
                        overflowContainerHeightPx.intValue.toDp()
                    }
                    val selectedMessageIds by chatViewModel.messageSelection.ids.collectAsStateWithLifecycle()
                    ChatView(
                        state = ChatViewState(
                            chatItems = uiState.items,
                            isOneToOneConversation = isOneToOneConversation,
                            conversationThreadId = conversationThreadId,
                            chatMode = chatMode,
                            highlightedMessageId = uiState.highlightedMessageId,
                            highlightedSearchTerm = uiState.highlightedSearchTerm,
                            markedAsUnreadByUser = uiState.markedAsUnreadByUser,
                            hasChatPermission = participantPermissions?.hasChatPermission() == true,
                            downloadingFileState = downloadingFileState.value,
                            stickyHeaderTopOffset = overflowHeightDp,
                            selectedMessageIds = selectedMessageIds
                        ),
                        callbacks = ChatViewCallbacks(
                            onLoadMore = { messageId, direction -> loadMoreMessages(messageId, direction) },
                            onJumpToBottom = { chatViewModel.switchToDefaultMode() },
                            onNewestMessageSeen = { chatViewModel.onNewestMessageSeen(it) },
                            onLoadQuotedMessageClick = { messageId -> onLoadQuotedMessage(messageId) },
                            messageCallbacks = ChatMessageCallbacks(
                                onLongClick = { openMessageActionsDialog(it) },
                                onSelectionToggle = { toggleMessageSelection(it) },
                                onSwipeReply = { handleSwipeToReply(it) },
                                onFileClick = { downloadAndOpenFile(it, openWhenDownloadState, downloadingFileState) },
                                onPollClick = { pollId, pollName -> openPollDialog(pollId, pollName) },
                                onVoicePlayPauseClick = { onAudioMessageClick(it) },
                                onVoiceSeek = { messageId, progress -> onAudioMessageSeek(messageId, progress) },
                                onVoiceSpeedClick = { onVoiceMessageSpeedClick() },
                                onReactionClick = { messageId, emoji -> handleReactionClick(messageId, emoji) },
                                onReactionLongClick = { messageId -> openReactionsDialog(messageId) },
                                onOpenThreadClick = { messageId -> openThread(messageId.toLong()) },
                                onSystemMessageExpandClick = { messageId ->
                                    chatViewModel.toggleSystemMessageCollapse(messageId)
                                },
                                onAvatarClick = { messageId -> chatViewModel.showProfileSheet(messageId.toLong()) },
                                onCancelUpload = { referenceId -> chatViewModel.cancelUpload(referenceId) }
                            )
                        ),
                        listState = listState
                    )
                }

                val reactionsSheetMessageId by chatViewModel.reactionsSheetMessageId.collectAsStateWithLifecycle()
                val reactionsSheetMessage by produceState<ChatMessage?>(null, reactionsSheetMessageId) {
                    value = reactionsSheetMessageId?.let { id -> chatViewModel.getMessageById(id).first() }
                }
                reactionsSheetMessage?.let { msg ->
                    ShowReactionsModalBottomSheet(
                        chatMessage = msg,
                        user = conversationUser,
                        roomToken = roomToken,
                        hasReactPermission = participantPermissions?.hasReactPermission() == true,
                        ncApiCoroutines = ncApiCoroutines,
                        onDeleteReaction = { emoji -> chatViewModel.deleteReaction(roomToken, msg, emoji) },
                        onDismiss = { chatViewModel.dismissReactionsSheet() }
                    )
                }

                val profileSheetMessageId by chatViewModel.profileSheetMessageId.collectAsStateWithLifecycle()
                val profileSheetMessage by produceState<ChatMessage?>(null, profileSheetMessageId) {
                    value = profileSheetMessageId?.let { id -> chatViewModel.getMessageById(id).first() }
                }
                profileSheetMessage
                    ?.takeIf { it.actorType.equals("users") }
                    ?.let { msg ->
                        val actorId = msg.actorId ?: return@let
                        ProfileModalBottomSheet(
                            actorId = actorId,
                            user = conversationUser,
                            ncApiCoroutines = ncApiCoroutines,
                            onTalkTo = { actorId -> startDirectChat(actorId) },
                            onDismiss = { chatViewModel.dismissProfileSheet() }
                        )
                    }

                val messageActionsMessageId by chatViewModel.messageActionsMessageId.collectAsStateWithLifecycle()
                val messageActionsMessage by produceState<ChatMessage?>(null, messageActionsMessageId) {
                    value = messageActionsMessageId?.let { id -> chatViewModel.getMessageById(id).first() }
                }
                val isOnline by networkMonitor.isOnline.collectAsStateWithLifecycle()
                messageActionsMessage?.let { msg ->
                    if (msg.isTemporary) {
                        val sendingFailed = msg.sendStatus == SendStatus.FAILED
                        TempMessageActionsBottomSheet(
                            showResend = sendingFailed && isOnline,
                            showEdit = sendingFailed || !isOnline,
                            showDelete = sendingFailed || !isOnline,
                            onResend = {
                                chatViewModel.resendMessage(msg)
                            },
                            onEdit = { messageInputViewModel.edit(msg) },
                            onDelete = { chatViewModel.deleteTempMessage(msg) },
                            onCopy = { copyMessage(msg) },
                            onDismiss = { chatViewModel.dismissMessageActions() }
                        )
                    } else if (participantPermissions != null && ::spreedCapabilities.isInitialized) {
                        // The selected message id survives activity recreation in the ViewModel, so the sheet
                        // can be composed before capabilities are loaded. participantPermissions is set together
                        // with spreedCapabilities and triggers recomposition once they are available.
                        MessageActionsBottomSheet(
                            actionsState = actionsStateFor(msg, isOnline),
                            onEmojiClick = { emoji ->
                                if (msg.reactionsSelf?.contains(emoji) == true) {
                                    chatViewModel.deleteReaction(roomToken, msg, emoji)
                                } else {
                                    chatViewModel.addReaction(roomToken, msg, emoji)
                                }
                            },
                            onReply = { replyTo(msg) },
                            onReplyPrivately = { replyPrivately(msg) },
                            onOpenThread = { msg.threadId?.let { openThread(it) } },
                            onSelect = { toggleMessageSelection(msg.jsonMessageId, msg) },
                            onForward = { forwardMessage(msg) },
                            onEdit = { messageInputViewModel.edit(msg) },
                            onCopy = { copyMessage(msg) },
                            onCopyMessageLink = { copyMessageLink(msg) },
                            onMarkAsUnread = { markAsUnread(msg) },
                            onRemind = { remindMeLater(msg) },
                            onPin = { pinMessage(msg) },
                            onUnpin = { unPinMessage(msg) },
                            onTranslate = { translateMessage(msg) },
                            onShareToNote = { shareToNotes(msg) },
                            onShare = {
                                if (msg.getCalculateMessageType() ==
                                    ChatMessage.MessageType.SINGLE_NC_ATTACHMENT_MESSAGE
                                ) {
                                    checkIfSharable(msg)
                                } else {
                                    msg.message?.let { shareMessageText(it) }
                                }
                            },
                            onSave = { checkIfSaveable(msg) },
                            onOpenInFiles = { openInFilesApp(msg) },
                            onDelete = { deleteMessage(msg) },
                            onDismiss = { chatViewModel.dismissMessageActions() }
                        )
                    }
                }

                AttachmentSheetHost()
            }
        }
    }

    private fun onAudioMessageClick(messageId: Int) {
        if (!::initialUser.isInitialized) {
            return
        }
        val voiceMessageLabel = getString(R.string.nc_voice_message)
        val tracks = chatViewModel.uiState.value.items
            .asReversed()
            .mapNotNull { (it as? ChatViewModel.ChatItem.MessageItem)?.uiMessage }
            .mapNotNull { it.toChatAudioTrack(conversationUser, voiceMessageLabel, openThreadId()) }
        val queue = ChatAudioQueue.build(tracks, messageId, { it.key.messageId }, { it.kind })
        if (queue == null) {
            showAudioError(ChatAudioError.UNAVAILABLE)
        } else {
            val speed = speedFor(queue.items[queue.startIndex].kind)
            chatAudioPlayer.playOrPause(queue.items, queue.startIndex, speed.value)
        }
    }

    private fun speedFor(kind: ChatAudioKind): PlaybackSpeed =
        if (kind == ChatAudioKind.VOICE_MESSAGE) {
            voiceMessageSpeed.value
        } else {
            conversationUser.userId?.let { chatAudioSpeeds.speedFor(it, kind) } ?: PlaybackSpeed.NORMAL
        }

    private fun onAudioMessageSeek(messageId: Int, progress: Float) {
        val internalUserId = if (::initialUser.isInitialized) conversationUser.id else null
        internalUserId?.let { chatAudioPlayer.seekTo(ChatAudioKey(it, roomToken, messageId), progress) }
    }

    private fun onVoiceMessageSpeedClick() {
        val nextSpeed = voiceMessageSpeed.value.next()
        voiceMessageSpeed.value = nextSpeed
        if (::initialUser.isInitialized) {
            conversationUser.userId?.let { chatAudioSpeeds.save(it, ChatAudioKind.VOICE_MESSAGE, nextSpeed) }
            conversationUser.id?.let { chatAudioPlayer.setSpeed(it, ChatAudioKind.VOICE_MESSAGE, nextSpeed.value) }
        }
    }

    private fun openAudioMessage(key: ChatAudioKey, threadId: Long?) {
        val isThisRoom = key.roomToken == roomToken &&
            ::initialUser.isInitialized &&
            key.internalUserId == conversationUser.id
        if (isThisRoom && threadId == openThreadId()) {
            chatViewModel.jumpToQuotedMessage(key.messageId.toLong())
        } else {
            startActivity(key.openMessageIntent(this, threadId))
            // The chat of another room replaces this one, so chats don't pile up. A thread and the chat of its room
            // stay, as Back leads from one to the other.
            if (!isThisRoom) finish()
        }
    }

    /** The thread this chat shows, or null if it shows the conversation itself. */
    private fun openThreadId(): Long? = conversationThreadId?.takeIf { it > 0L }

    private fun showAudioError(error: ChatAudioError) {
        val message = when (error) {
            ChatAudioError.NETWORK -> R.string.nc_audio_error_network
            ChatAudioError.UNAVAILABLE -> R.string.nc_audio_error_unavailable
            ChatAudioError.UNSUPPORTED -> R.string.nc_audio_error_unsupported
            ChatAudioError.UNKNOWN -> R.string.nc_audio_error_generic
        }
        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
    }

    private fun setAudioPlayerBarContent() {
        val callbacks = chatAudioPlayerCallbacks(
            player = chatAudioPlayer,
            speeds = chatAudioSpeeds,
            scope = lifecycleScope,
            onOpenMessage = { key, threadId -> openAudioMessage(key, threadId) },
            onSpeedChanged = { key, kind, speed ->
                val isOwnVoiceMessage = kind == ChatAudioKind.VOICE_MESSAGE &&
                    ::initialUser.isInitialized &&
                    key.internalUserId == conversationUser.id
                if (isOwnVoiceMessage) {
                    voiceMessageSpeed.value = speed
                }
            }
        )
        binding.audioPlayerBarComposeView.setContent {
            MaterialTheme(colorScheme = viewThemeUtils.getColorScheme(this@ChatActivity)) {
                val state by chatAudioPlayer.state.collectAsStateWithLifecycle()
                ChatAudioPlayerHost(state = state, callbacks = callbacks)
            }
        }
    }

    @Composable
    private fun LazyListState.visibleItemsWithThreshold(): List<String> =
        remember(this) {
            derivedStateOf {
                val visibleItemsInfo = layoutInfo.visibleItemsInfo
                if (layoutInfo.totalItemsCount == 0) {
                    emptyList()
                } else {
                    visibleItemsInfo.mapNotNull { it.key as? String }
                }
            }
        }.value.mapNotNull { key ->
            val messageItem = chatViewModel.uiState.collectAsState().value.items.firstOrNull { it.stableKey() == key }
            val message = messageItem?.messageOrNull()
            var result: String? = null
            message?.let {
                if (message.messageParameters.isNotEmpty()) {
                    val normalizedParameters = HashMap<String?, HashMap<String?, String?>>(
                        message.messageParameters.mapValues { (_, params) -> HashMap(params) }
                    )
                    val fileParameters = FileParameters(normalizedParameters)
                    result = fileParameters.id
                }
            }

            result
        }

    private fun onLoadQuotedMessage(messageId: Int) {
        chatViewModel.jumpToQuotedMessage(messageId.toLong())
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun startDirectChat(actorId: String) {
        lifecycleScope.launch {
            try {
                val user = conversationUser
                val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, 1))
                val retrofitBucket = ApiUtils.getRetrofitBucketForCreateRoom(
                    version = apiVersion,
                    baseUrl = user.baseUrl!!,
                    roomType = ROOM_TYPE_ONE_TO_ONE,
                    invite = actorId
                )
                val roomOverall = ncApiCoroutines.createRoom(
                    ApiUtils.getCredentials(user.username, user.token),
                    retrofitBucket.url,
                    retrofitBucket.queryMap
                )
                val chatIntent = createIntent(this@ChatActivity, user.id!!, roomOverall.ocs!!.data!!.token)
                chatIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                startActivity(chatIntent)
            } catch (e: Exception) {
                logger.e(TAG, "Failed to start direct chat with $actorId", e)
                Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    fun downloadAndOpenFile(
        messageId: Int,
        openWhenDownloadState: MutableState<Boolean>,
        downloadState: MutableState<List<String>>
    ) {
        lifecycleScope.launch {
            val chatMessage = chatViewModel.getMessageById(messageId.toLong()).first()
            val mimetype = chatMessage.fileParameters.mimetype
            val fileViewerUtils = FileViewerUtils(this@ChatActivity, conversationUser)

            val isViewableMedia = mimetype.startsWith(Mimetype.IMAGE_PREFIX) ||
                mimetype.startsWith(Mimetype.VIDEO_PREFIX)
            val seedItems = if (isViewableMedia) {
                chatViewModel.mediaViewerSeed().flatMap { it.items }.capSeedAroundMessage(messageId.toLong())
            } else {
                emptyList()
            }

            if (isViewableMedia && seedItems.any { it.messageId == messageId.toLong() }) {
                startActivity(
                    MediaViewerActivity.newIntent(
                        this@ChatActivity,
                        conversationUserId,
                        roomToken,
                        seedItems,
                        messageId.toLong()
                    )
                )
            } else {
                fileViewerUtils.openFile(chatMessage, openWhenDownloadState, downloadState)
            }
        }
    }

    fun openPollDialog(pollId: String, pollName: String) {
        val isOwnerOrModerator = ConversationUtils.isParticipantOwnerOrModerator(currentConversation!!)
        PollMainDialogFragment
            .newInstance(conversationUser!!, roomToken, isOwnerOrModerator, pollId, pollName)
            .show(supportFragmentManager, "PollMainDialogFragment")
    }

    private fun handleReactionClick(messageId: Int, emoji: String) {
        lifecycleScope.launch {
            val chatMessage = chatViewModel.getMessageById(messageId.toLong()).first()
            onClickReaction(chatMessage, emoji)
        }
    }

    private fun openReactionsDialog(messageId: Int) {
        chatViewModel.showReactionsSheet(messageId.toLong())
    }

    private fun setupMessageInputView() {
        binding.messageInputComposeView.setContent {
            MaterialTheme(colorScheme = viewThemeUtils.getColorScheme(this@ChatActivity)) {
                CompositionLocalProvider(LocalViewThemeUtils provides viewThemeUtils) {
                    if (isMessageInputLoaded) {
                        chatMessageInput.Content()
                    }
                }
            }
        }
    }

    fun showSnackbar(@StringRes message: Int, duration: SnackbarDuration = SnackbarDuration.Long) {
        showSnackbar(getString(message), duration)
    }

    fun showSnackbar(message: String, duration: SnackbarDuration = SnackbarDuration.Long) {
        val length = if (duration == SnackbarDuration.Short) Snackbar.LENGTH_SHORT else Snackbar.LENGTH_LONG
        Snackbar.make(binding.root, message, length).show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val newUserId = intent.getLongExtra(KEY_INTERNAL_USER_ID, conversationUserId)
        if (newUserId != conversationUserId) {
            // A chat instance is bound to one account, so open a fresh instance for the other one.
            intent.removeFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            finish()
            startActivity(intent)
            return
        }
        val extras: Bundle? = intent.extras

        val requestedRoomSwitch = extras?.getBoolean(KEY_SWITCH_TO_ROOM, false) == true

        if (requestedRoomSwitch) {
            val newRoomToken = extras?.getString(KEY_ROOM_TOKEN).orEmpty()
            val startCallAfterRoomSwitch = extras?.getBoolean(KEY_START_CALL_AFTER_ROOM_SWITCH, false) == true
            val isVoiceOnlyCall = extras?.getBoolean(KEY_CALL_VOICE_ONLY, false) == true

            if (newRoomToken != roomToken && DeepLinkHandler.isValidToken(newRoomToken)) {
                switchToRoom(newRoomToken, startCallAfterRoomSwitch, isVoiceOnlyCall)
            }
        } else if (isForOtherRoom(extras)) {
            // e.g. back from the media viewer to a chat which is not the one underneath: open it as a new chat
            intent.removeFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(intent)
        } else {
            handleIntent(intent)
            readMediaRequest(intent)?.let { pendingMediaRequest = it }
            applyIntentTargetsToJoinedRoom()
        }
    }

    /** Sends every forwarded message on its own, in chat order; the send queue keeps that order. */
    private fun sendForwardedMessages() {
        val user = conversationUser ?: return
        if (forwardedTexts.isNotEmpty()) {
            // like a typed message: the own messages don't get the unread marker
            chatViewModel.onMessageSent()
        }
        forwardedTexts.forEach { text ->
            messageInputViewModel.sendChatMessage(
                userId = user.id!!,
                roomToken = roomToken,
                message = text,
                displayName = user.displayName ?: "",
                replyTo = 0,
                sendWithoutNotification = false,
                threadTitle = null
            )
        }
        forwardedTexts = emptyList()
    }

    /** Scrolls to the message the intent asked for (a search hit, "show in chat"), once. */
    private fun openPendingTargetMessage() {
        pendingTargetMessageId?.let { messageId ->
            lifecycleScope.launch {
                chatViewModel.openMessageFromGlobalSearch(
                    messageId = messageId,
                    threadId = pendingTargetThreadId,
                    searchQuery = pendingTargetSearchQuery
                )
            }
            pendingTargetMessageId = null
            pendingTargetThreadId = null
            pendingTargetSearchQuery = null
        }
    }

    private fun isForOtherRoom(extras: Bundle?): Boolean {
        val requestedToken = extras?.getString(KEY_ROOM_TOKEN)
        return requestedToken != null && requestedToken != roomToken
    }

    /**
     * An intent for the chat which is already open: scrolls to the message it names and runs the request of the media
     * viewer, but only when the conversation is already loaded. Otherwise both stay pending and are run when the
     * joined-room state arrives.
     */
    private fun applyIntentTargetsToJoinedRoom() {
        if (currentConversation == null) {
            return
        }
        openPendingTargetMessage()
        runPendingMediaRequest()
    }

    private fun handleIntent(intent: Intent) {
        val extras: Bundle? = intent.extras
        forwardedTexts = extras?.getStringArrayList(BundleKeys.KEY_SHARED_MSG_TEXTS).orEmpty()
        intent.removeExtra(BundleKeys.KEY_SHARED_MSG_TEXTS)

        openedViaNotification = extras?.getBoolean(KEY_OPENED_VIA_NOTIFICATION) ?: false

        sharedText = extras?.getString(BundleKeys.KEY_SHARED_TEXT).orEmpty()
        // Checked by the conversation list, the only screen that shares files to the chat, and again here, so a screen
        // that passes on shared files without that check can't make the attachment preview upload another file.
        sharedFilePaths = extras?.getStringArrayList(BundleKeys.KEY_SHARED_FILE_PATHS)
            ?.filter { FileUtils.isTrustedShareUri(it.toUri(), this) }
            ?: emptyList()

        Log.d(TAG, "   roomToken = $roomToken")
        if (roomToken.isEmpty()) {
            Log.d(TAG, "   roomToken was null or empty!")
        }

        roomPassword = extras?.getString(BundleKeys.KEY_CONVERSATION_PASSWORD).orEmpty()

        credentials = if (conversationUser?.userId == "?") {
            null
        } else {
            ApiUtils.getCredentials(conversationUser!!.username, conversationUser!!.token)
        }

        startCallFromRoomSwitch = extras?.getBoolean(KEY_START_CALL_AFTER_ROOM_SWITCH, false) == true

        voiceOnly = extras?.getBoolean(KEY_CALL_VOICE_ONLY, false) == true

        pendingTargetMessageId = extras?.getString(BundleKeys.KEY_MESSAGE_ID)?.toLongOrNull()?.takeIf { it > 0L }
            ?: extras?.getLong(BundleKeys.KEY_MESSAGE_ID)?.takeIf { it > 0L }
        pendingTargetThreadId = extras?.getString(KEY_THREAD_ID)?.toLongOrNull()?.takeIf { it > 0L }
            ?: extras?.getLong(KEY_THREAD_ID)?.takeIf { it > 0L }
        pendingTargetSearchQuery = extras?.getString(BundleKeys.KEY_SEARCH_QUERY)
    }

    /** The request of the media viewer in [source], if any; removes it from the intent so it is read only once. */
    private fun readMediaRequest(source: Intent): MediaViewerChatRequest? {
        val extras = source.extras
        val request = MediaViewerChatRequest.parse(
            actionName = extras?.getString(MediaViewerChatRequest.KEY_ACTION),
            messageId = extras?.getLong(MediaViewerChatRequest.KEY_MESSAGE_ID) ?: 0L,
            localPath = extras?.getString(MediaViewerChatRequest.KEY_LOCAL_PATH)
        )
        source.removeExtra(MediaViewerChatRequest.KEY_ACTION)
        return request
    }

    override fun onStart() {
        super.onStart()
        active = true
        orientationTracker.enable()
        this.lifecycle.addObserver(chatViewModel)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (isChangingConfigurations) {
            chatViewModel.handleOrientationChange()
        }
        outState.putBoolean(KEY_SHARED_TEXT_TAKEN, isSharedTextTaken)
        outState.putBoolean(KEY_SHARED_FILES_TAKEN, areSharedFilesTaken)
        pendingMediaRequest?.let {
            outState.putString(MediaViewerChatRequest.KEY_ACTION, it.action.name)
            outState.putLong(MediaViewerChatRequest.KEY_MESSAGE_ID, it.messageId)
            outState.putString(MediaViewerChatRequest.KEY_LOCAL_PATH, it.localPath)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        val changingConfigurations = isChangingConfigurations
        super.onStop()
        active = false
        orientationTracker.disable()
        // reopened on the next start, so that the live camera preview follows the call state of that moment
        attachmentSheetModel = null
        if (!changingConfigurations) {
            // the user leaves the chat: a video recording must not go on with camera and microphone
            chatViewModel.activeVideoMessageRecorder?.cancel()
        }
        this.lifecycle.removeObserver(chatViewModel)
    }

    @OptIn(FlowPreview::class)
    @SuppressLint("SetTextI18n", "ResourceAsColor")
    @Suppress("LongMethod")
    private fun initObservers() {
        data class SearchObserverState(
            val selectedIndex: Int,
            val resultsCount: Int,
            val hasError: Boolean,
            val isLoading: Boolean
        )

        Log.d(TAG, "initObservers Called")

        lifecycleScope.launch {
            chatViewModel.chatMode.collectLatest { mode ->
                val inSearchMode = mode == ChatViewModel.ChatMode.SEARCH_MODE
                updateToolbarForSearchMode(inSearchMode)
                updateSearchLoadingIndicator(
                    isLoading = inSearchMode && chatViewModel.searchUiState.value.isLoading
                )
            }
        }

        lifecycleScope.launch {
            chatViewModel.searchUiState
                .map {
                    SearchObserverState(
                        selectedIndex = it.selectedIndex,
                        resultsCount = it.results.size,
                        hasError = it.error,
                        isLoading = it.isLoading
                    )
                }
                .distinctUntilChanged()
                .collectLatest { state ->
                    val inSearchMode = chatViewModel.chatMode.value == ChatViewModel.ChatMode.SEARCH_MODE
                    updateSearchLoadingIndicator(
                        isLoading = inSearchMode && state.isLoading
                    )
                    if (inSearchMode && state.hasError) {
                        logger.e(TAG, "Error while searching messages")
                        Toast.makeText(this@ChatActivity, R.string.nc_common_error_sorry, Toast.LENGTH_SHORT).show()
                    }
                }
        }

        lifecycleScope.launch {
            chatViewModel.isLoadingFlow.collectLatest { isLoading ->
                updateSearchLoadingIndicator(isLoading)
            }
        }

        lifecycleScope.launch {
            chatViewModel.reactionFailures.collect { operation ->
                val message = when (operation) {
                    ChatViewModel.ReactionOperation.ADD -> R.string.reaction_add_failed
                    ChatViewModel.ReactionOperation.DELETE -> R.string.reaction_delete_failed
                }
                Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
            }
        }

        lifecycleScope.launch {
            messageInputViewModel.sendFailures.collect {
                Toast.makeText(this@ChatActivity, R.string.nc_common_error_sorry, Toast.LENGTH_LONG).show()
            }
        }

        lifecycleScope.launch {
            chatViewModel.actionFailures.collect { message ->
                Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
            }
        }

        lifecycleScope.launch {
            chatViewModel.noMoreSearchResults.collect {
                val inSearchMode = chatViewModel.chatMode.value == ChatViewModel.ChatMode.SEARCH_MODE
                val now = System.currentTimeMillis()
                if (inSearchMode && now - lastNoMoreResultsToastTime >= NO_MORE_RESULTS_TOAST_THROTTLE_MS) {
                    lastNoMoreResultsToastTime = now
                    Toast.makeText(
                        this@ChatActivity,
                        R.string.message_search_no_more_results,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        lifecycleScope.launch {
            chatViewModel.uiState.collectLatest { state ->
                val nonce = state.highlightTriggerNonce
                val messageId = state.highlightedMessageId
                if (nonce != null && messageId != null && nonce != lastHandledHighlightNonce) {
                    lastHandledHighlightNonce = nonce
                    val wasScrolled = scrollToMessageById(messageId.toLong())
                    pendingHighlightedMessageId = if (wasScrolled) null else messageId.toLong()
                    if (!wasScrolled) {
                        schedulePendingHighlightRetry(messageId.toLong())
                    }
                    logSearchNavigation(
                        "highlight nonce=$nonce messageId=$messageId wasScrolled=$wasScrolled " +
                            "pending=$pendingHighlightedMessageId"
                    )
                }

                pendingHighlightedMessageId?.let { pendingMessageId ->
                    if (scrollToMessageById(pendingMessageId)) {
                        logSearchNavigation("pending resolved messageId=$pendingMessageId")
                        pendingHighlightedMessageId = null
                        pendingHighlightRetryJob?.cancel()
                    }
                }
            }
        }

        chatViewModel.getCapabilitiesViewState.observe(this) { state ->
            when (state) {
                is ChatViewModel.GetCapabilitiesUpdateState -> {
                    if (currentConversation != null) {
                        spreedCapabilities = state.spreedCapabilities
                        chatApiVersion = ApiUtils.getChatApiVersion(spreedCapabilities, intArrayOf(1))
                        _participantPermissionsFlow.value =
                            ParticipantPermissions(spreedCapabilities, currentConversation!!)

                        updateToolbarState()
                        updateRoomTimerHandler()
                    } else {
                        Log.w(
                            TAG,
                            "currentConversation was null in observer ChatViewModel.GetCapabilitiesUpdateState"
                        )
                    }
                }

                is ChatViewModel.GetCapabilitiesInitialLoadState -> {
                    isInitialLoadDone = true
                    spreedCapabilities = state.spreedCapabilities
                    currentConversation = state.conversationModel
                    chatApiVersion = ApiUtils.getChatApiVersion(spreedCapabilities, intArrayOf(1))
                    _participantPermissionsFlow.value =
                        ParticipantPermissions(spreedCapabilities, state.conversationModel!!)
                    isMessageInputLoaded = true

                    if (isScreenResumed) {
                        ensureJoined()
                    }

                    sendSharedFiles()

                    // a video result which waited for the conversation and the capabilities of this activity
                    chatViewModel.activeVideoMessageRecorder?.takeIf { it.hasPendingResult }?.let {
                        attachVideoRecorder(it)
                    }

                    // "show in chat" for a chat which was open before its conversation was loaded
                    openPendingTargetMessage()
                    runPendingMediaRequest()

                    updateToolbarState()
                    refreshConversationExtras(state.conversationModel)

                    if (state.conversationModel.objectType == ConversationEnums.ObjectType.EVENT &&
                        hasSpreedFeatureCapability(
                            conversationUser?.capabilities!!.spreedCapability!!,
                            SpreedFeatures.UNBIND_CONVERSATION
                        )
                    ) {
                        val eventEndTimeStamp =
                            state.conversationModel?.objectId
                                ?.split("#")
                                ?.getOrNull(1)
                                ?.toLongOrNull()
                        val currentTimeStamp = (System.currentTimeMillis() / ONE_SECOND_IN_MILLIS).toLong()
                        val retentionPeriod = retentionOfEventRooms(spreedCapabilities)
                        val isPastEvent = eventEndTimeStamp?.let { it < currentTimeStamp }
                        if (isPastEvent == true && retentionPeriod != 0) {
                            showConversationDeletionWarning(retentionPeriod)
                        }
                    }

                    val initialSystemMessage = state.conversationModel.lastMessage?.systemMessageType
                    maybeShowCallEndedDeletionWarning(
                        ConversationEnums.ObjectType.PHONE_TEMPORARY,
                        initialSystemMessage
                    )
                    maybeShowCallEndedDeletionWarning(
                        ConversationEnums.ObjectType.INSTANT_MEETING,
                        initialSystemMessage
                    )
                    maybeShowCallEndedDeletionWarning(
                        ConversationEnums.ObjectType.CLASSIFIED,
                        initialSystemMessage
                    )

                    updateRoomTimerHandler(MILLIS_250)
                }

                is ChatViewModel.GetCapabilitiesErrorState -> {
                    logger.e(TAG, "Failed to get capabilities")
                    Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                }

                else -> {}
            }
        }

        lifecycleScope.launch {
            chatViewModel.callEndedSystemMessage.collect { systemMessage ->
                maybeShowCallEndedDeletionWarning(ConversationEnums.ObjectType.PHONE_TEMPORARY, systemMessage)
                maybeShowCallEndedDeletionWarning(ConversationEnums.ObjectType.INSTANT_MEETING, systemMessage)
                maybeShowCallEndedDeletionWarning(ConversationEnums.ObjectType.CLASSIFIED, systemMessage)
            }
        }

        chatViewModel.joinRoomViewState.observe(this) { state ->
            when (state) {
                is ChatViewModel.JoinRoomSuccessState -> {
                    currentConversation = state.conversationModel
                    sessionIdAfterRoomJoined = currentConversation!!.sessionId
                    ApplicationWideCurrentRoomHolder.getInstance().session = currentConversation!!.sessionId
                    ApplicationWideCurrentRoomHolder.getInstance().currentRoomToken = currentConversation!!.token
                    ApplicationWideCurrentRoomHolder.getInstance().userInRoom = conversationUser

                    logConversationInfos("joinRoomWithPassword#onNext")

                    setupWebsocket()

                    if (currentConversation.checkIfVoiceRoom()) {
                        startACall(false, true)
                    }

                    if (startCallFromRoomSwitch) {
                        startCallFromRoomSwitch = false
                        startACall(voiceOnly, true)
                    }
                }

                is ChatViewModel.JoinRoomErrorState -> {}

                else -> {}
            }
        }

        chatViewModel.leaveRoomViewState.observeForever(leaveRoomObserver)

        messageInputViewModel.sendChatMessageViewState.observe(this) { state ->
            when (state) {
                is MessageInputViewModel.SendChatMessageSuccessState -> {
                    myFirstMessage = state.message
                    removeUnreadMessagesMarker()
                }

                else -> {}
            }
        }

        messageInputViewModel.scheduleChatMessageViewState.observe(this) { state ->
            when (state) {
                is MessageInputViewModel.ScheduleChatMessageSuccessState -> {
                    val scheduledAt = state.scheduledAt
                    val scheduledTimeText = dateUtils.getLocalDateTimeStringFromTimestamp(
                        scheduledAt * DateConstants.SECOND_DIVIDER
                    )
                    chatMessageInput.onScheduledMessageSent()
                    Snackbar.make(
                        binding.root,
                        getString(R.string.nc_message_scheduled_at, scheduledTimeText),
                        Snackbar.LENGTH_LONG
                    ).show()
                    refreshScheduledMessages()
                }

                is MessageInputViewModel.ScheduleChatMessageErrorState -> {
                    logger.e(TAG, "Failed to schedule chat message")
                    Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                }

                else -> {}
            }
        }

        chatViewModel.scheduledMessagesViewState.observe(this) { state ->
            when (state) {
                is ChatViewModel.ScheduledMessagesSuccessState -> {
                    hasScheduledMessages = state.messages.isNotEmpty()
                    chatMessageInput.updateScheduledMessagesAvailability(hasScheduledMessages)
                    updateToolbarState()
                }

                is ChatViewModel.ScheduledMessagesErrorState -> {
                    hasScheduledMessages = false
                    chatMessageInput.updateScheduledMessagesAvailability(false)
                    updateToolbarState()
                }

                else -> {}
            }
        }

        chatViewModel.deleteChatMessageViewState.observe(this) { state ->
            when (state) {
                is ChatViewModel.DeleteChatMessageSuccessState -> {
                    if (state.msg.ocs!!.meta!!.statusCode == HttpURLConnection.HTTP_ACCEPTED) {
                        Snackbar.make(
                            binding.root,
                            R.string.nc_delete_message_leaked_to_matterbridge,
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
                }

                is ChatViewModel.DeleteChatMessageErrorState -> {
                    logger.e(TAG, "Failed to delete chat message")
                    Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                }

                else -> {}
            }
        }

        chatViewModel.createRoomViewState.observe(this) { state ->
            when (state) {
                is ChatViewModel.CreateRoomSuccessState -> {
                    val token = state.roomOverall.ocs!!.data!!.token

                    leaveRoom {
                        val chatIntent = createIntent(context, conversationUserId, token)
                        chatIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        startActivity(chatIntent)
                    }
                }

                is ChatViewModel.CreateRoomErrorState -> {
                    logger.e(TAG, "Failed to create room")
                    Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                }

                else -> {}
            }
        }

        chatAudioPlayer.state
            .map { it.currentKey to it.error }
            .distinctUntilChanged()
            .onEach { (_, error) -> error?.let { showAudioError(it) } }
            .launchIn(lifecycleScope)

        messageInputViewModel.editMessageViewState.observe(this) { state ->
            when (state) {
                is MessageInputViewModel.EditMessageSuccessState -> {
                    when (state.messageEdited.ocs?.meta?.statusCode) {
                        HTTP_BAD_REQUEST -> {
                            Snackbar.make(
                                binding.root,
                                getString(R.string.edit_error_24_hours_old_message),
                                Snackbar.LENGTH_LONG
                            ).show()
                        }

                        HTTP_FORBIDDEN -> {
                            Snackbar.make(
                                binding.root,
                                getString(R.string.conversation_is_read_only),
                                Snackbar.LENGTH_LONG
                            ).show()
                        }

                        HTTP_NOT_FOUND -> {
                            Snackbar.make(
                                binding.root,
                                "Conversation not found",
                                Snackbar.LENGTH_LONG
                            ).show()
                        }
                    }
                }

                is MessageInputViewModel.EditMessageErrorState -> {
                    logger.e(TAG, "Failed to edit message")
                    Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                }

                else -> {}
            }
        }

        chatViewModel.getVoiceRecordingLocked.observe(this) { showContiniousVoiceRecording ->
            if (showContiniousVoiceRecording) {
                binding.voiceRecordingLock.visibility = View.GONE
            }
        }

        // The observer also gets the current value when the activity is recreated: no feedback for that
        var lastRecordingInProgress = chatViewModel.getVoiceRecordingInProgress.value
        chatViewModel.getVoiceRecordingInProgress.observe(this) { voiceRecordingInProgress ->
            if (shouldVibrateOnRecordingChange(lastRecordingInProgress, voiceRecordingInProgress)) {
                VibrationUtils.vibrateShort(context)
            }
            lastRecordingInProgress = voiceRecordingInProgress
            if (voiceRecordingInProgress) {
                chatAudioPlayer.pause()
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            binding.voiceRecordingLock.visibility = if (
                voiceRecordingInProgress &&
                chatViewModel.getVoiceRecordingLocked.value != true
            ) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }

        // the offset is the whole distance, so the last one is right again when the activity is recreated
        chatViewModel.voiceRecordingLockOffset.observe(this) { offset ->
            binding.voiceRecordingLock.translationY = -offset
        }

        chatViewModel.unbindRoomResult.observe(this) { uiState ->
            when (uiState) {
                is ChatViewModel.UnbindRoomUiState.Success -> {
                    binding.conversationDeleteNoticeComposeView.visibility = View.GONE
                    Snackbar.make(
                        binding.root,
                        context.getString(R.string.nc_room_retention),
                        Snackbar.LENGTH_LONG
                    ).show()

                    chatToolbarState = chatToolbarState.copy(showEventMenu = false)
                }

                is ChatViewModel.UnbindRoomUiState.Error -> {
                    logger.e(TAG, "Failed to unbind room: ${uiState.message}")
                    Snackbar.make(
                        binding.root,
                        context.getString(R.string.nc_common_error_sorry),
                        Snackbar.LENGTH_LONG
                    ).show()
                }

                else -> {}
            }
        }

        chatViewModel.outOfOfficeViewState.observe(this) { uiState ->
            when (uiState) {
                is ChatViewModel.OutOfOfficeUIState.Error -> {
                    Log.e(TAG, "Error fetching/ no user absence data", uiState.exception)
                }

                ChatViewModel.OutOfOfficeUIState.None -> {
                }

                is ChatViewModel.OutOfOfficeUIState.Success -> {
                    binding.outOfOfficeComposeView.apply {
                        visibility = View.VISIBLE
                        setContent {
                            MaterialTheme(colorScheme = viewThemeUtils.getColorScheme(this@ChatActivity)) {
                                OutOfOfficeView(
                                    data = OutOfOfficeViewData(
                                        userAbsence = uiState.userAbsence,
                                        displayName = currentConversation?.displayName.orEmpty(),
                                        baseUrl = conversationUser?.baseUrl
                                    ),
                                    viewThemeUtils = viewThemeUtils,
                                    onReplacementClick = {
                                        joinOneToOneConversation(uiState.userAbsence.replacementUserId!!)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        this.lifecycleScope.launch {
            chatViewModel.threadRetrieveState.collect { uiState ->
                when (uiState) {
                    ChatViewModel.ThreadRetrieveUiState.None -> {
                    }

                    is ChatViewModel.ThreadRetrieveUiState.Error -> {
                        logger.e(TAG, "Error when retrieving thread", uiState.exception)
                        Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                    }

                    is ChatViewModel.ThreadRetrieveUiState.Success -> {
                        conversationThreadInfo = uiState.thread
                        updateToolbarState()
                    }
                }
            }
        }

        this.lifecycleScope.launch {
            chatViewModel.cachedThreadReplies.collect { replies ->
                cachedThreadReplies = replies
                updateToolbarState()
            }
        }
    }

    private fun removeUnreadMessagesMarker() {
        chatViewModel.setUnreadMessagesMarker(false)
    }

    private fun retentionPeriodFor(objectType: ConversationEnums.ObjectType): Int =
        when (objectType) {
            ConversationEnums.ObjectType.PHONE_TEMPORARY -> retentionOfSIPRoom(spreedCapabilities)
            ConversationEnums.ObjectType.INSTANT_MEETING -> retentionOfInstantMeetingRoom(spreedCapabilities)
            ConversationEnums.ObjectType.CLASSIFIED -> retentionOfClassifiedRoom(spreedCapabilities)
            else -> 0
        }

    private fun maybeShowCallEndedDeletionWarning(
        objectType: ConversationEnums.ObjectType,
        systemMessage: ChatMessage.SystemMessageType?
    ) {
        val conversation = currentConversation ?: return
        if (conversation.objectType != objectType) {
            return
        }
        if (!hasSpreedFeatureCapability(
                conversationUser?.capabilities!!.spreedCapability!!,
                SpreedFeatures.UNBIND_CONVERSATION
            )
        ) {
            return
        }
        if (systemMessage != ChatMessage.SystemMessageType.CALL_ENDED &&
            systemMessage != ChatMessage.SystemMessageType.CALL_ENDED_EVERYONE
        ) {
            return
        }
        val retentionPeriod = retentionPeriodFor(objectType)
        if (retentionPeriod != 0) {
            showConversationDeletionWarning(retentionPeriod)
        }
    }

    fun showConversationDeletionWarning(retentionPeriod: Int) {
        binding.conversationDeleteNoticeComposeView.apply {
            visibility = View.VISIBLE
            bringToFront()
            setContent {
                MaterialTheme(colorScheme = viewThemeUtils.getColorScheme(this@ChatActivity)) {
                    ConversationDeleteNoticeView(
                        data = ConversationDeleteNoticeViewData(
                            retentionDays = retentionPeriod,
                            isModeratorOrOwner = ConversationUtils.isParticipantOwnerOrModerator(currentConversation!!)
                        ),
                        viewThemeUtils = viewThemeUtils,
                        onDeleteNow = { deleteConversationDialog(context) },
                        onKeep = {
                            chatViewModel.unbindRoom(
                                credentials!!,
                                conversationUser?.baseUrl!!,
                                currentConversation?.token!!
                            )
                        },
                        onDismiss = {
                            binding.conversationDeleteNoticeComposeView.visibility = View.GONE
                        }
                    )
                }
            }
        }
    }

    fun deleteConversationDialog(context: Context) {
        val dialogBuilder = MaterialAlertDialogBuilder(context)
            .setIcon(
                viewThemeUtils.dialog
                    .colorMaterialAlertDialogIcon(context, R.drawable.ic_delete_black_24dp)
            )
            .setTitle(R.string.nc_delete_call)
            .setMessage(R.string.nc_delete_conversation_more)
            .setPositiveButton(R.string.nc_delete) { _, _ ->
                currentConversation?.let { conversation ->
                    deleteConversation(conversation)
                }
            }
            .setNegativeButton(R.string.nc_cancel) { _, _ ->
            }

        viewThemeUtils.dialog
            .colorMaterialAlertDialogBackground(context, dialogBuilder)
        val dialog = dialogBuilder.show()
        viewThemeUtils.platform.colorTextButtons(
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        )
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    override fun onResume() {
        super.onResume()

        logConversationInfos("onResume")

        pullChatMessagesPending = false

        // reset in case a previously started leave failed (success already resets this in leaveRoomObserver)
        isLeavingRoom = false

        webSocketInstance?.getSignalingMessageReceiver()?.addListener(localParticipantMessageListener)
        webSocketInstance?.getSignalingMessageReceiver()?.addListener(conversationMessageListener)

        cancelNotificationsForCurrentConversation()

        chatViewModel.getRoom(roomToken)
        if (hasBeenPaused) {
            refreshRecentThreadsWhenOnline()
        }

        binding.let { viewThemeUtils.material.themeFAB(it.voiceRecordingLock) }

        updateToolbarState()

        isScreenResumed = true
        currentConversation?.takeIf { isInitialLoadDone }?.let { conversation ->
            ensureJoined()
            if (hasBeenPaused) {
                returnToChat(conversation)
            }
        }
    }

    /**
     * Joining the room is the counterpart of leaving it in onPause: once per resume, as soon as the screen is shown
     * and the capabilities are loaded. It does not depend on when the conversation is refreshed.
     */
    private fun ensureJoined() {
        if (isInitialLoadDone && chatViewModel.claimRoomJoin()) {
            joinRoomWithPassword()
        }
    }

    private fun returnToChat(conversation: ConversationModel) {
        sendSharedFiles()
        refreshConversationExtras(conversation)
        updateRoomTimerHandler(MILLIS_250)
    }

    private fun sendSharedFiles() {
        if (sharedFilePaths.isNotEmpty()) {
            onChooseFileResult(sharedFilePaths.map { it.toUri() })
            sharedFilePaths = emptyList()
            // not before, so a chat recreated before its room was loaded still sends them
            areSharedFilesTaken = true
        }
    }

    private fun refreshConversationExtras(conversation: ConversationModel) {
        refreshScheduledMessages()

        if (conversation.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL &&
            conversation.status == "dnd"
        ) {
            conversationUser.let {
                val credentials = ApiUtils.getCredentials(it.username, it.token)
                chatViewModel.outOfOfficeStatusOfUser(credentials!!, it.baseUrl!!, conversation.name)
            }
        }

        conversationUser.let {
            val credentials = ApiUtils.getCredentials(it.username, it.token)
            chatViewModel.fetchUpcomingEvent(credentials!!, it.baseUrl!!, roomToken)
        }
    }

    private fun setupChatToolbarView() {
        binding.chatToolbarComposeView.setContent {
            MaterialTheme(colorScheme = viewThemeUtils.getColorScheme(this@ChatActivity)) {
                CompositionLocalProvider(LocalViewThemeUtils provides viewThemeUtils) {
                    val selectedMessageIds by chatViewModel.messageSelection.ids.collectAsStateWithLifecycle()
                    val isOnline by networkMonitor.isOnline.collectAsStateWithLifecycle()
                    // set together with the capabilities, which decide on the forward as well
                    val participantPermissions by participantPermissionsFlow.collectAsStateWithLifecycle()
                    val recentThreads by chatViewModel.recentThreads.collectAsStateWithLifecycle()
                    val recentThreadItems = remember(recentThreads) {
                        recentThreads.mapNotNull { it.toMenuItem() }.take(MAX_RECENT_THREADS_IN_MENU)
                    }
                    val canForwardSelection by produceState(
                        false,
                        selectedMessageIds,
                        isOnline,
                        participantPermissions
                    ) {
                        value = selectionForwardTextsOrNull(selectedMessageIds, isOnline) != null
                    }
                    val canDeleteSelection by produceState(
                        false,
                        selectedMessageIds,
                        isOnline,
                        participantPermissions
                    ) {
                        value = selectionDeleteIdsOrNull(selectedMessageIds, isOnline) != null
                    }
                    ChatToolbar(
                        state = chatToolbarState.copy(
                            selectedCount = selectedMessageIds.size,
                            canForwardSelection = canForwardSelection,
                            canDeleteSelection = canDeleteSelection,
                            recentThreads = recentThreadItems
                        ),
                        callbacks = ChatToolbarCallbacks(
                            onSelectionClose = { chatViewModel.messageSelection.clear() },
                            onSelectionForward = { forwardSelectedMessages() },
                            onSelectionCopy = { copySelectedMessages() },
                            onSelectionDelete = { deleteSelectedMessages() },
                            onNavigateUp = { navigateUp() },
                            onTitleClick = { showConversationInfoScreen() },
                            onVoiceCall = { startACall(true, false) },
                            onSilentVoiceCall = { startACall(true, true) },
                            onVideoCall = { startACall(false, false) },
                            onSilentVideoCall = { startACall(false, true) },
                            onSearchClose = {
                                chatViewModel.exitSearchMode()
                                chatToolbarState = chatToolbarState.copy(isSearchMode = false, searchQuery = "")
                            },
                            onSearchQueryChange = { query ->
                                chatToolbarState = chatToolbarState.copy(searchQuery = query)
                                chatViewModel.onSearchQueryChanged(query)
                            },
                            onSearchSubmit = {
                                chatViewModel.jumpToSearchSelection()
                            },
                            onSearchPrevious = { chatViewModel.selectNextSearchResult() },
                            onSearchNext = { chatViewModel.selectPreviousSearchResult() },
                            onThreadNotificationLevelChange = { level -> setThreadNotificationLevel(level) },
                            onEventMenu = { showConversationEventMenu(binding.chatToolbarComposeView) },
                            onRecentThreadClick = { threadId -> openThread(threadId) },
                            onShowAllThreads = { openThreadsOverview() }
                        )
                    )
                }
            }
        }
    }

    private fun updateTypingIndicator() {
        val names = typingParticipants.values.map { it.name }
        runOnUiThread { typingParticipantNames = names }
    }

    private fun isTypingStatusEnabled(): Boolean =
        webSocketInstance != null &&
            !CapabilitiesUtil.isTypingStatusPrivate(conversationUser!!)

    fun updateToolbarState() {
        val conversation = currentConversation
        val user = conversationUser
        val isOneToOne = isOneToOneConversation()
        val capabilitiesReady = ::spreedCapabilities.isInitialized

        val isClassified = conversation != null &&
            capabilitiesReady &&
            ConversationUtils.isClassified(conversation, spreedCapabilities)
        chatToolbarState = chatToolbarState.copy(
            title = buildToolbarTitle(conversation),
            subtitle = buildToolbarSubtitle(conversation),
            avatarType = buildAvatarType(conversation),
            avatarUrl = buildAvatarUrl(user, conversation),
            credentials = ApiUtils.getCredentials(user.username, user.token),
            userStatus = if (isOneToOne) conversation?.status else null,
            showVoiceCall = isCallsEnabled(capabilitiesReady, conversation),
            showVideoCall = isCallsEnabled(capabilitiesReady, conversation),
            titleClickable = user.userId != "?" && !chatToolbarState.isSearchMode,
            overflowItems = buildOverflowItems(),
            threadNotificationIcon = buildThreadNotificationIcon(capabilitiesReady),
            showEventMenu = conversation?.objectType == ConversationEnums.ObjectType.EVENT,
            showRecentThreads = capabilitiesReady &&
                hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.THREADS) &&
                !isChatThread(),
            supportsSilentCall = capabilitiesReady &&
                hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.SILENT_CALL) &&
                !isChatThread(),
            isClassified = isClassified
        )
    }

    private fun buildToolbarTitle(conversation: ConversationModel?): String =
        when {
            isChatThread() -> conversationThreadInfo?.thread?.title.orEmpty()
            conversation?.displayName != null -> {
                try {
                    EmojiCompat.get().process(conversation.displayName!! as CharSequence).toString()
                } catch (e: IllegalStateException) {
                    Log.e(TAG, "buildToolbarTitle EmojiCompat processing failed", e)
                    conversation.displayName!!
                }
            }
            else -> ""
        }

    private fun buildAvatarType(conversation: ConversationModel?): ChatToolbarAvatarType =
        when (conversation?.type) {
            ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL,
            ConversationEnums.ConversationType.ROOM_GROUP_CALL,
            ConversationEnums.ConversationType.ROOM_PUBLIC_CALL -> ChatToolbarAvatarType.URL
            ConversationEnums.ConversationType.ROOM_SYSTEM -> ChatToolbarAvatarType.SYSTEM
            ConversationEnums.ConversationType.NOTE_TO_SELF -> ChatToolbarAvatarType.NOTE_TO_SELF
            else -> ChatToolbarAvatarType.NONE
        }

    private fun buildAvatarUrl(user: User?, conversation: ConversationModel?): String? {
        if (user == null || conversation == null) {
            return null
        }
        val isDark = DisplayUtils.isDarkModeOn(this)
        return when (conversation.type) {
            ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL ->
                ApiUtils.getUrlForAvatar(user.baseUrl!!, conversation.name, true, isDark)
            ConversationEnums.ConversationType.ROOM_GROUP_CALL,
            ConversationEnums.ConversationType.ROOM_PUBLIC_CALL ->
                ApiUtils.getUrlForConversationAvatarWithVersion(
                    1,
                    user.baseUrl,
                    conversation.token,
                    isDark,
                    conversation.avatarVersion
                )
            else -> null
        }
    }

    private fun isCallsEnabled(capabilitiesReady: Boolean, conversation: ConversationModel?): Boolean =
        capabilitiesReady &&
            CapabilitiesUtil.isAbleToCall(spreedCapabilities) &&
            !isChatThread() &&
            !ConversationUtils.isNoteToSelfConversation(conversation) &&
            !isReadOnlyConversation() &&
            !shouldShowLobby() &&
            !ConversationUtils.isChannel(conversation, spreedCapabilities)

    private fun isSearchAvailable(capabilitiesReady: Boolean, conversation: ConversationModel?): Boolean =
        capabilitiesReady &&
            networkMonitor.isOnline.value &&
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.UNIFIED_SEARCH) &&
            conversation?.remoteServer.isNullOrEmpty() == true &&
            !isChatThread()

    private fun buildThreadNotificationIcon(capabilitiesReady: Boolean): Int? {
        if (!isChatThread() ||
            !capabilitiesReady ||
            !hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.THREADS)
        ) {
            return null
        }
        return when (conversationThreadInfo?.attendee?.notificationLevel) {
            NOTIFICATION_LEVEL_ALWAYS -> R.drawable.outline_notifications_active_24
            NOTIFICATION_LEVEL_NEVER -> R.drawable.ic_baseline_notifications_off_24
            else -> R.drawable.baseline_notifications_24
        }
    }

    private fun buildToolbarSubtitle(conversation: ConversationModel?): String =
        when {
            isChatThread() -> {
                // The thread endpoint is only asked once when the thread is opened, while the cached messages
                // follow the chat. A thread's reply count only grows, so the higher of both is the current one.
                val count = maxOf(conversationThreadInfo?.thread?.numReplies ?: 0, cachedThreadReplies ?: 0)
                resources.getQuantityString(R.plurals.thread_replies, count, count)
            }
            conversation?.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL -> {
                val icon = conversation.statusIcon.orEmpty()
                val msg = conversation.statusMessage.orEmpty()
                "$icon$msg"
            }
            conversation?.type == ConversationEnums.ConversationType.ROOM_GROUP_CALL ||
                conversation?.type == ConversationEnums.ConversationType.ROOM_PUBLIC_CALL ->
                conversation.description.orEmpty()
            else -> ""
        }

    private fun buildOverflowItems(): List<MenuItemData> {
        val items = mutableListOf<MenuItemData>()
        val isThread = isChatThread()
        val capabilitiesReady = ::spreedCapabilities.isInitialized

        if (isSearchAvailable(capabilitiesReady, currentConversation)) {
            items += MenuItemData(
                title = getString(R.string.nc_search),
                onClick = { startMessageSearch() }
            )
        }
        if (conversationUser?.userId != "?" && !isThread) {
            items += MenuItemData(
                title = getString(R.string.nc_conversation_menu_conversation_info),
                onClick = { showConversationInfoScreen() }
            )
        }
        if (!isThread) {
            items += MenuItemData(
                title = getString(R.string.nc_shared_items),
                onClick = { showSharedItems() }
            )
            if (networkMonitor.isOnline.value && hasScheduledMessages) {
                items += MenuItemData(
                    title = getString(R.string.nc_scheduled_messages),
                    onClick = { openScheduledMessages() }
                )
            }
        }
        if (currentConversation?.objectType == ConversationEnums.ObjectType.FILE) {
            items += MenuItemData(
                title = getString(R.string.nc_conversation_menu_conversation_go_to_file),
                onClick = { launchFileShareLink() }
            )
        }
        return items
    }

    fun isOneToOneConversation() =
        currentConversation != null &&
            currentConversation?.type != null &&
            currentConversation?.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL

    private fun updateRoomTimerHandler(delay: Long = -1) {
        val delayForRecursiveCall = if (shouldShowLobby()) {
            GET_ROOM_INFO_DELAY_LOBBY
        } else {
            GET_ROOM_INFO_DELAY_NORMAL
        }

        if (getRoomInfoTimerHandler == null) {
            getRoomInfoTimerHandler = Handler()
        }
        getRoomInfoTimerHandler?.postDelayed(
            {
                chatViewModel.getRoom(roomToken)
            },
            if (delay > 0) delay else delayForRecursiveCall
        )
    }

    private fun switchToRoom(token: String, startCallAfterRoomSwitch: Boolean, isVoiceOnlyCall: Boolean) {
        runOnUiThread {
            val toastInfo = if (currentConversation?.objectType == ConversationEnums.ObjectType.ROOM) {
                context.resources.getString(R.string.switch_to_main_room)
            } else {
                context.resources.getString(R.string.switch_to_breakout_room)
            }
            // do not replace with snackbar, as it would disappear with the activity switch
            Toast.makeText(
                context,
                toastInfo,
                Toast.LENGTH_LONG
            ).show()
        }

        val bundle = Bundle()

        if (startCallAfterRoomSwitch) {
            bundle.putBoolean(KEY_START_CALL_AFTER_ROOM_SWITCH, true)
            bundle.putBoolean(KEY_CALL_VOICE_ONLY, isVoiceOnlyCall)
        }

        leaveRoom {
            val chatIntent = createIntent(context, conversationUserId, token, bundle)
            chatIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(chatIntent)
        }
    }

    @SuppressLint("LongLogTag")
    private fun downloadFileToCache(
        message: ChatMessage,
        openWhenDownloaded: Boolean,
        funToCallWhenDownloadSuccessful: (() -> Unit)
    ) {
        message.openWhenDownloaded = openWhenDownloaded

        val attachmentFolder = CapabilitiesUtil.getAttachmentFolder(
            conversationUser.capabilities!!
                .spreedCapability!!
        )
        val fileName = message.fileParameters.name
        var fileSize = message.fileParameters.size

        val fileId = message.fileParameters.id
        val path = message.fileParameters.path

        // check if download worker is already running
        val workers = WorkManager.getInstance(
            context
        ).getWorkInfosByTag(fileId!!)
        try {
            for (workInfo in workers.get()) {
                if (workInfo.state == WorkInfo.State.RUNNING || workInfo.state == WorkInfo.State.ENQUEUED) {
                    Log.d(TAG, "Download worker for $fileId is already running or scheduled")
                    return
                }
            }
        } catch (e: ExecutionException) {
            Log.e(TAG, "Error when checking if worker already exists", e)
        } catch (e: InterruptedException) {
            Log.e(TAG, "Error when checking if worker already exists", e)
        }

        val data: Data = Data.Builder()
            .putLong(KEY_INTERNAL_USER_ID, conversationUserId)
            .putString(DownloadFileToCacheWorker.KEY_ATTACHMENT_FOLDER, attachmentFolder)
            .putString(DownloadFileToCacheWorker.KEY_FILE_NAME, fileName)
            .putString(DownloadFileToCacheWorker.KEY_FILE_PATH, path)
            .putLong(DownloadFileToCacheWorker.KEY_FILE_SIZE, fileSize!!)
            .build()

        val downloadWorker: OneTimeWorkRequest = OneTimeWorkRequest.Builder(DownloadFileToCacheWorker::class.java)
            .setInputData(data)
            .addTag(fileId)
            .setExpeditedIfSupported()
            .build()

        WorkManager.getInstance().enqueue(downloadWorker)

        WorkManager.getInstance(context).getWorkInfoByIdLiveData(downloadWorker.id)
            .observeForever { workInfo: WorkInfo? ->
                if (workInfo?.state == WorkInfo.State.SUCCEEDED) {
                    funToCallWhenDownloadSuccessful()
                }
            }
    }

    fun isRecordAudioPermissionGranted(): Boolean =
        PermissionChecker.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PERMISSION_GRANTED

    fun requestRecordAudioPermissions() {
        requestPermissions(
            arrayOf(
                Manifest.permission.RECORD_AUDIO
            ),
            REQUEST_RECORD_AUDIO_PERMISSION
        )
    }

    fun isVideoRecordPermissionGranted(): Boolean =
        permissionUtil.isCameraPermissionGranted() && permissionUtil.isMicrophonePermissionGranted()

    fun requestVideoRecordPermissions() {
        requestPermissions(
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO
            ),
            REQUEST_VIDEO_RECORD_PERMISSIONS
        )
    }

    /**
     * Starts recording a video message with the front camera. The recording shares the in-progress and locked state
     * of the voice recording, so the gestures of the record button work the same for both.
     *
     * @return true if the recording was started
     */
    fun startVideoRecording(): Boolean {
        val recorder = chatViewModel.videoMessageRecorder(this)
        val file = if (recorder.isActive) null else createAttachmentFile(R.string.nc_video_filename, VIDEO_SUFFIX)
        if (file == null || !chatViewModel.onVideoRecordingStarted()) {
            return false
        }
        showVideoRecordingPreview(true)
        recorder.attach(
            this,
            binding.videoRecordingPreview,
            ::onVideoRecordingFinished,
            ::updateVideoRecordingPreviewLayout
        )
        recorder.start(
            file,
            VideoMessageRecorder.videoTargetRotation(
                orientationTracker.degrees,
                binding.videoRecordingPreview.display?.rotation ?: Surface.ROTATION_0
            )
        )
        return true
    }

    fun stopAndSendRecording() {
        if (chatViewModel.activeRecordingMode == RecordInputMode.VIDEO) {
            // captured by value: it outlives this activity when the chat is left before the file is finalized
            val viewModel = chatViewModel
            val room = roomToken
            val replyTo = getReplyToMessageId()
            val displayName = currentConversation!!.displayName
            val appContext = context.applicationContext
            viewModel.activeVideoMessageRecorder?.stopAndSend { file ->
                viewModel.uploadFile(
                    fileUri = FileProvider.getUriForFile(appContext, appContext.packageName, file).toString(),
                    isVoiceMessage = false,
                    roomToken = room,
                    replyToMessageId = replyTo,
                    displayName = displayName,
                    uploadId = UUID.randomUUID().toString()
                )
            }
        } else {
            chatViewModel.stopAndSendAudioRecording(
                roomToken = roomToken,
                replyToMessageId = getReplyToMessageId(),
                displayName = currentConversation!!.displayName
            )
        }
    }

    fun stopAndDiscardRecording() {
        if (chatViewModel.activeRecordingMode == RecordInputMode.VIDEO) {
            chatViewModel.activeVideoMessageRecorder?.cancel()
        } else {
            chatViewModel.stopAndDiscardAudioRecording()
        }
    }

    // the result of a recording is uploaded or previewed with the conversation and the capabilities
    private fun isChatReady(): Boolean = currentConversation != null && ::spreedCapabilities.isInitialized

    private fun onVideoRecordingFinished(outcome: VideoMessageRecorder.Outcome, file: File?) {
        showVideoRecordingPreview(false)
        if (chatViewModel.getVoiceRecordingInProgress.value == true) {
            chatViewModel.onVideoRecordingEnded()
        }
        if (chatViewModel.getVoiceRecordingLocked.value == true) {
            chatViewModel.setVoiceRecordingLocked(false)
        }
        if (!isChatReady()) {
            chatViewModel.activeVideoMessageRecorder?.holdResult(outcome, file)
            return
        }
        when (outcome) {
            VideoMessageRecorder.Outcome.SEND -> file?.let {
                uploadFiles(mutableListOf(FileProvider.getUriForFile(context, context.packageName, it).toString()))
            }

            VideoMessageRecorder.Outcome.TOO_SHORT ->
                Snackbar.make(
                    binding.root,
                    R.string.nc_video_message_hold_to_record_info_switch_to_voice,
                    Snackbar.LENGTH_SHORT
                ).show()

            VideoMessageRecorder.Outcome.FAILED ->
                Snackbar.make(binding.root, R.string.nc_video_message_recording_failed, Snackbar.LENGTH_LONG).show()

            VideoMessageRecorder.Outcome.INTERRUPTED -> file?.let {
                onChooseFileResult(listOf(FileProvider.getUriForFile(context, context.packageName, it)))
            }

            VideoMessageRecorder.Outcome.CANCELLED -> Unit
        }
    }

    /**
     * After a recreation of the activity: picks up the recording which went on in the view model of the chat. The
     * finger of the record button is gone with the old activity, so a recording which was held is locked, and the
     * locked recording UI (timer, stop, send, cancel) is shown by the observer of the locked state.
     */
    private fun resumeRecordingAfterRecreation() {
        val recorder = chatViewModel.activeVideoMessageRecorder
        val action = resolveRecordingResume(
            recorderActive = recorder?.isActive == true,
            hasPendingResult = recorder?.hasPendingResult == true,
            recordingInProgress = chatViewModel.getVoiceRecordingInProgress.value == true,
            recordingLocked = chatViewModel.getVoiceRecordingLocked.value == true,
            chatReady = isChatReady()
        )
        if (recorder != null && recorder.isActive) {
            showVideoRecordingPreview(true)
        }
        val attach = action == RecordingResume.ATTACH ||
            action == RecordingResume.ATTACH_AND_LOCK ||
            action == RecordingResume.DELIVER_RESULT
        if (recorder != null && attach) attachVideoRecorder(recorder)
        if (action == RecordingResume.ATTACH_AND_LOCK) {
            chatViewModel.setVoiceRecordingLocked(true)
        }
    }

    private fun attachVideoRecorder(recorder: VideoMessageRecorder) {
        recorder.attach(
            this,
            binding.videoRecordingPreview,
            ::onVideoRecordingFinished,
            ::updateVideoRecordingPreviewLayout
        )
    }

    private val accessibilityBeforeVideoRecording = HashMap<View, Int>()

    // the update only touches the layout of the preview when its size changed, so it does not loop
    private val videoScrimLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        updateVideoRecordingPreviewLayout()
    }

    /**
     * Places the preview in the middle of the dimming layer, which covers the area of the chat above the recording
     * panel: in the aspect of the recorded frame, fitted into the area. Called whenever the area changes its size
     * (rotation, panels of a wide screen) and when the recorder knows the aspect of the frame.
     */
    private fun updateVideoRecordingPreviewLayout() {
        val scrim = binding.videoRecordingScrim
        if (scrim.width <= 0 || scrim.height <= 0) return
        val resources = scrim.resources
        val displayRotation = ContextCompat.getDisplayOrDefault(scrim.context)?.rotation ?: Surface.ROTATION_0
        val placement = videoPreviewPlacement(
            areaWidth = scrim.width,
            areaHeight = scrim.height,
            aspect = chatViewModel.activeVideoMessageRecorder
                ?.let { screenFrameAspect(it.frameAspect, it.videoRotation, displayRotation) }
                ?: fallbackVideoFrameAspect(displayRotation),
            limits = VideoPreviewLimits(
                margin = resources.getDimensionPixelSize(R.dimen.standard_margin),
                maxWidthFraction = VIDEO_PREVIEW_MAX_WIDTH_FRACTION,
                maxSide = resources.getDimensionPixelSize(R.dimen.video_recording_preview_max_side),
                shortAreaHeight = resources.getDimensionPixelSize(R.dimen.video_recording_preview_short_area),
                shortMargin = resources.getDimensionPixelSize(R.dimen.standard_half_margin)
            )
        )
        val container = binding.videoRecordingContainer
        val params = container.layoutParams
        if (params.width != placement.width || params.height != placement.height) {
            params.width = placement.width
            params.height = placement.height
            container.layoutParams = params
            container.invalidateOutline()
        }
    }

    /**
     * TalkBack reaches the views under the dimming layer, which only swallows touches. While the video is recorded
     * they are hidden from it; the values they had are put back afterwards. A new activity after a rotation starts
     * with nothing saved and saves the defaults of its own fresh views.
     */
    private fun hideChatFromAccessibility(hide: Boolean) {
        val parent = binding.videoRecordingScrim.parent as? ViewGroup ?: return
        if (hide) {
            if (accessibilityBeforeVideoRecording.isNotEmpty()) return
            for (i in 0 until parent.childCount) {
                val child = parent.getChildAt(i)
                if (child === binding.videoRecordingScrim || child === binding.videoRecordingContainer) continue
                accessibilityBeforeVideoRecording[child] = child.importantForAccessibility
                child.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
        } else {
            accessibilityBeforeVideoRecording.forEach { (view, value) -> view.importantForAccessibility = value }
            accessibilityBeforeVideoRecording.clear()
        }
    }

    private fun showVideoRecordingPreview(show: Boolean) {
        if (show) {
            binding.videoRecordingScrim.removeOnLayoutChangeListener(videoScrimLayoutListener)
            binding.videoRecordingScrim.addOnLayoutChangeListener(videoScrimLayoutListener)
            binding.videoRecordingContainer.clipToOutline = true
            binding.videoRecordingContainer.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val radius = view.resources.getDimension(R.dimen.standard_margin)
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
            }
            binding.videoRecordingSwitchCamera.setOnClickListener {
                chatViewModel.activeVideoMessageRecorder?.switchCamera()
            }
        }
        hideChatFromAccessibility(show)
        val visibility = if (show) View.VISIBLE else View.GONE
        binding.videoRecordingScrim.visibility = visibility
        binding.videoRecordingContainer.visibility = visibility
    }

    private fun createAttachmentFile(@StringRes nameRes: Int, suffix: String): File? =
        try {
            val outputDir = FileUtils.getSharedAttachmentsDirectory(context.cacheDir)
                ?: throw IOException("Could not create shared attachments directory")
            val date = SimpleDateFormat(FILE_DATE_PATTERN, Locale.ROOT).format(Date())
            File(outputDir, "${context.resources.getString(nameRes, date)}$suffix")
        } catch (e: IOException) {
            logger.e(TAG, "error while creating attachment file", e)
            Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
            null
        }

    // The photo of the in-app camera was asked for and waits for the camera permission. Kept in the activity only: if
    // the activity is recreated while the dialog is open, the user taps the camera again.
    private var pendingInAppPhoto = false

    private fun requestCameraPermissions() {
        requestPermissions(
            arrayOf(
                Manifest.permission.CAMERA
            ),
            REQUEST_CAMERA_PERMISSION
        )
    }

    private fun requestReadContacts() {
        requestPermissions(
            arrayOf(
                Manifest.permission.READ_CONTACTS
            ),
            REQUEST_READ_CONTACT_PERMISSION
        )
    }

    private fun requestReadFilesPermissions() {
        requestPermissions(shareFilePermissionsToRequest(Build.VERSION.SDK_INT), REQUEST_SHARE_FILE_PERMISSION)
    }

    private fun checkShowCallButtons() {
        updateToolbarState()
    }

    private fun checkShowMessageInputView() {
        val permissions = participantPermissionsFlow.value
        val isChannel = ConversationUtils.isChannel(currentConversation, spreedCapabilities)

        if (isReadOnlyConversation() ||
            (permissions?.hasChatPermission() == false && (!isChannel || permissions.hasReactPermission() == false))
        ) {
            binding.messageInputComposeView.visibility = View.GONE
        } else {
            binding.messageInputComposeView.visibility = View.VISIBLE
        }
    }

    private fun shouldShowLobby(): Boolean {
        if (currentConversation != null) {
            return hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.WEBINARY_LOBBY) &&
                currentConversation?.lobbyState == ConversationEnums.LobbyState.LOBBY_STATE_MODERATORS_ONLY &&
                !ConversationUtils.canModerate(currentConversation!!, spreedCapabilities) &&
                participantPermissionsFlow.value?.canIgnoreLobby() != true
        }
        return false
    }

    private fun isEventConversation() {
        updateToolbarState()
    }

    private fun isReadOnlyConversation(): Boolean =
        currentConversation?.conversationReadOnlyState != null &&
            currentConversation?.conversationReadOnlyState ==
            ConversationEnums.ConversationReadOnlyState.CONVERSATION_READ_ONLY

    private fun setupTypingIndicatorView() {
        binding.typingIndicatorComposeView.setContent {
            MaterialTheme(colorScheme = viewThemeUtils.getColorScheme(this@ChatActivity)) {
                TypingIndicatorBanner(names = typingParticipantNames)
            }
        }
    }

    private fun setupChatEmptyStateView() {
        binding.chatEmptyStateComposeView.setContent {
            val type by chatEmptyStateType
            type?.let { ChatEmptyState(it) }
        }
    }

    private fun showLobbyView() {
        binding.chatEmptyStateComposeView.visibility = View.VISIBLE
        binding.messageInputComposeView.visibility = View.GONE
        binding.typingIndicatorComposeView.visibility = View.GONE

        val sb = StringBuilder()
        sb.append(resources!!.getText(R.string.nc_lobby_waiting))
            .append("\n\n")

        if (currentConversation?.lobbyTimer != null &&
            currentConversation?.lobbyTimer !=
            0L
        ) {
            val timestampMS = (currentConversation?.lobbyTimer ?: 0) * DateConstants.SECOND_DIVIDER
            val stringWithStartDate = String.format(
                resources!!.getString(R.string.nc_lobby_start_date),
                dateUtils.getLocalDateTimeStringFromTimestamp(timestampMS)
            )
            val relativeTime = dateUtils.relativeStartTimeForLobby(timestampMS, resources!!)

            sb.append("$stringWithStartDate - $relativeTime")
                .append("\n\n")
        }

        sb.append(currentConversation!!.description)
        chatEmptyStateType.value = ChatEmptyStateType.Lobby(sb.toString())
    }

    private fun onRemoteFileBrowsingResult(intent: Intent?) {
        val pathList = intent?.getStringArrayListExtra(RemoteFileBrowserActivity.EXTRA_SELECTED_PATHS)
        if (pathList?.size!! >= 1) {
            pathList
                .chunked(CHUNK_SIZE)
                .forEach { paths ->
                    val data = Data.Builder()
                        .putLong(KEY_INTERNAL_USER_ID, conversationUser!!.id!!)
                        .putString(KEY_ROOM_TOKEN, roomToken)
                        .putStringArray(KEY_FILE_PATHS, paths.toTypedArray())
                        .build()
                    val worker = OneTimeWorkRequest.Builder(ShareOperationWorker::class.java)
                        .setInputData(data)
                        .setExpeditedIfSupported()
                        .build()
                    WorkManager.getInstance().enqueue(worker)
                }
        }
    }

    private fun onChooseFileResult(intent: Intent?) {
        try {
            checkNotNull(intent)
            val fileUris = mutableListOf<Uri>()
            intent.clipData?.let {
                for (index in 0 until it.itemCount) {
                    fileUris.add(it.getItemAt(index).uri)
                }
            } ?: run {
                checkNotNull(intent.data)
                intent.data.let {
                    fileUris.add(intent.data!!)
                }
            }
            onChooseFileResult(fileUris)
        } catch (e: IllegalStateException) {
            context.resources?.getString(R.string.nc_upload_failed)?.let {
                Snackbar.make(
                    binding.root,
                    it,
                    Snackbar.LENGTH_LONG
                ).show()
            }
            Log.e(javaClass.simpleName, "Something went wrong when trying to upload file", e)
        }
    }

    private fun onChooseFileResult(filesToUpload: List<Uri>) {
        try {
            require(filesToUpload.isNotEmpty())

            showFileAttachmentPreview(filesToUpload.map { it.toString() }.toMutableList())
        } catch (e: IllegalStateException) {
            context.resources?.getString(R.string.nc_upload_failed)?.let {
                Snackbar.make(
                    binding.root,
                    it,
                    Snackbar.LENGTH_LONG
                ).show()
            }
            Log.e(javaClass.simpleName, "Something went wrong when trying to upload file", e)
        } catch (e: IllegalArgumentException) {
            context.resources?.getString(R.string.nc_upload_failed)?.let {
                Snackbar.make(
                    binding.root,
                    it,
                    Snackbar.LENGTH_LONG
                ).show()
            }
            Log.e(javaClass.simpleName, "Something went wrong when trying to upload file", e)
        }
    }

    private fun registerAttachmentPreviewResultListener() {
        supportFragmentManager.setFragmentResultListener(
            FileAttachmentPreviewFragment.RESULT_KEY,
            this
        ) { _, result ->
            val files = result.getStringArrayList(FileAttachmentPreviewFragment.RESULT_FILES)
            if (files != null) {
                uploadFiles(
                    files,
                    result.getString(FileAttachmentPreviewFragment.RESULT_CAPTION, ""),
                    result.getBoolean(FileAttachmentPreviewFragment.RESULT_COMPRESS_IMAGES),
                    result.getBoolean(FileAttachmentPreviewFragment.RESULT_ALLOW_UPDATE)
                )
            }
        }
    }

    private fun showFileAttachmentPreview(files: MutableList<String>, startDrawing: Boolean = false) {
        val newFragment = FileAttachmentPreviewFragment.newInstance(
            files,
            currentConversation?.displayName ?: "",
            ::spreedCapabilities.isInitialized &&
                CapabilitiesUtil.hasConversationSubfoldersForAttachments(spreedCapabilities),
            startDrawing
        )
        newFragment.show(supportFragmentManager, FileAttachmentPreviewFragment.TAG)
    }

    private fun onSelectContactResult(intent: Intent?) {
        val contactUri = intent?.data ?: return
        chatViewModel.shareContact(
            contactUri = contactUri,
            roomToken = roomToken,
            replyToMessageId = getReplyToMessageId(),
            displayName = currentConversation?.displayName ?: ""
        )
        cancelReply()
    }

    fun getReplyToMessageId(): Int =
        resolveReplyToMessageId(
            messageInputViewModel.getReplyChatMessage.value?.jsonMessageId,
            chatViewModel.messageDraft.quotedJsonId,
            conversationThreadInfo?.thread?.id
        )

    @Throws(IllegalStateException::class)
    private fun onPickCameraResult(intent: Intent?) {
        // The system camera app is only guaranteed to write to the URI passed via EXTRA_OUTPUT;
        // whether it also populates the result intent's data is device/vendor-dependent, so the
        // URI we supplied up front is the one source of truth here.
        val uri = pendingCameraUri ?: intent?.data
        pendingCameraUri = null
        showCapturedFile(uri)
    }

    private fun showCapturedFile(uri: Uri?) {
        try {
            filesToUpload.clear()
            if (uri != null) {
                filesToUpload.add(uri.toString())
            } else {
                error("Failed to get data from intent and uri")
            }

            // The photo lives in the app cache and is handed over through the own file provider,
            // so it needs no access to the media.
            showFileAttachmentPreview(filesToUpload)
        } catch (e: IllegalStateException) {
            Snackbar.make(
                binding.root,
                R.string.nc_upload_failed,
                Snackbar.LENGTH_LONG
            )
                .show()
            Log.e(javaClass.simpleName, "Something went wrong when trying to upload file", e)
        } catch (e: IllegalArgumentException) {
            context.resources?.getString(R.string.nc_upload_failed)?.let {
                Snackbar.make(
                    binding.root,
                    it,
                    Snackbar.LENGTH_LONG
                )
                    .show()
            }
            Log.e(javaClass.simpleName, "Something went wrong when trying to upload file", e)
        }
    }

    private fun executeIfResultOk(result: ActivityResult, onResult: (intent: Intent?) -> Unit) {
        if (result.resultCode == RESULT_OK) {
            onResult(result.data)
        } else {
            Log.e(TAG, "resultCode for received intent was != ok")
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == UploadAndShareFilesWorker.REQUEST_PERMISSION) {
            // Only the voice recording asks for this permission; the user taps the microphone again.
            // A partial media grant counts as files access (Android 14 selected photos).
            if (!isShareFileRequestGranted(grantResults, permissionUtil.isFilesPermissionGranted())) {
                Snackbar
                    .make(binding.root, context.getString(R.string.read_storage_no_permission), Snackbar.LENGTH_LONG)
                    .show()
            }
        } else if (requestCode == REQUEST_SHARE_FILE_PERMISSION) {
            if (isShareFileRequestGranted(grantResults, permissionUtil.isFilesPermissionGranted())) {
                showLocalFilePicker()
            } else {
                Snackbar.make(
                    binding.root,
                    context.getString(R.string.nc_file_storage_permission),
                    Snackbar.LENGTH_LONG
                ).show()
            }
        } else if (requestCode == REQUEST_RECORD_AUDIO_PERMISSION) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                // do nothing. user will tap on the microphone again if he wants to record audio..
            } else {
                Snackbar.make(
                    binding.root,
                    context.getString(R.string.nc_voice_message_missing_audio_permission),
                    Snackbar.LENGTH_LONG
                ).show()
            }
        } else if (requestCode == REQUEST_READ_CONTACT_PERMISSION) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                val intent = Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI)
                startSelectContactForResult.launch(intent)
            } else {
                Snackbar.make(
                    binding.root,
                    context.getString(R.string.nc_share_contact_permission),
                    Snackbar.LENGTH_LONG
                ).show()
            }
        } else if (requestCode == REQUEST_VIDEO_RECORD_PERMISSIONS) {
            if (grantResults.isEmpty() || grantResults.any { it != PackageManager.PERMISSION_GRANTED }) {
                Snackbar.make(
                    binding.root,
                    context.getString(R.string.nc_video_message_missing_permissions),
                    Snackbar.LENGTH_LONG
                ).show()
            }
        } else if (requestCode == REQUEST_CAMERA_PERMISSION) {
            val openInAppCamera = pendingInAppPhoto
            pendingInAppPhoto = false
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (openInAppCamera) {
                    takePhotoInApp.launch(Unit)
                } else {
                    Snackbar
                        .make(binding.root, context.getString(R.string.camera_permission_granted), Snackbar.LENGTH_LONG)
                        .show()
                }
            } else {
                Snackbar
                    .make(binding.root, context.getString(R.string.take_photo_permission), Snackbar.LENGTH_LONG)
                    .show()
            }
        }
    }

    private fun uploadFiles(
        files: MutableList<String>,
        caption: String = "",
        compressImages: Boolean = false,
        allowUpdate: Boolean = false
    ) {
        val uploadId = UUID.randomUUID().toString()
        for (i in 0 until files.size) {
            uploadFile(
                fileUri = files[i],
                isVoiceMessage = false,
                caption = if (i == files.size - 1) caption else "",
                roomToken = roomToken,
                replyToMessageId = getReplyToMessageId(),
                displayName = currentConversation?.displayName!!,
                compressImages = compressImages,
                uploadId = uploadId,
                order = i + 1,
                allowUpdate = allowUpdate
            )
        }
    }

    fun showGalleryPicker() {
        pickMultipleMedia.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo))
    }

    private fun showLocalFilePicker() {
        val action = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startChooseFileIntentForResult.launch(
            Intent.createChooser(
                action,
                context.resources?.getString(
                    R.string.nc_upload_choose_local_files
                )
            )
        )
    }

    private fun sendSelectLocalFileIntent() {
        if (!permissionUtil.isFilesPermissionGranted()) {
            requestReadFilesPermissions()
        } else {
            showLocalFilePicker()
        }
    }

    private fun sendChooseContactIntent() {
        requestReadContacts()
    }

    private fun showBrowserScreen() {
        val sharingFileBrowserIntent = Intent(this, RemoteFileBrowserActivity::class.java)
        sharingFileBrowserIntent.putExtra(KEY_INTERNAL_USER_ID, conversationUserId)
        startRemoteFileBrowsingForResult.launch(sharingFileBrowserIntent)
    }

    private fun showShareLocationScreen() {
        Log.d(TAG, "showShareLocationScreen")

        // location permission and location services are optional: without them, a place can still be picked on the
        // map. The picker asks for the permission itself.
        val intent = Intent(this, LocationPickerActivity::class.java)
        intent.putExtra(KEY_INTERNAL_USER_ID, conversationUserId)
        intent.putExtra(KEY_ROOM_TOKEN, roomToken)
        intent.putExtra(BundleKeys.KEY_CHAT_API_VERSION, chatApiVersion)
        startActivity(intent)
    }

    private fun showConversationInfoScreen() {
        val bundle = Bundle()

        bundle.putString(KEY_ROOM_TOKEN, roomToken)
        bundle.putBoolean(BundleKeys.KEY_ROOM_ONE_TO_ONE, isOneToOneConversation())

        val upcomingEvent =
            (chatViewModel.upcomingEventViewState.value as? ChatViewModel.UpcomingEventUIState.Success)?.event
        if (upcomingEvent != null) {
            bundle.putParcelable(BundleKeys.KEY_UPCOMING_EVENT, upcomingEvent)
        }

        val intent = Intent(this, ConversationInfoActivity::class.java)
        intent.putExtras(bundle)
        intent.putExtra(KEY_INTERNAL_USER_ID, conversationUserId)
        startActivity(intent)
    }

    private fun validSessionId(): Boolean =
        currentConversation != null &&
            sessionIdAfterRoomJoined?.isNotEmpty() == true &&
            sessionIdAfterRoomJoined != "0"

    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun cancelNotificationsForCurrentConversation() {
        if (!TextUtils.isEmpty(roomToken)) {
            try {
                NotificationUtils.cancelExistingNotificationsForRoom(
                    applicationContext,
                    conversationUser!!,
                    roomToken
                )
            } catch (e: RuntimeException) {
                Log.w(TAG, "Cancel notifications for current conversation results with an error.", e)
            }
        }
    }

    override fun onPause() {
        super.onPause()

        logConversationInfos("onPause")

        isScreenResumed = false
        hasBeenPaused = true

        eventBus.unregister(this)

        webSocketInstance?.getSignalingMessageReceiver()?.removeListener(localParticipantMessageListener)
        webSocketInstance?.getSignalingMessageReceiver()?.removeListener(conversationMessageListener)

        findViewById<View>(R.id.toolbar)?.setOnClickListener(null)

        if (getRoomInfoTimerHandler != null) {
            getRoomInfoTimerHandler?.removeCallbacksAndMessages(null)
        }

        if (isActivityNotChangingConfigurations() && isNotInCall()) {
            if (isLeavingRoom) {
                Log.d(TAG, "not leaving room (leave already in progress)")
            } else if (validSessionId()) {
                leaveRoom(null)
            } else {
                Log.d(TAG, "not leaving room (validSessionId is false)")
                ApplicationWideCurrentRoomHolder.getInstance().clear()
            }
        } else {
            Log.d(TAG, "not leaving room...")
        }
    }

    private fun isActivityNotChangingConfigurations(): Boolean = !isChangingConfigurations

    private fun isNotInCall(): Boolean =
        !ApplicationWideCurrentRoomHolder.getInstance().isInCall &&
            !ApplicationWideCurrentRoomHolder.getInstance().isDialing

    private fun updateToolbarForSearchMode(isSearchMode: Boolean) {
        chatToolbarState = chatToolbarState.copy(
            isSearchMode = isSearchMode,
            titleClickable = !isSearchMode && conversationUser?.userId != "?"
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        voiceRecordingInterrupter.unregister()

        if (::initialUser.isInitialized) {
            logConversationInfos("onDestroy")
            chatViewModel.leaveRoomViewState.removeObserver(leaveRoomObserver)
        }

        findViewById<View>(R.id.toolbar)?.setOnClickListener(null)

        if (actionBar != null) {
            actionBar?.setIcon(null)
        }
    }

    private fun joinRoomWithPassword() {
        // if ApplicationWideCurrentRoomHolder contains a session (because a call is active), then keep the sessionId
        if (ApplicationWideCurrentRoomHolder.getInstance().isCurrentRoom(
                currentConversation!!.token,
                conversationUser.id
            )
        ) {
            sessionIdAfterRoomJoined = ApplicationWideCurrentRoomHolder.getInstance().session

            ApplicationWideCurrentRoomHolder.getInstance().currentRoomToken = roomToken
            ApplicationWideCurrentRoomHolder.getInstance().userInRoom = conversationUser
        }

        if (!validSessionId()) {
            Log.d(TAG, "sessionID was not valid -> joinRoom")
            val startNanoTime = System.nanoTime()
            Log.d(TAG, "joinRoomWithPassword - joinRoom - calling: $startNanoTime")

            chatViewModel.joinRoom(conversationUser!!, roomToken, roomPassword)
        } else {
            Log.d(TAG, "sessionID was valid -> skip joinRoom")

            setupWebsocket()
        }
    }

    fun leaveRoom(functionToCallAfterLeave: (() -> Unit)?) {
        logConversationInfos("leaveRoom")
        isLeavingRoom = true

        // Send the HPB "leave room" immediately, before waiting for the backend DELETE to
        // confirm. This minimises the window in which the HPB could still consider the user
        // "in" the room and cause the server to delete a freshly-created notification.
        if (webSocketInstance != null && currentConversation != null) {
            webSocketInstance?.joinRoomWithRoomTokenAndSession("", sessionIdAfterRoomJoined)
        }
        sessionIdAfterRoomJoined = "0"
        // the session is left now, so a chat opened before the leave is answered must not reuse it
        ApplicationWideCurrentRoomHolder.getInstance().clear()

        // FIXME Fix API checking with guests?
        val apiVersion = ApiUtils.getConversationApiVersion(conversationUser, intArrayOf(ApiUtils.API_V4, 1))

        val startNanoTime = System.nanoTime()
        Log.d(TAG, "leaveRoom - leaveRoom - calling: $startNanoTime")
        chatViewModel.leaveRoom(
            credentials!!,
            ApiUtils.getUrlForParticipantsActive(
                apiVersion,
                conversationUser?.baseUrl!!,
                roomToken
            ),
            functionToCallAfterLeave
        )
    }

    private fun setupWebsocket() {
        if (currentConversation == null) {
            Log.e(TAG, "setupWebsocket: currentConversation is null")
            return
        }

        if (currentConversation!!.remoteServer?.isNotEmpty() == true) {
            lifecycleScope.launch { setupFederatedWebsocket() }
        } else {
            webSocketInstance = WebSocketConnectionHelper.getWebSocketInstanceForUser(conversationUser!!)

            if (webSocketInstance != null) {
                webSocketInstance?.joinRoomWithRoomTokenAndSession(
                    roomToken,
                    sessionIdAfterRoomJoined,
                    null
                )

                signalingMessageSender = webSocketInstance?.signalingMessageSender
                webSocketInstance?.getSignalingMessageReceiver()?.addListener(localParticipantMessageListener)
                webSocketInstance?.getSignalingMessageReceiver()?.addListener(conversationMessageListener)
            } else {
                Log.d(TAG, "webSocketInstance not set up. This is only expected when not using the HPB")
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun setupFederatedWebsocket() {
        val apiVersion = ApiUtils.getSignalingApiVersion(conversationUser, intArrayOf(ApiUtils.API_V3, 2, 1))
        val settings = try {
            ncApiCoroutines.getSignalingSettings(
                credentials,
                ApiUtils.getUrlForSignalingSettings(apiVersion, conversationUser.baseUrl, roomToken)
            ).ocs?.settings
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, e.message, e)
            return
        }
        if (settings?.externalSignalingServer.isNullOrEmpty()) {
            return
        }

        val server = ExternalSignalingServer()
        server.externalSignalingServer = settings.externalSignalingServer
        server.externalSignalingTicket = settings.externalSignalingTicket
        server.federation = settings.federation
        externalSignalingServer = server

        webSocketInstance = WebSocketConnectionHelper.getExternalSignalingInstanceForServer(
            server.externalSignalingServer,
            conversationUser,
            server.externalSignalingTicket,
            TextUtils.isEmpty(credentials)
        )
        webSocketInstance?.joinRoomWithRoomTokenAndSession(roomToken, sessionIdAfterRoomJoined, server.federation)

        signalingMessageSender = webSocketInstance?.signalingMessageSender
        webSocketInstance?.getSignalingMessageReceiver()?.addListener(localParticipantMessageListener)
        webSocketInstance?.getSignalingMessageReceiver()?.addListener(conversationMessageListener)
    }

    // this is triggered too often when scrolling. Must be made sure it's triggered only once.
    private fun loadMoreMessages(messageId: Int, direction: ChatViewModel.LoadMoreDirection) {
        chatViewModel.loadMoreMessages(messageId, direction)
    }

    private fun launchFileShareLink() {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = (conversationUser.baseUrl + "/f/" + currentConversation?.objectId).toUri()
        }
        startActivity(intent)
    }

    private fun openScheduledMessages() {
        val isClassified = currentConversation?.let { conversation ->
            ::spreedCapabilities.isInitialized && ConversationUtils.isClassified(conversation, spreedCapabilities)
        } == true
        val intent = Intent(this, ScheduledMessagesActivity::class.java).apply {
            putExtra(ScheduledMessagesActivity.ROOM_TOKEN, roomToken)
            putExtra(KEY_INTERNAL_USER_ID, conversationUserId)
            putExtra(ScheduledMessagesActivity.CONVERSATION_NAME, currentConversation?.displayName.orEmpty())
            putExtra(ScheduledMessagesActivity.IS_CLASSIFIED, isClassified)
            if (conversationThreadId != null && conversationThreadId!! > 0) {
                putExtra(ScheduledMessagesActivity.THREAD_ID, conversationThreadId)
                putExtra(ScheduledMessagesActivity.THREAD_TITLE, conversationThreadInfo?.thread?.title.orEmpty())
            }
        }
        startActivity(intent)
    }

    fun showScheduleMessageDialog(
        message: String,
        sendWithoutNotification: Boolean,
        replyToMessageId: Int,
        threadTitle: String?
    ) {
        val shouldDismiss = mutableStateOf(false)
        binding.genericComposeView.setContent {
            ScheduleMessageCompose(
                initialMessage = message,
                viewThemeUtils = viewThemeUtils,
                onDismiss = { shouldDismiss.value = true },
                onSchedule = { scheduledAt, sendWithoutNotification ->
                    val sendAt = scheduledAt.toInt()
                    messageInputViewModel.scheduleChatMessage(
                        credentials = conversationUser!!.getCredentials(),
                        url = ApiUtils.getUrlForScheduledMessages(
                            conversationUser!!.baseUrl!!,
                            roomToken
                        ),
                        message = message,
                        replyTo = replyToMessageId,
                        sendWithoutNotification = sendWithoutNotification,
                        threadTitle = threadTitle,
                        threadId = conversationThreadId,
                        sendAt = sendAt
                    )
                },
                defaultSendWithoutNotification = sendWithoutNotification
            ).GetScheduleDialog(shouldDismiss, this@ChatActivity)
        }
    }

    fun showScheduledMessagesFromInput() {
        openScheduledMessages()
    }

    private fun refreshScheduledMessages() {
        if (!this::spreedCapabilities.isInitialized) {
            return
        }
        val scheduledMessagesUrl = if (isChatThread()) {
            ApiUtils.getUrlForScheduledMessages(
                conversationUser.baseUrl!!,
                roomToken
            ) + "?threadId=${conversationThreadId ?: 0L}"
        } else {
            ApiUtils.getUrlForScheduledMessages(
                conversationUser.baseUrl!!,
                roomToken
            )
        }
        chatViewModel.loadScheduledMessages(
            conversationUser.getCredentials(),
            scheduledMessagesUrl
        )
    }

    private fun setThreadNotificationLevel(level: Int) {
        val threadNotificationUrl = ApiUtils.getUrlForThreadNotificationLevel(
            version = 1,
            baseUrl = conversationUser!!.baseUrl,
            token = roomToken,
            threadId = conversationThreadId!!.toInt()
        )
        chatViewModel.setThreadNotificationLevel(credentials!!, threadNotificationUrl, level)
    }

    @SuppressLint("InflateParams")
    private fun showConversationEventMenu(anchorView: View) {
        val popupView = layoutInflater.inflate(R.layout.item_event_schedule, null)

        val subtitleTextView = popupView.findViewById<TextView>(R.id.meetingTime)

        val popupWindow = PopupWindow(
            popupView,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        )

        popupWindow.isOutsideTouchable = true
        popupWindow.isFocusable = true
        popupWindow.showAsDropDown(anchorView, 0, -anchorView.height)

        val meetingStatus = showEventSchedule()
        subtitleTextView.text = meetingStatus

        deleteEventConversation(meetingStatus, popupWindow, popupView)
        archiveEventConversation(meetingStatus, popupWindow, popupView)
    }

    private fun deleteEventConversation(meetingStatus: String, popupWindow: PopupWindow, popupView: View) {
        val deleteConversation = popupView.findViewById<TextView>(R.id.delete_conversation)
        if (meetingStatus == context.resources.getString(R.string.nc_meeting_ended) &&
            currentConversation?.canDeleteConversation == true
        ) {
            deleteConversation.visibility = View.VISIBLE

            deleteConversation.setOnClickListener {
                deleteConversationDialog(it.context)
                popupWindow.dismiss()
            }
        } else {
            deleteConversation.visibility = View.GONE
        }
    }

    private fun archiveEventConversation(meetingStatus: String, popupWindow: PopupWindow, popupView: View) {
        val archiveConversation = popupView.findViewById<TextView>(R.id.archive_conversation)
        val unarchiveConversation = popupView.findViewById<TextView>(R.id.unarchive_conversation)
        if (meetingStatus == context.resources.getString(R.string.nc_meeting_ended) &&
            (
                ParticipantDto.ParticipantType.MODERATOR == currentConversation?.participantType ||
                    ParticipantDto.ParticipantType.OWNER == currentConversation?.participantType
                )
        ) {
            if (currentConversation?.hasArchived == false) {
                unarchiveConversation.visibility = View.GONE
                archiveConversation.visibility = View.VISIBLE
                archiveConversation.setOnClickListener {
                    this.lifecycleScope.launch {
                        conversationInfoViewModel.archiveConversation(conversationUser!!, currentConversation?.token!!)
                        Snackbar.make(
                            binding.root,
                            String.format(
                                context.resources.getString(R.string.archived_conversation),
                                currentConversation?.displayName
                            ),
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
                    popupWindow.dismiss()
                }
            } else {
                unarchiveConversation.visibility = View.VISIBLE
                archiveConversation.visibility = View.GONE
                unarchiveConversation.setOnClickListener {
                    this.lifecycleScope.launch {
                        conversationInfoViewModel.unarchiveConversation(
                            conversationUser!!,
                            currentConversation?.token!!
                        )
                        Snackbar.make(
                            binding.root,
                            String.format(
                                context.resources.getString(R.string.unarchived_conversation),
                                currentConversation?.displayName
                            ),
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
                    popupWindow.dismiss()
                }
            }
        } else {
            archiveConversation.visibility = View.GONE
            unarchiveConversation.visibility = View.GONE
        }
    }

    private fun deleteConversation(conversation: ConversationModel) {
        val data = Data.Builder()
        data.putLong(
            KEY_INTERNAL_USER_ID,
            conversationUser?.id!!
        )
        data.putString(KEY_ROOM_TOKEN, conversation.token)

        val deleteConversationWorker =
            OneTimeWorkRequest.Builder(DeleteConversationWorker::class.java)
                .setInputData(data.build())
                .setExpeditedIfSupported()
                .build()
        WorkManager.getInstance().enqueue(deleteConversationWorker)

        WorkManager.getInstance(context).getWorkInfoByIdLiveData(deleteConversationWorker.id)
            .observeForever { workInfo: WorkInfo? ->
                if (workInfo != null) {
                    when (workInfo.state) {
                        WorkInfo.State.SUCCEEDED -> {
                            val successMessage = String.format(
                                context.resources.getString(R.string.deleted_conversation),
                                conversation.displayName
                            )
                            Snackbar.make(binding.root, successMessage, Snackbar.LENGTH_LONG).show()
                            finish()
                        }

                        WorkInfo.State.FAILED -> {
                            logger.e(TAG, "Failed to delete conversation")
                            val errorMessage = context.resources.getString(R.string.nc_common_error_sorry)
                            Snackbar.make(binding.root, errorMessage, Snackbar.LENGTH_LONG).show()
                        }

                        else -> {
                        }
                    }
                }
            }
    }

    private fun showEventSchedule(): String {
        val meetingTimeStamp = currentConversation?.objectId ?: ""
        val status = getMeetingSchedule(meetingTimeStamp)
        return status
    }

    private fun getMeetingSchedule(meetingTimeStamp: String): String {
        val timestamps = meetingTimeStamp.split("#")
        if (timestamps.size != 2) return context.resources.getString(R.string.nc_invalid_time)

        val startEpoch = timestamps[ZERO_INDEX].toLong()
        val endEpoch = timestamps[ONE_INDEX].toLong()

        val startDateTime = Instant.ofEpochSecond(startEpoch).atZone(ZoneId.systemDefault())
        val endDateTime = Instant.ofEpochSecond(endEpoch).atZone(ZoneId.systemDefault())
        val currentTime = ZonedDateTime.now(ZoneId.systemDefault())

        return when {
            currentTime.isBefore(startDateTime) -> {
                DateUtils(context).getStringForMeetingStartDateTime(startDateTime, currentTime)
            }

            currentTime.isAfter(endDateTime) -> context.resources.getString(R.string.nc_meeting_ended)
            else -> context.resources.getString(R.string.nc_ongoing_meeting)
        }
    }

    private fun showSharedItems() {
        startActivity(
            SharedItemsActivity.createIntent(
                context = this,
                userId = conversationUserId,
                roomToken = roomToken,
                conversationName = currentConversation?.displayName,
                isOwnerOrModerator = ConversationUtils.isParticipantOwnerOrModerator(currentConversation!!),
                isOneToOne = currentConversation?.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL
            )
        )
    }

    private fun startMessageSearch() {
        chatViewModel.enterSearchMode()
        chatToolbarState = chatToolbarState.copy(
            isSearchMode = true,
            searchQuery = chatViewModel.searchUiState.value.query
        )
    }

    private fun updateSearchLoadingIndicator(isLoading: Boolean) {
        chatToolbarState = chatToolbarState.copy(isLoading = isLoading)
    }

    private fun logSearchNavigation(message: String) {
        if (!BuildConfig.DEBUG) {
            return
        }
        Log.d(TAG, "search-nav: $message")
    }

    private fun startACall(isVoiceOnlyCall: Boolean, callWithoutNotification: Boolean) {
        currentConversation?.let {
            val pp = ParticipantPermissions(spreedCapabilities, it)
            if (!pp.canStartCall() && currentConversation?.hasCall == false) {
                Snackbar.make(binding.root, R.string.startCallForbidden, Snackbar.LENGTH_LONG).show()
            } else {
                ApplicationWideCurrentRoomHolder.getInstance().isDialing = true
                val callIntent = getIntentForCall(isVoiceOnlyCall, callWithoutNotification)
                if (callIntent != null) {
                    startActivity(callIntent)
                }
            }
        }
    }

    private fun getIntentForCall(isVoiceOnlyCall: Boolean, callWithoutNotification: Boolean): Intent? {
        currentConversation?.let {
            val bundle = Bundle()
            bundle.putString(KEY_ROOM_TOKEN, roomToken)
            bundle.putString(BundleKeys.KEY_CONVERSATION_PASSWORD, roomPassword)
            bundle.putString(BundleKeys.KEY_MODIFIED_BASE_URL, conversationUser?.baseUrl!!)
            bundle.putString(KEY_CONVERSATION_NAME, it.displayName)
            bundle.putInt(KEY_RECORDING_STATE, it.callRecording)
            bundle.putBoolean(KEY_IS_MODERATOR, ConversationUtils.isParticipantOwnerOrModerator(it))
            bundle.putBoolean(
                BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO,
                participantPermissionsFlow.value?.canPublishAudio() == true
            )
            bundle.putBoolean(BundleKeys.KEY_ROOM_ONE_TO_ONE, isOneToOneConversation())
            bundle.putBoolean(
                BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO,
                participantPermissionsFlow.value?.canPublishVideo() == true
            )

            if (isVoiceOnlyCall) {
                bundle.putBoolean(KEY_CALL_VOICE_ONLY, true)
            }
            if (callWithoutNotification) {
                bundle.putBoolean(BundleKeys.KEY_CALL_WITHOUT_NOTIFICATION, true)
            }

            if (it.objectType == ConversationEnums.ObjectType.ROOM) {
                bundle.putBoolean(KEY_IS_BREAKOUT_ROOM, true)
            }

            val callIntent = Intent(this, CallActivity::class.java)
            callIntent.putExtras(bundle)
            callIntent.putExtra(KEY_INTERNAL_USER_ID, conversationUserId)
            return callIntent
        } ?: run {
            return null
        }
    }

    fun onClickReaction(chatMessage: ChatMessage, emoji: String) {
        if (participantPermissionsFlow.value?.hasReactPermission() != true) {
            Snackbar.make(binding.root, R.string.reaction_forbidden, Snackbar.LENGTH_LONG).show()
            return
        }
        VibrationUtils.vibrateShort(context)
        if (chatMessage.reactionsSelf?.contains(emoji) == true) {
            chatViewModel.deleteReaction(roomToken, chatMessage, emoji)
        } else {
            chatViewModel.addReaction(roomToken, chatMessage, emoji)
        }
    }

    fun openThread(chatMessage: ChatMessage) {
        openThread(chatMessage.jsonMessageId.toLong())
    }

    fun onMessageClick(message: ChatMessage) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastMessageClickTime < ViewConfiguration.getDoubleTapTimeout() &&
            message.jsonMessageId?.equals(lastMessageId) == true
        ) {
            openMessageActionsDialog(message)
            lastMessageClickTime = 0L
            lastMessageId = 0
        } else {
            lastMessageClickTime = now
            lastMessageId = message.jsonMessageId
        }
    }

    // override fun onPreviewMessageLongClick(chatMessage: ChatMessage) {
    //     onOpenMessageActionsDialog(chatMessage)
    // }

    // just a temporary helper class to get ChatMessage by id. Should be improved after migrationto Compose
    private fun openMessageActionsDialog(messageId: Int) {
        this.lifecycleScope.launch {
            val chatMessage = chatViewModel.getMessageById(messageId.toLong()).first()
            openMessageActionsDialog(chatMessage)
        }
    }

    private fun handleSwipeToReply(messageId: Int) {
        lifecycleScope.launch {
            val chatMessage = chatViewModel.getMessageById(messageId.toLong()).first()
            if (chatMessage.isThread && conversationThreadId == null) {
                openThread(chatMessage)
            } else {
                messageInputViewModel.reply(chatMessage)
            }
        }
    }

    /** Whether [message] can be forwarded, or null while the capabilities of the server are not loaded yet. */
    private fun canForwardOrNull(message: ChatMessage, isOnline: Boolean): Boolean? =
        if (::spreedCapabilities.isInitialized) actionsStateFor(message, isOnline).showForward else null

    private fun replyTo(message: ChatMessage) {
        if (message.isThread && conversationThreadId == null) {
            openThread(message)
        } else {
            messageInputViewModel.reply(message)
        }
    }

    private fun actionsStateFor(message: ChatMessage, isOnline: Boolean): MessageActionsState =
        buildMessageActionsState(
            message = message,
            user = conversationUser,
            conversation = currentConversation,
            hasChatPermission = participantPermissionsFlow.value?.hasChatPermission() == true,
            hasReactPermission = participantPermissionsFlow.value?.hasReactPermission() == true,
            spreedCapabilities = spreedCapabilities,
            isOnline = isOnline,
            dateUtils = dateUtils,
            conversationThreadId = conversationThreadId
        )

    private fun openMessageActionsDialog(message: ChatMessage) {
        if (message.isTemporary || (hasVisibleItems(message) && !isSystemMessage(message))) {
            chatViewModel.showMessageActions(message.jsonMessageId.toLong())
        }
    }

    private fun isSystemMessage(message: ChatMessage): Boolean =
        ChatMessage.MessageType.SYSTEM_MESSAGE == message.getCalculateMessageType()

    fun deleteMessage(message: ChatMessage) {
        deleteMessages(chatViewModel.messageIdsToDelete(message.jsonMessageId))
    }

    private fun deleteMessages(messageIds: List<Int>) {
        if (participantPermissionsFlow.value?.hasChatPermission() != true) {
            logger.e(
                TAG,
                "Deletion of message is skipped because of restrictions by permissions. " +
                    "This method should not have been called!"
            )
            Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
        } else {
            // FIXME Fix API checking with guests?
            val apiVersion = ApiUtils.getChatApiVersion(spreedCapabilities, intArrayOf(1))

            val urlsByMessageId = messageIds.associateWith { id ->
                ApiUtils.getUrlForChatMessage(
                    apiVersion,
                    conversationUser.baseUrl!!,
                    roomToken,
                    id.toString()
                )
            }

            chatViewModel.deleteChatMessages(credentials!!, urlsByMessageId)
        }
    }

    fun replyPrivately(message: ChatMessage?) {
        val apiVersion =
            ApiUtils.getConversationApiVersion(conversationUser!!, intArrayOf(ApiUtils.API_V4, 1))
        val retrofitBucket = ApiUtils.getRetrofitBucketForCreateRoom(
            version = apiVersion,
            baseUrl = conversationUser?.baseUrl!!,
            roomType = "1",
            invite = message?.actorId
        )
        chatViewModel.createRoom(
            credentials!!,
            retrofitBucket.url!!,
            retrofitBucket.queryMap!!
        )
    }

    fun forwardMessage(message: ChatMessage?) {
        forwardText(message?.getTextToResend())
    }

    private suspend fun loadSelectedMessages(ids: Collection<Int>): List<ChatMessage> =
        loadSelected(
            ids,
            onFailure = { id, e -> Log.w(TAG, "selected message $id could not be loaded", e) }
        ) { chatViewModel.getMessageById(it.toLong()).first() }.sortedBy { it.jsonMessageId }

    private fun toggleMessageSelection(messageId: Int, message: ChatMessage? = null) {
        val selection = chatViewModel.messageSelection
        val selectedId = chatViewModel.selectedIdOfRow(selection.ids.value, messageId)
        if (selectedId != null) {
            selection.toggle(selectedId, null)
            return
        }
        if (message != null) {
            addMessageToSelection(message)
            return
        }
        lifecycleScope.launch {
            val loaded = loadSelected(
                listOf(messageId),
                onFailure = { id, e -> Log.w(TAG, "selected message $id could not be loaded", e) }
            ) { chatViewModel.getMessageById(it.toLong()).first() }.firstOrNull() ?: return@launch
            addMessageToSelection(loaded)
        }
    }

    private fun addMessageToSelection(message: ChatMessage) {
        // counted while the capabilities are not loaded yet, the forward checks the messages again
        val text = forwardedTextOrNull(message, canForwardOrNull(message, true) ?: true)
        val notice = when (chatViewModel.messageSelection.toggle(message.jsonMessageId, text)) {
            SelectionLimit.MESSAGE_COUNT -> R.string.nc_chat_selection_message_limit
            SelectionLimit.TEXT_LENGTH -> R.string.nc_chat_selection_text_limit
            null -> return
        }
        Toast.makeText(this, notice, Toast.LENGTH_LONG).show()
    }

    private fun forwardSelectedMessages() {
        // a second tap while the messages load must not open the conversation list twice
        if (forwardSelectionJob?.isActive == true) {
            return
        }
        forwardSelectionJob = lifecycleScope.launch {
            val texts = selectionForwardTextsOrNull(
                chatViewModel.messageSelection.ids.value,
                networkMonitor.isOnline.value
            )
            if (texts == null) {
                Toast.makeText(this@ChatActivity, R.string.nc_common_error_sorry, Toast.LENGTH_LONG).show()
                return@launch
            }
            chatViewModel.messageSelection.clear()
            forwardTexts(texts)
        }
    }

    /** The texts to forward for [selectedIds], or null when any of the messages cannot be loaded or forwarded. */
    private suspend fun selectionForwardTextsOrNull(selectedIds: Set<Int>, isOnline: Boolean): List<String>? {
        val ids = chatViewModel.messageIdsToForward(selectedIds)
        val messages = loadSelectedMessages(ids)
        return forwardTextsOrNull(messages) { canForwardOrNull(it, isOnline) == true }
            ?.takeIf { messages.size == ids.size }
    }

    /**
     * The ids to delete for [selectedIds] (a selected media group file stands for its whole group), or null when any
     * of the messages cannot be loaded or deleted.
     */
    private suspend fun selectionDeleteIdsOrNull(selectedIds: Set<Int>, isOnline: Boolean): List<Int>? {
        if (!::spreedCapabilities.isInitialized) {
            return null
        }
        val ids = chatViewModel.messageIdsToForward(selectedIds)
        val messages = loadSelectedMessages(ids)
        return ids.takeIf {
            ids.isNotEmpty() &&
                messages.size == ids.size &&
                messages.all { actionsStateFor(it, isOnline).showDelete }
        }
    }

    private fun deleteSelectedMessages() {
        // a second confirmation while the messages load must not send the deletes twice
        if (deleteSelectionJob?.isActive == true) {
            return
        }
        deleteSelectionJob = lifecycleScope.launch {
            val ids = selectionDeleteIdsOrNull(
                chatViewModel.messageSelection.ids.value,
                networkMonitor.isOnline.value
            )
            if (ids == null) {
                Toast.makeText(this@ChatActivity, R.string.nc_common_error_sorry, Toast.LENGTH_LONG).show()
                return@launch
            }
            chatViewModel.messageSelection.clear()
            deleteMessages(ids)
        }
    }

    private fun copySelectedMessages() {
        lifecycleScope.launch {
            val ids = chatViewModel.messageIdsToForward(chatViewModel.messageSelection.ids.value)
            val loaded = loadSelectedMessages(ids)
            if (loaded.size != ids.size) {
                // like a forward: a copy without some of the selected messages is not done silently
                Toast.makeText(this@ChatActivity, R.string.nc_common_error_sorry, Toast.LENGTH_LONG).show()
                return@launch
            }
            val messages = loaded.filterNot { it.isDeleted }
            if (messages.isEmpty()) {
                return@launch
            }
            copyText(messages.joinToString("\n") { it.getRichText().orEmpty() })
            chatViewModel.messageSelection.clear()
        }
    }

    private fun forwardText(text: String?) {
        forward(text, null)
    }

    private fun forwardTexts(texts: List<String>) {
        forward(null, ArrayList(texts))
    }

    private fun forward(text: String?, texts: ArrayList<String>?) {
        val bundle = Bundle()
        bundle.putBoolean(BundleKeys.KEY_FORWARD_MSG_FLAG, true)
        bundle.putString(BundleKeys.KEY_FORWARD_MSG_TEXT, text)
        bundle.putStringArrayList(BundleKeys.KEY_FORWARD_MSG_TEXTS, texts)
        bundle.putString(BundleKeys.KEY_FORWARD_HIDE_SOURCE_ROOM, roomToken)

        val intent = ConversationsListActivity.createInPlaceAccountSwitchIntent(this, conversationUserId)
        startActivity(intent.putExtras(bundle))
        finish()
    }

    /**
     * Runs the request the media viewer handed over, with the chat's own handlers. The rules of the message actions
     * are checked again here, with the chat's data, so a request is never run for what the chat would not offer.
     */
    private fun runPendingMediaRequest() {
        val request = pendingMediaRequest ?: return
        // the conversation can arrive before the capabilities; the request waits for the initial-load state then
        if (currentConversation == null || !::spreedCapabilities.isInitialized) {
            return
        }
        pendingMediaRequest = null
        lifecycleScope.launch {
            val message = loadMessageOrNull(request.messageId)
            val state = message?.let { actionsStateFor(it, networkMonitor.isOnline.value) }
            if (message == null || state == null || !isMediaActionAllowed(request.action, state)) {
                Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                return@launch
            }
            when (request.action) {
                MediaViewerChatAction.REPLY -> replyTo(message)
                MediaViewerChatAction.DELETE -> deleteMessage(message)
                MediaViewerChatAction.FORWARD -> forwardFile(message)
                MediaViewerChatAction.DRAW -> startDrawingOnCopy(request.localPath)
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun loadMessageOrNull(messageId: Long): ChatMessage? =
        try {
            withTimeoutOrNull(MESSAGE_LOAD_TIMEOUT_MS) { chatViewModel.getMessageById(messageId).first() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Could not load the message of the media viewer request", e)
            null
        }

    /**
     * Opens the upload preview of the cached file, with the drawing editor on. The preview works on copies: drawing
     * and cropping write new files, the cached file and the sent message stay as they are.
     */
    private fun startDrawingOnCopy(localPath: String?) {
        val directory = FileUtils.getSharedAttachmentsDirectory(cacheDir)
        val file = localPath?.let { File(it) }
        if (directory == null || file == null || !file.isFile || !isInsideDirectory(directory, file)) {
            Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
            return
        }
        val uri = FileProvider.getUriForFile(this, BuildConfig.APPLICATION_ID, file)
        showFileAttachmentPreview(mutableListOf(uri.toString()), startDrawing = true)
    }

    /**
     * Forwards the file of [message] to a conversation to be picked. The path comes from the message in the database
     * and goes to the conversation list as the key of an entry in [PendingFileForward], never as a path in an intent.
     */
    private fun forwardFile(message: ChatMessage) {
        val path = message.fileParameters.path
        if (path.isNullOrBlank()) {
            Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
            return
        }
        val caption = message.message?.takeIf { it != "{file}" }.orEmpty()
        val key = PendingFileForward.put(PendingFileForward.Entry(conversationUserId, remoteSharePath(path), caption))
        val intent = Intent(this, ConversationsListActivity::class.java)
        intent.putExtra(BundleKeys.KEY_FORWARD_MSG_FLAG, true)
        intent.putExtra(BundleKeys.KEY_FORWARD_FILE_KEY, key)
        intent.putExtra(BundleKeys.KEY_FORWARD_HIDE_SOURCE_ROOM, roomToken)
        intent.putExtra(KEY_INTERNAL_USER_ID, conversationUserId)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(intent)
        finish()
    }

    fun remindMeLater(message: ChatMessage?) {
        Log.d(TAG, "remindMeLater called")

        val chatApiVersion = ApiUtils.getChatApiVersion(spreedCapabilities, intArrayOf(ApiUtils.API_V1, 1))

        val bundle = bundleOf()
        bundle.putString(KEY_ROOM_TOKEN, roomToken)
        bundle.putInt(BundleKeys.KEY_MESSAGE_ID, message!!.jsonMessageId)
        bundle.putInt(BundleKeys.KEY_CHAT_API_VERSION, chatApiVersion)

        binding.genericComposeView.apply {
            val shouldDismiss = mutableStateOf(false)
            setContent {
                DateTimeCompose(
                    bundle,
                    chatViewModel,
                    conversationUser
                ).GetDateTimeDialog(shouldDismiss, this@ChatActivity)
            }
        }
    }

    fun hidePinnedMessage(message: ChatMessage) {
        val url = ApiUtils.getUrlForChatMessageHiding(
            version = chatApiVersion,
            baseUrl = conversationUser.baseUrl,
            token = roomToken,
            messageId = message.jsonMessageId.toString()
        )
        chatViewModel.hidePinnedMessage(credentials!!, url, message.jsonMessageId.toLong())
    }

    fun pinMessage(message: ChatMessage) {
        val url = ApiUtils.getUrlForChatMessagePinning(
            version = chatApiVersion,
            baseUrl = conversationUser?.baseUrl,
            token = roomToken,
            messageId = message.jsonMessageId.toString()
        )
        binding.genericComposeView.apply {
            val shouldDismiss = mutableStateOf(false)
            setContent {
                GetPinnedOptionsDialog(shouldDismiss, context, viewThemeUtils) { zonedDateTime ->
                    zonedDateTime?.let {
                        chatViewModel.pinMessage(
                            credentials!!,
                            url,
                            message.jsonMessageId.toLong(),
                            pinUntil = zonedDateTime.toEpochSecond().toInt()
                        )
                    } ?: chatViewModel.pinMessage(credentials!!, url, message.jsonMessageId.toLong())

                    shouldDismiss.value = true
                }
            }
        }
    }

    fun unPinMessage(message: ChatMessage) {
        val url = ApiUtils.getUrlForChatMessagePinning(
            version = chatApiVersion,
            baseUrl = conversationUser.baseUrl,
            token = roomToken,
            messageId = message.jsonMessageId.toString()
        )
        chatViewModel.unPinMessage(credentials!!, url, message.jsonMessageId.toLong())
    }

    private fun markAsRead(messageId: Int) {
        chatViewModel.markChatAsRead(messageId)
    }

    /**
     * The selected message and everything newer become unread, so the read marker moves to the message
     * right before it.
     */
    fun markAsUnread(chatMessage: ChatMessage) {
        val lastReadMessage = ChatViewModel.readMarkerForMarkingUnread(
            chatViewModel.uiState.value.items,
            chatMessage.jsonMessageId
        ) ?: return

        chatViewModel.markChatAsUnread(lastReadMessage)
    }

    fun copyMessage(message: ChatMessage?) {
        copyText(message?.getRichText())
    }

    private fun copyText(text: String?) {
        val clipboardManager =
            getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val clipData = ClipData.newPlainText(
            resources?.getString(R.string.nc_app_product_name),
            text
        )
        clipboardManager.setPrimaryClip(clipData)
    }

    fun copyMessageLink(message: ChatMessage) {
        val baseUrl = conversationUser?.baseUrl
        if (baseUrl.isNullOrEmpty()) {
            logger.e(TAG, "Failed to copy message link because baseUrl is null or empty")
            Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
            return
        }

        val messageLink = UriUtils.getMessageLink(baseUrl, roomToken, message.jsonMessageId.toLong())

        val clipboardManager =
            getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val clipData = ClipData.newPlainText(
            resources?.getString(R.string.nc_app_product_name),
            messageLink
        )
        clipboardManager.setPrimaryClip(clipData)

        Snackbar.make(binding.root, R.string.nc_common_copy_success, Snackbar.LENGTH_SHORT).show()
    }

    fun translateMessage(message: ChatMessage?) {
        val bundle = Bundle()
        bundle.putString(BundleKeys.KEY_TRANSLATE_MESSAGE, message?.getRichText())

        val intent = Intent(this, TranslateActivity::class.java)
        intent.putExtra(KEY_INTERNAL_USER_ID, conversationUserId)
        intent.putExtras(bundle)
        startActivity(intent)
    }

    fun share(message: ChatMessage) {
        val sharedFile = FileUtils.resolveSharedAttachmentFile(applicationContext.cacheDir, message.fileParameters.name)
        if (sharedFile == null) {
            logger.e(TAG, "Refused to share file with unsafe name: ${message.fileParameters.name}")
            Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
            return
        }
        path = sharedFile.absolutePath
        val shareUri = FileProvider.getUriForFile(
            this,
            BuildConfig.APPLICATION_ID,
            sharedFile
        )

        val shareIntent: Intent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_STREAM, shareUri)
            type = Mimetype.IMAGE_PREFIX_GENERIC
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, resources.getText(R.string.send_to)))
    }

    fun checkIfSharable(message: ChatMessage) {
        val file = FileUtils.resolveSharedAttachmentFile(context.cacheDir, message.fileParameters.name)
        if (file == null) {
            logger.e(TAG, "Refused to check sharability of file with unsafe name: ${message.fileParameters.name}")
            Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
            return
        }
        path = file.absolutePath
        if (file.exists()) {
            share(message)
        } else {
            downloadFileToCache(message, false) {
                share(message)
            }
        }
    }

    private fun showSaveToStorageWarning(message: ChatMessage) {
        val saveFragment: DialogFragment = SaveToStorageDialogFragment.newInstance(
            message.fileParameters.name
        )
        saveFragment.show(
            supportFragmentManager,
            SaveToStorageDialogFragment.TAG
        )
    }

    fun checkIfSaveable(message: ChatMessage) {
        val file = FileUtils.resolveSharedAttachmentFile(context.cacheDir, message.fileParameters.name)
        if (file == null) {
            logger.e(TAG, "Refused to check saveability of file with unsafe name: ${message.fileParameters.name}")
            Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
            return
        }
        path = file.absolutePath
        if (file.exists()) {
            showSaveToStorageWarning(message)
        } else {
            downloadFileToCache(message, false) {
                showSaveToStorageWarning(message)
            }
        }
    }

    fun shareToNotes(message: ChatMessage) {
        if (!hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.NOTE_TO_SELF)) {
            return
        }

        val apiVersion = ApiUtils.getConversationApiVersion(
            conversationUser!!,
            intArrayOf(ApiUtils.API_V4, ApiUtils.API_V3, 1)
        )

        this.lifecycleScope.launch {
            val noteToSelfConversation = chatViewModel.checkForNoteToSelf(
                ApiUtils.getCredentials(conversationUser!!.username, conversationUser!!.token)!!,
                ApiUtils.getUrlForNoteToSelf(
                    apiVersion,
                    conversationUser!!.baseUrl
                )
            )

            if (noteToSelfConversation != null) {
                var shareUri: Uri? = null
                var metaData = ""
                var objectId = ""
                if (message.hasFileAttachment) {
                    val file = FileUtils.resolveSharedAttachmentFile(context.cacheDir, message.fileParameters.name)
                    if (file == null) {
                        logger.e(TAG, "Refused to share to notes file with unsafe name: ${message.fileParameters.name}")
                        Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                        return@launch
                    }
                    path = file.absolutePath
                    shareUri = FileProvider.getUriForFile(
                        context,
                        BuildConfig.APPLICATION_ID,
                        file
                    )

                    grantUriPermission(
                        applicationContext.packageName,
                        shareUri,
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } else if (message.hasGeoLocation) {
                    objectId = message.geoLocationParameters.id!!
                    val name = message.geoLocationParameters.name
                    val lat = message.geoLocationParameters.latitude
                    val lon = message.geoLocationParameters.longitude
                    metaData =
                        "{\"type\":\"geo-location\",\"id\":\"geo:$lat,$lon\",\"latitude\":\"$lat\"," +
                        "\"longitude\":\"$lon\",\"name\":\"$name\"}"
                }

                shareToNotes(shareUri, noteToSelfConversation.token, message, objectId, metaData)
            } else {
                logger.e(TAG, "Failed to share to notes because note to self conversation is null")
                Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private suspend fun shareToNotes(
        shareUri: Uri?,
        roomToken: String,
        message: ChatMessage,
        objectId: String,
        metaData: String
    ) {
        val type = message.getCalculateMessageType()
        when (type) {
            ChatMessage.MessageType.VOICE_MESSAGE -> {
                uploadFile(
                    shareUri.toString(),
                    true,
                    roomToken = roomToken,
                    caption = "",
                    replyToMessageId = getReplyToMessageId(),
                    displayName = currentConversation?.displayName ?: ""
                )
                showSnackBar(roomToken)
            }

            ChatMessage.MessageType.SINGLE_NC_ATTACHMENT_MESSAGE -> {
                val caption = if (message.message != "{file}") message.message else ""
                if (null != shareUri) {
                    val fileIsCached = runProviderCall(
                        onFailure = { e -> Log.d(TAG, "$shareUri is not cached, downloading it first: ${e.message}") }
                    ) {
                        withContext(Dispatchers.IO) { context.contentResolver.openInputStream(shareUri)?.close() }
                        true
                    } == true
                    val uploadToNotes = {
                        uploadFile(
                            fileUri = shareUri.toString(),
                            isVoiceMessage = false,
                            caption = caption!!,
                            roomToken = roomToken,
                            replyToMessageId = getReplyToMessageId(),
                            displayName = currentConversation?.displayName ?: ""
                        )
                        showSnackBar(roomToken)
                    }
                    if (fileIsCached) {
                        uploadToNotes()
                    } else {
                        downloadFileToCache(message, false, uploadToNotes)
                    }
                }
            }

            ChatMessage.MessageType.SINGLE_NC_GEOLOCATION_MESSAGE -> {
                val apiVersion = ApiUtils.getChatApiVersion(spreedCapabilities, intArrayOf(1))
                chatViewModel.shareLocationToNotes(
                    credentials!!,
                    ApiUtils.getUrlToSendLocation(apiVersion, conversationUser!!.baseUrl!!, roomToken),
                    ApiUtils.getUrlForChat(apiVersion, conversationUser!!.baseUrl!!, roomToken),
                    "geo-location",
                    objectId,
                    metaData
                )
                showSnackBar(roomToken)
            }

            ChatMessage.MessageType.REGULAR_TEXT_MESSAGE -> {
                val apiVersion = ApiUtils.getChatApiVersion(spreedCapabilities, intArrayOf(1))
                chatViewModel.shareToNotes(
                    credentials!!,
                    ApiUtils.getUrlForChat(apiVersion, conversationUser!!.baseUrl!!, roomToken),
                    message.message!!,
                    conversationUser!!.displayName!!
                )
                showSnackBar(roomToken)
            }

            else -> {}
        }
    }

    fun showSnackBar(roomToken: String) {
        val snackBar = Snackbar.make(binding.root, R.string.nc_message_sent, Snackbar.LENGTH_LONG)
        snackBar.view.setOnClickListener {
            openNoteToSelfConversation(roomToken)
        }
        snackBar.show()
    }

    fun openNoteToSelfConversation(noteToSelfRoomToken: String) {
        val chatIntent = createIntent(context, conversationUserId, noteToSelfRoomToken)
        chatIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(chatIntent)
    }

    fun openInFilesApp(message: ChatMessage) {
        val keyID = message.fileParameters.id
        val link = message.fileParameters.link
        if (keyID.isEmpty() || link.isEmpty()) {
            logger.e(TAG, "Failed to open in files app because keyID or link is empty")
            Snackbar.make(binding.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
            return
        }
        val fileViewerUtils = FileViewerUtils(this, conversationUser)
        fileViewerUtils.openFileInFilesApp(link, keyID)
    }

    private fun hasVisibleItems(message: ChatMessage): Boolean =
        !message.isDeleted ||
            // copy message
            message.replyable ||
            // reply to
            message.replyable &&
            // reply privately
            conversationUser?.userId?.isNotEmpty() == true &&
            conversationUser!!.userId != "?" &&
            message.actorType.equals("users") &&
            message.actorId != currentConversation?.actorId &&
            currentConversation?.type != ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL ||
            isShowMessageDeletionButton(message) ||
            // delete
            ChatMessage.MessageType.REGULAR_TEXT_MESSAGE == message.getCalculateMessageType() ||
            // forward
            ChatMessage.MessageType.SYSTEM_MESSAGE != message.getCalculateMessageType()

    private fun isShowMessageDeletionButton(message: ChatMessage): Boolean {
        if (!::spreedCapabilities.isInitialized) {
            return false
        }
        val isUserAllowedByPrivileges = userAllowedByPrivilages(message)

        val isOlderThanSixHours = message
            .createdAt
            .before(Date(System.currentTimeMillis() - AGE_THRESHOLD_FOR_DELETE_MESSAGE))
        val hasDeleteMessagesUnlimitedCapability = hasSpreedFeatureCapability(
            spreedCapabilities,
            SpreedFeatures.DELETE_MESSAGES_UNLIMITED
        )

        return when {
            !isUserAllowedByPrivileges -> false
            !hasDeleteMessagesUnlimitedCapability && isOlderThanSixHours -> false
            message.systemMessageType != ChatMessage.SystemMessageType.DUMMY -> false
            message.isDeleted -> false
            !hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.DELETE_MESSAGES) -> false
            participantPermissionsFlow.value?.hasChatPermission() != true -> false
            hasDeleteMessagesUnlimitedCapability -> true
            else -> true
        }
    }

    fun userAllowedByPrivilages(message: ChatMessage): Boolean {
        val isUserAllowedByPrivileges = if (message.actorId == conversationUser!!.userId) {
            true
        } else {
            ConversationUtils.canModerate(currentConversation!!, spreedCapabilities)
        }
        return isUserAllowedByPrivileges
    }

    @Subscribe(threadMode = ThreadMode.BACKGROUND)
    fun onMessageEvent(webSocketCommunicationEvent: WebSocketCommunicationEvent) {
        when (webSocketCommunicationEvent.type) {
            "roomUpdated" -> {
                // With HPB, the signaling server sends a "room" message when room properties change
                // (e.g. lobby state) while already in the room. Refresh room details so the DB is
                // updated and observeLobbyState() can react to the new lobby state.
                if (webSocketCommunicationEvent.hashMap?.get(Globals.ROOM_TOKEN) == roomToken) {
                    chatViewModel.getRoom(roomToken)
                }
            }
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onMessageEvent(userMentionClickEvent: UserMentionClickEvent) {
        if (currentConversation?.type != ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL ||
            currentConversation?.name != userMentionClickEvent.userId
        ) {
            joinOneToOneConversation(userMentionClickEvent.userId)
        }
    }

    @Composable
    private fun AttachmentSheetHost() {
        val model = attachmentSheetModel ?: return
        val callbacks = remember {
            AttachmentSheetCallbacks(
                onAction = { runAttachmentAction(it) },
                onTakePhoto = {
                    attachmentSheetModel = null
                    takePhotoWithInAppCamera()
                },
                onSend = {
                    attachmentSheetModel = null
                    onChooseFileResult(it)
                },
                onDismiss = { attachmentSheetModel = null }
            )
        }
        AttachmentSheet(model = model, callbacks = callbacks)
    }

    fun showAttachmentSheet() {
        attachmentSheetModel = buildAttachmentSheetModel()
    }

    private fun buildAttachmentSheetModel(): AttachmentSheetModel? {
        val conversation = currentConversation ?: return null
        val actions = resolveAttachmentActions(
            AttachmentVisibilityInput(
                isRemoteConversation = !conversation.remoteServer.isNullOrEmpty(),
                hasGeoLocationCapability = hasSpreedFeatureCapability(
                    spreedCapabilities,
                    SpreedFeatures.GEO_LOCATION_SHARING
                ),
                hasPollsCapability = hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.TALK_POLLS),
                isOneToOneConversation = isOneToOneConversation(),
                hasThreadsCapability = hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.THREADS),
                isInsideThread = conversationThreadId != null,
                hasCamera = packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
            )
        )
        val serverName = CapabilitiesUtil.getServerName(conversationUser)
            .takeUnless { it.isNullOrEmpty() } ?: getString(R.string.nc_server_product_name)
        return AttachmentSheetModel(
            actions = actions,
            cloudLabel = getString(R.string.nc_upload_from_cloud, serverName),
            maxSelection = MAX_AMOUNT_MEDIA_FILE_PICKER,
            livePreviewEnabled = !(CallActivity.active || !isNotInCall())
        )
    }

    private fun runAttachmentAction(action: AttachmentAction) {
        attachmentSheetModel = null
        when (action) {
            AttachmentAction.PICTURE_FROM_CAM -> takePhotoWithInAppCamera()
            AttachmentAction.VIDEO_FROM_CAM -> sendVideoFromCamIntent()
            AttachmentAction.GALLERY -> showGalleryPicker()
            AttachmentAction.FILE_FROM_LOCAL -> sendSelectLocalFileIntent()
            AttachmentAction.FILE_FROM_CLOUD -> showBrowserScreen()
            AttachmentAction.CREATE_THREAD -> createThread()
            AttachmentAction.CREATE_POLL -> createPoll()
            AttachmentAction.SHARE_LOCATION -> showShareLocationScreen()
            AttachmentAction.SHARE_CONTACT -> sendChooseContactIntent()
        }
    }

    private fun takePhotoWithInAppCamera() {
        if (!permissionUtil.isCameraPermissionGranted()) {
            pendingInAppPhoto = true
            requestCameraPermissions()
        } else {
            takePhotoInApp.launch(Unit)
        }
    }

    private fun sendVideoFromCamIntent() {
        if (!permissionUtil.isCameraPermissionGranted()) {
            pendingInAppPhoto = false
            requestCameraPermissions()
        } else {
            Intent(MediaStore.ACTION_VIDEO_CAPTURE).also { takeVideoIntent ->
                takeVideoIntent.resolveActivity(packageManager)?.also {
                    val videoFile = createAttachmentFile(R.string.nc_video_filename, VIDEO_SUFFIX)

                    videoFile?.also {
                        pendingCameraUri = FileProvider.getUriForFile(context, context.packageName, it)
                        takeVideoIntent.putExtra(MediaStore.EXTRA_OUTPUT, pendingCameraUri)
                        takeVideoIntent.addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                        startPickCameraIntentForResult.launch(takeVideoIntent)
                    }
                }
            }
        }
    }

    private fun createPoll() {
        val pollVoteDialog = PollCreateDialogFragment.newInstance(conversationUser, roomToken)
        pollVoteDialog.show(supportFragmentManager, TAG)
    }

    private fun createThread() {
        messageInputViewModel.startThreadCreation()
    }

    private fun refreshRecentThreadsWhenOnline() {
        recentThreadsRefreshJob?.cancel()
        recentThreadsRefreshJob = lifecycleScope.launch {
            networkMonitor.isOnline.first { it }
            chatViewModel.refreshRecentThreads()
        }
    }

    private fun ThreadInfoDto.toMenuItem(): RecentThreadMenuItem? {
        val thread = thread ?: return null
        val preview = messagePreview()
        return RecentThreadMenuItem(
            threadId = thread.id.toLong(),
            title = thread.title,
            subtitle = if (preview.author.isEmpty() || preview.text.isEmpty()) {
                preview.text
            } else {
                "${preview.author}: ${preview.text}"
            }
        )
    }

    private fun isChatThread(): Boolean = conversationThreadId != null && conversationThreadId!! > 0

    fun openThread(messageId: Long) {
        val bundle = Bundle()
        bundle.putLong(KEY_THREAD_ID, messageId)
        val chatIntent = createIntent(context, conversationUserId, roomToken, bundle)
        startActivity(chatIntent)
    }

    fun openThreadsOverview() {
        val threadsUrl = ApiUtils.getUrlForRecentThreads(
            version = 1,
            baseUrl = conversationUser!!.baseUrl,
            token = roomToken
        )

        val bundle = Bundle()
        bundle.putString(KEY_ROOM_TOKEN, roomToken)
        bundle.putString(ThreadsOverviewActivity.KEY_APPBAR_TITLE, getString(R.string.recent_threads))
        bundle.putString(ThreadsOverviewActivity.KEY_THREADS_SOURCE_URL, threadsUrl)

        val threadsOverviewIntent = Intent(context, ThreadsOverviewActivity::class.java)
        threadsOverviewIntent.putExtras(bundle)
        threadsOverviewIntent.putExtra(KEY_INTERNAL_USER_ID, conversationUserId)
        startActivity(threadsOverviewIntent)
    }

    override fun joinAudioCall() {
        startACall(true, false)
    }

    override fun joinVideoCall() {
        startACall(false, false)
    }

    private fun logConversationInfos(methodName: String) {
        Log.d(TAG, " |-----------------------------------------------")
        Log.d(TAG, " | method: $methodName")
        Log.d(TAG, " | ChatActivity: " + System.identityHashCode(this).toString())
        Log.d(TAG, " | roomToken: $roomToken")
        Log.d(TAG, " | currentConversation?.displayName: ${currentConversation?.displayName}")
        Log.d(TAG, " | sessionIdAfterRoomJoined: $sessionIdAfterRoomJoined")
        Log.d(TAG, " |-----------------------------------------------")
    }

    fun shareMessageText(message: String) {
        val sendIntent: Intent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, message)
            type = "text/plain"
        }
        val shareIntent = Intent.createChooser(sendIntent, getString(R.string.share))
        startActivity(shareIntent)
    }

    fun joinOneToOneConversation(userId: String) {
        val apiVersion =
            ApiUtils.getConversationApiVersion(conversationUser!!, intArrayOf(ApiUtils.API_V4, 1))
        val retrofitBucket = ApiUtils.getRetrofitBucketForCreateRoom(
            version = apiVersion,
            baseUrl = conversationUser?.baseUrl!!,
            roomType = ROOM_TYPE_ONE_TO_ONE,
            source = ACTOR_TYPE,
            invite = userId
        )
        chatViewModel.createRoom(
            credentials!!,
            retrofitBucket.url!!,
            retrofitBucket.queryMap!!
        )
    }

    @Suppress("LongParameterList")
    fun uploadFile(
        fileUri: String,
        isVoiceMessage: Boolean,
        caption: String = "",
        roomToken: String = "",
        replyToMessageId: Int? = null,
        displayName: String,
        compressImages: Boolean = false,
        uploadId: String? = null,
        order: Int = 1,
        allowUpdate: Boolean = false
    ) {
        chatViewModel.uploadFile(
            fileUri,
            isVoiceMessage,
            caption,
            roomToken,
            replyToMessageId,
            displayName,
            compressImages,
            uploadId,
            order,
            allowUpdate
        )
        cancelReply()
    }

    fun cancelReply() {
        messageInputViewModel.cancelReply()
    }

    fun cancelCreateThread() {
        messageInputViewModel.cancelCreateThread()
    }

    companion object {
        private const val VIDEO_PREVIEW_MAX_WIDTH_FRACTION = 0.75f
        val TAG = ChatActivity::class.java.simpleName

        /**
         * Creates an intent that opens the conversation [roomToken] of the account with the internal id [userId].
         */
        fun createIntent(context: Context, userId: Long, roomToken: String, extras: Bundle? = null): Intent =
            Intent(context, ChatActivity::class.java).apply {
                extras?.let { putExtras(it) }
                putExtra(KEY_ROOM_TOKEN, roomToken)
                putExtra(KEY_INTERNAL_USER_ID, userId)
            }
        private const val MAX_RECENT_THREADS_IN_MENU = 5
        private const val CONTENT_TYPE_CALL_STARTED: Byte = 1
        private const val CONTENT_TYPE_SYSTEM_MESSAGE: Byte = 2
        private const val CONTENT_TYPE_UNREAD_NOTICE_MESSAGE: Byte = 3
        private const val CONTENT_TYPE_LOCATION: Byte = 4
        private const val CONTENT_TYPE_VOICE_MESSAGE: Byte = 5
        private const val CONTENT_TYPE_POLL: Byte = 6
        private const val CONTENT_TYPE_LINK_PREVIEW: Byte = 7
        private const val CONTENT_TYPE_DECK_CARD: Byte = 8
        private const val UNREAD_MESSAGES_MARKER_ID = -1
        private const val GET_ROOM_INFO_DELAY_NORMAL: Long = 30000
        private const val GET_ROOM_INFO_DELAY_LOBBY: Long = 5000
        private const val MILLIS_250 = 250L
        private const val MESSAGE_LOAD_TIMEOUT_MS = 10_000L
        private const val MILLIS_150 = 150L
        private const val MILLIS_1000 = 1000L
        private const val FLOAT_100 = 100f
        private const val AGE_THRESHOLD_FOR_DELETE_MESSAGE: Int = 21600000 // (6 hours in millis = 6 * 3600 * 1000)
        private const val REQUEST_SHARE_FILE_PERMISSION: Int = 221
        private const val REQUEST_RECORD_AUDIO_PERMISSION = 222
        private const val REQUEST_READ_CONTACT_PERMISSION = 234
        private const val REQUEST_CAMERA_PERMISSION = 223
        private const val REQUEST_VIDEO_RECORD_PERMISSIONS = 224
        private const val FILE_DATE_PATTERN = "yyyy-MM-dd HH-mm-ss"
        private const val KEY_SHARED_TEXT_TAKEN = "sharedTextTaken"
        private const val KEY_SHARED_FILES_TAKEN = "sharedFilesTaken"
        private const val VIDEO_SUFFIX = ".mp4"
        private const val PICTURE_SUFFIX = ".jpg"
        private const val VOICE_MESSAGE_SEEKBAR_BASE = 1000
        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val MESSAGE_PULL_LIMIT = 100
        private const val INVITE_LENGTH = 6
        private const val ACTOR_LENGTH = 6
        private const val CHUNK_SIZE: Int = 10
        private const val NOTIFICATION_LEVEL_ALWAYS = 1
        private const val NOTIFICATION_LEVEL_MENTION_AND_CALLS = 2
        private const val NOTIFICATION_LEVEL_NEVER = 3
        private const val ONE_SECOND_IN_MILLIS = 1000
        private const val MILLISEC_15: Long = 15
        private const val FIVE_MINUTES_IN_SECONDS: Long = 300
        private const val ROOM_TYPE_ONE_TO_ONE = "1"
        private const val ACTOR_TYPE = "users"
        const val NO_OFFLINE_MESSAGES_FOUND = "NO_OFFLINE_MESSAGES_FOUND"
        private const val NO_MORE_RESULTS_TOAST_THROTTLE_MS: Long = 2000
        const val OUT_OF_OFFICE_ALPHA = 76
        const val ZERO_INDEX = 0
        const val ONE_INDEX = 1
        const val MAX_AMOUNT_MEDIA_FILE_PICKER = 10
        private const val SEARCH_PENDING_SCROLL_RETRY_MAX = 20
        private const val SEARCH_PENDING_SCROLL_RETRY_DELAY_MS = 250L
        private const val SEARCH_CENTER_TOLERANCE_PX = 2f
        private const val SEARCH_CENTER_STABILIZE_ATTEMPTS = 8
        private const val SEARCH_CENTER_STABILIZE_DELAY_MS = 200L
    }
}

/**
 * The reply is only kept in the view model, so it is gone when the activity was recreated.
 * The saved draft still holds it, so use it as fallback before falling back to the thread.
 */
internal fun resolveReplyToMessageId(replyMessageId: Int?, draftQuotedJsonId: Int?, threadId: Int?): Int {
    val replyId = replyMessageId?.takeIf { it != 0 } ?: draftQuotedJsonId?.takeIf { it != 0 }
    return replyId ?: threadId ?: 0
}

/**
 * Feedback is for the user starting or ending a recording, not for an activity which only shows the state again.
 */
internal fun shouldVibrateOnRecordingChange(previous: Boolean?, current: Boolean): Boolean =
    current != (previous ?: false)
