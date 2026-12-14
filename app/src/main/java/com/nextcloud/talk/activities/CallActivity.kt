/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2025 Julius Linus <juliuslinus1@gmail.com>
 * SPDX-FileCopyrightText: 2023 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-FileCopyrightText: 2022 Tim Krüger <t@timkrueger.me>
 * SPDX-FileCopyrightText: 2017-2018 Mario Danic <mario@lovelyhq.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.activities

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.PendingIntent
import android.app.RemoteAction
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.Log
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.View
import android.view.View.OnTouchListener
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import autodagger.AutoInjector
import com.bluelinelabs.logansquare.LoganSquare
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.nextcloud.talk.R
import com.nextcloud.talk.api.NcApi
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.application.NextcloudTalkApplication.Companion.sharedApplication
import com.nextcloud.talk.call.AndroidScreenCapture
import com.nextcloud.talk.call.CallParticipantList
import com.nextcloud.talk.call.LocalScreenShareController
import com.nextcloud.talk.call.LocalStateBroadcaster
import com.nextcloud.talk.call.LocalStateBroadcasterMcu
import com.nextcloud.talk.call.LocalStateBroadcasterNoMcu
import com.nextcloud.talk.call.MediaConstraintsHelper
import com.nextcloud.talk.call.MessageSender
import com.nextcloud.talk.call.MessageSenderMcu
import com.nextcloud.talk.call.MessageSenderNoMcu
import com.nextcloud.talk.call.PhoneCallMediaPause
import com.nextcloud.talk.call.e2ee.CallEncryption
import com.nextcloud.talk.call.e2ee.FrameKeyRing
import com.nextcloud.talk.call.MutableLocalCallParticipantModel
import com.nextcloud.talk.call.ReactionAnimator
import com.nextcloud.talk.call.ScreenCapture
import com.nextcloud.talk.call.TelecomAudioDevices
import com.nextcloud.talk.call.TelecomAudioRoute
import com.nextcloud.talk.call.TelecomManager
import com.nextcloud.talk.call.TelecomMuteSync
import com.nextcloud.talk.call.components.CALL_VIEW_MODE_BUTTON_SIZE
import com.nextcloud.talk.call.components.CallViewMode
import com.nextcloud.talk.call.components.CallViewModeButton
import com.nextcloud.talk.call.components.ParticipantGrid
import com.nextcloud.talk.call.components.ParticipantSpeakerView
import com.nextcloud.talk.call.components.SelfVideoView
import com.nextcloud.talk.call.components.screenshare.ScreenShareComponent
import com.nextcloud.talk.camera.BackgroundBlurFrameProcessor
import com.nextcloud.talk.camera.ImageSegmenterHelper
import com.nextcloud.talk.camera.BlurBackgroundViewModel
import com.nextcloud.talk.camera.BlurBackgroundViewModel.BackgroundBlurOn
import com.nextcloud.talk.chat.ChatActivity
import com.nextcloud.talk.callnotification.CallNotificationActivity
import com.nextcloud.talk.contacts.CompanionClass.Companion.KEY_HIDE_ALREADY_EXISTING_PARTICIPANTS
import com.nextcloud.talk.contacts.CompanionClass.Companion.KEY_SELECTED_PARTICIPANTS
import com.nextcloud.talk.contacts.ContactsActivity
import com.nextcloud.talk.conversationinfo.viewmodel.ConversationInfoViewModel
import com.nextcloud.talk.conversationlist.ConversationsListActivity
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.databinding.CallActivityBinding
import com.nextcloud.talk.events.ConfigurationChangeEvent
import com.nextcloud.talk.events.NetworkEvent
import com.nextcloud.talk.events.ProximitySensorEvent
import com.nextcloud.talk.events.WebSocketCommunicationEvent
import com.nextcloud.talk.extensions.getParcelableArrayListExtraProvider
import com.nextcloud.talk.models.ExternalSignalingServer
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import com.nextcloud.talk.models.json.capabilities.CapabilitiesOverall
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.models.json.conversations.RoomOverall
import com.nextcloud.talk.models.json.generic.GenericOverall
import com.nextcloud.talk.models.json.participants.ParticipantDto
import com.nextcloud.talk.models.json.signaling.DataChannelMessageDto
import com.nextcloud.talk.models.json.signaling.NCSignalingMessageDto
import com.nextcloud.talk.models.json.signaling.SignalingDto
import com.nextcloud.talk.models.json.signaling.SignalingOverall
import com.nextcloud.talk.models.json.signaling.settings.SignalingSettingsDto
import com.nextcloud.talk.models.json.signaling.settings.SignalingSettingsOverall
import com.nextcloud.talk.raisehand.viewmodel.RaiseHandViewModel
import com.nextcloud.talk.raisehand.viewmodel.RaiseHandViewModel.LoweredHandState
import com.nextcloud.talk.raisehand.viewmodel.RaiseHandViewModel.RaisedHandState
import com.nextcloud.talk.repositories.conversations.ConversationsRepository
import com.nextcloud.talk.services.CallForegroundService
import com.nextcloud.talk.services.CallOverlayUiState
import com.nextcloud.talk.services.CallUiEffect
import com.nextcloud.talk.services.CallUiState
import com.nextcloud.talk.services.HangupTrigger
import com.nextcloud.talk.services.NewIntentDecision
import com.nextcloud.talk.signaling.SignalingMessageReceiver
import com.nextcloud.talk.signaling.SignalingMessageReceiver.CallParticipantMessageListener
import com.nextcloud.talk.signaling.SignalingMessageReceiver.LocalParticipantMessageListener
import com.nextcloud.talk.signaling.SignalingMessageReceiver.OfferMessageListener
import com.nextcloud.talk.signaling.SignalingMessageSender
import com.nextcloud.talk.ui.LocalImageAuthHeader
import com.nextcloud.talk.ui.dialog.AudioOutputDialog
import com.nextcloud.talk.ui.dialog.MoreCallActionsDialog
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.AppTasks
import com.nextcloud.talk.utils.bundle.BundleKeys
import com.nextcloud.talk.utils.taskIdCompat
import com.nextcloud.talk.utils.CapabilitiesUtil.hasSpreedFeatureCapability
import com.nextcloud.talk.utils.NotificationUtils.getCallRingtoneUri
import com.nextcloud.talk.utils.ParticipantPermissions
import com.nextcloud.talk.utils.ReceiverFlag
import com.nextcloud.talk.utils.SpreedFeatures
import com.nextcloud.talk.utils.VibrationUtils.vibrateShort
import com.nextcloud.talk.utils.animations.PulseAnimation
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CALL_VOICE_ONLY
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_RECORDING_STATE
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_START_CALL_AFTER_ROOM_SWITCH
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_SWITCH_TO_ROOM
import com.nextcloud.talk.utils.finishAndRemoveTaskIfPresent
import com.nextcloud.talk.utils.isShareTask
import com.nextcloud.talk.utils.moveToFrontIfPresent
import com.nextcloud.talk.utils.permissions.LocalNetworkPermission
import com.nextcloud.talk.utils.permissions.PlatformPermissionUtil
import com.nextcloud.talk.utils.power.PowerManagerUtils
import com.nextcloud.talk.utils.registerPermissionHandlerBroadcastReceiver
import com.nextcloud.talk.utils.singletons.ApplicationWideCurrentRoomHolder
import com.nextcloud.talk.utils.startActivityIfPresent
import com.nextcloud.talk.utils.taskInfoOrNull
import com.nextcloud.talk.viewmodels.CallRecordingViewModel
import com.nextcloud.talk.viewmodels.CallRecordingViewModel.RecordingConfirmStopState
import com.nextcloud.talk.viewmodels.CallRecordingViewModel.RecordingErrorState
import com.nextcloud.talk.viewmodels.CallRecordingViewModel.RecordingStartedState
import com.nextcloud.talk.viewmodels.CallRecordingViewModel.RecordingStartingState
import com.nextcloud.talk.webrtc.PeerConnectionWrapper
import com.nextcloud.talk.webrtc.PeerConnectionWrapper.PeerConnectionObserver
import com.nextcloud.talk.webrtc.WebRTCUtils
import com.nextcloud.talk.webrtc.WebRtcAudioManager
import com.nextcloud.talk.webrtc.WebRtcAudioManager.AudioDevice
import com.nextcloud.talk.webrtc.WebSocketConnectionHelper
import com.nextcloud.talk.webrtc.WebSocketInstance
import io.reactivex.Observable
import io.reactivex.Observer
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cache
import org.apache.commons.lang3.StringEscapeUtils
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.CameraVideoCapturer.CameraSwitchHandler
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.Logging
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnection.IceConnectionState
import org.webrtc.PeerConnectionFactory
import org.webrtc.RendererCommon
import org.webrtc.SoftwareVideoDecoderFactory
import org.webrtc.SoftwareVideoEncoderFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.io.IOException
import java.util.Objects
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import kotlin.math.abs

@AutoInjector(NextcloudTalkApplication::class)
@Suppress("TooManyFunctions", "ReturnCount", "LargeClass")
class CallActivity : CallBaseActivity() {
    @JvmField
    @Inject
    var ncApi: NcApi? = null

    @JvmField
    @Inject
    var cache: Cache? = null

    @JvmField
    @Inject
    var permissionUtil: PlatformPermissionUtil? = null

    @Inject
    lateinit var telecomManager: TelecomManager

    @Inject
    lateinit var conversationsRepository: ConversationsRepository

    @Inject
    lateinit var viewModelFactory: ViewModelProvider.Factory
    lateinit var callViewModel: CallViewModel

    var audioManager: WebRtcAudioManager? = null
    var callRecordingViewModel: CallRecordingViewModel? = null
    var raiseHandViewModel: RaiseHandViewModel? = null
    val blurBackgroundViewModel: BlurBackgroundViewModel = BlurBackgroundViewModel()
    private var mReceiver: BroadcastReceiver? = null
    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var screenSharePeerConnectionFactory: PeerConnectionFactory? = null
    private var audioConstraints: MediaConstraints? = null
    private var videoConstraints: MediaConstraints? = null
    private var sdpConstraints: MediaConstraints? = null
    private var sdpConstraintsForMCUPublisher: MediaConstraints? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoCapturer: VideoCapturer? = null
    private var rootEglBase: EglBase? = null
    private var signalingDisposable: Disposable? = null
    private var nickSendingDisposable: Disposable? = null
    private var iceServers: MutableList<PeerConnection.IceServer>? = null
    private var cameraEnumerator: CameraEnumerator? = null
    lateinit var conversationUser: User
    private var localStream: MediaStream? = null
    private val peerConnectionWrapperList: MutableList<PeerConnectionWrapper> = CopyOnWriteArrayList()
    private var videoOn = false
    private var microphoneOn = false
    private val phoneCallMediaPause = PhoneCallMediaPause()
    private var isProximityNear = false
    private val callControlHandler = Handler()
    private val callInfosHandler = Handler()
    private val cameraSwitchHandler = Handler()

    private val callTimeHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var callForegroundService: CallForegroundService? = null
    private var isBoundToService = false
    private var pendingNewIntent: Intent? = null
    private var pendingRestartIntent: Intent? = null
    private var recordingConsentDialog: AlertDialog? = null

    @Volatile
    private var lastUiState: CallUiState = CallUiState()

    val uiState: CallUiState
        get() = callForegroundService?.uiState?.value ?: lastUiState

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (isFinishing || isDestroyed) {
                unbindFromCallForegroundService()
                return
            }
            val boundService = (service as? CallForegroundService.LocalBinder)?.getService() ?: return
            callForegroundService = boundService
            attachToService(boundService)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            callForegroundService = null
            isBoundToService = false
        }
    }

    // push to talk
    private var isPushToTalkActive = false
    private var pulseAnimation: PulseAnimation? = null
    private val internalSignalingMessageReceiver = InternalSignalingMessageReceiver()
    private var signalingMessageReceiver: SignalingMessageReceiver? = null
    private val internalSignalingMessageSender = InternalSignalingMessageSender()
    private var signalingMessageSender: SignalingMessageSender? = null
    private var messageSender: MessageSender? = null
    private val localCallParticipantModel: MutableLocalCallParticipantModel = MutableLocalCallParticipantModel()
    private var localStateBroadcaster: LocalStateBroadcaster? = null
    private val offerAnswerNickProviders: MutableMap<String?, OfferAnswerNickProvider?> = HashMap()
    private val callParticipantMessageListeners: MutableMap<String?, CallParticipantMessageListener> = HashMap()
    private val selfPeerConnectionObserver: PeerConnectionObserver = CallActivitySelfPeerConnectionObserver()

    private val localScreenShareController = LocalScreenShareController(ScreenShareHost()) { runOnUiThread(it) }

    // The permission from signaling is more recent than the one from the conversation, so it takes precedence.
    private var signalingScreenSharePermission: Boolean? = null

    @Volatile
    var isAllowedToShareScreen = false
        private set

    private val screenSharePermissionListener = object : SignalingMessageReceiver.ParticipantListMessageListener {
        override fun onUsersInRoom(participants: MutableList<ParticipantDto?>) {
            updateScreenSharePermission(participants)
        }

        override fun onParticipantsUpdate(participants: MutableList<ParticipantDto?>) {
            updateScreenSharePermission(participants)
        }

        override fun onAllParticipantsUpdate(inCall: Long) {
            // unused atm
        }
    }

    private val callParticipantListObserver: CallParticipantList.Observer = object : CallParticipantList.Observer {
        override fun onCallParticipantsChanged(
            joined: Collection<ParticipantDto>,
            updated: Collection<ParticipantDto>,
            left: Collection<ParticipantDto>,
            unchanged: Collection<ParticipantDto>
        ) {
            handleCallParticipantsChanged(joined, updated, left, unchanged)
        }

        override fun onCallEndedForAll() {
            Log.d(TAG, "A moderator ended the call for all.")
            callForegroundService?.hangup(shutDownView = true, endCallForAll = false)
        }
    }
    private var callParticipantList: CallParticipantList? = null
    private val localParticipantMessageListener = LocalParticipantMessageListener { token ->
        callForegroundService?.hangup(shutDownView = true, endCallForAll = false, switchToRoomToken = token)
    }
    private val offerMessageListener = OfferMessageListener { sessionId, roomType, sdp, nick ->
        getOrCreatePeerConnectionWrapperForSessionIdAndType(
            sessionId,
            roomType,
            false
        )
    }
    private var externalSignalingServer: ExternalSignalingServer? = null
    private var webSocketClient: WebSocketInstance? = null
    private var webSocketConnectionHelper: WebSocketConnectionHelper? = null
    private var hasMCU = false
    private var hasExternalSignalingServer = false

    // set while the call waits for the local network permission before connecting to its servers; a call activity
    // recreated meanwhile starts its call anew and ignores the result
    private var isAwaitingLocalNetwork = false
    private val localNetworkPermission = LocalNetworkPermission(this, { viewThemeUtils }) {
        if (isAwaitingLocalNetwork) {
            isAwaitingLocalNetwork = false
            checkCapabilities()
        }
    }
    private var powerManagerUtils: PowerManagerUtils? = null

    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var callingSoundRequested = false

    @Volatile
    private var audioRouteReady = false

    // Set when Android did not confirm the audio route in time. Remote audio is then played on the unconfirmed route
    // instead of keeping the call silent. Separate from handler, which is cleared on every call state change.
    @Volatile
    private var audioRouteReadyTimedOut = false
    private var audioRouteReadyTimeoutScheduled = false
    private val audioRouteHandler = Handler(Looper.getMainLooper())
    private val audioRouteReadyTimeoutRunnable = Runnable { onAudioRouteReadyTimeout() }

    // Guards remoteAudioPlayoutEnabled together with adding wrappers to peerConnectionWrapperList: wrappers are
    // created on the signaling thread while the route state is updated on the main thread.
    private val remoteAudioPlayoutLock = Any()

    @Volatile
    private var remoteAudioPlayoutEnabled = false

    private var binding: CallActivityBinding? = null
    private var audioOutputDialog: AudioOutputDialog? = null
    private var moreCallActionsDialog: MoreCallActionsDialog? = null
    private var elapsedSeconds: Long = 0

    private val screenSharingPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result: ActivityResult ->
        onScreenSharingPermissionResult(result)
    }

    private val groupConversationParticipantsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result: ActivityResult ->
        if (result.resultCode == RESULT_OK) {
            val participants = result.data
                ?.getParcelableArrayListExtraProvider<AutocompleteUserDto>(KEY_SELECTED_PARTICIPANTS)
                .orEmpty()
            if (participants.isNotEmpty()) {
                moveCallToGroupConversation(participants)
            }
        }
    }

    private var requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissionMap: Map<String, Boolean> ->
        Log.d(TAG, "Permission request completed with results: $permissionMap")

        val rationaleList: MutableList<String> = ArrayList()
        val audioPermission = permissionMap[Manifest.permission.RECORD_AUDIO]
        if (audioPermission != null) {
            if (java.lang.Boolean.TRUE == audioPermission) {
                Log.d(TAG, "Microphone permission was granted")
            } else {
                Log.d(TAG, "Microphone permission is not yet granted. Request will be made for permission.")
                rationaleList.add(resources.getString(R.string.nc_microphone_permission_hint))
            }
        }
        val cameraPermission = permissionMap[Manifest.permission.CAMERA]
        if (cameraPermission != null) {
            if (java.lang.Boolean.TRUE == cameraPermission) {
                Log.d(TAG, "Camera permission was granted")
            } else {
                Log.d(TAG, "Camera permission is not yet granted. Request will be made for permission.")
                rationaleList.add(resources.getString(R.string.nc_camera_permission_hint))
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val bluetoothPermission = permissionMap[Manifest.permission.BLUETOOTH_CONNECT]
            if (bluetoothPermission != null) {
                if (java.lang.Boolean.TRUE == bluetoothPermission) {
                    enableBluetoothManager()
                } else {
                    Log.d(TAG, "Bluetooth permission is not yet granted. Request will be made for permission.")
                    // Only ask for bluetooth when already asking to grant microphone or camera access. Asking
                    // for bluetooth solely is not important enough here and would most likely annoy the user.
                    if (rationaleList.isNotEmpty()) {
                        rationaleList.add(resources.getString(R.string.nc_bluetooth_permission_hint))
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notificationPermission = permissionMap[Manifest.permission.POST_NOTIFICATIONS]
            if (notificationPermission != null) {
                if (java.lang.Boolean.TRUE == notificationPermission) {
                    Log.d(TAG, "Notification permission was granted")
                } else {
                    Log.d(TAG, "Notification permission is not yet granted. Request will be made for permission.")
                    rationaleList.add(resources.getString(R.string.nc_notification_permission_hint))
                }
            }
        }
        if (rationaleList.isNotEmpty()) {
            showRationaleDialogForSettings(rationaleList)
        }

        if (!uiState.isConnectionEstablished) {
            prepareCall()
        }
    }
    private var reactionAnimator: ReactionAnimator? = null
    private var othersInCall = false

    private lateinit var micInputAudioRecorder: AudioRecord
    private var micInputAudioRecordThread: Thread? = null
    private var isMicInputAudioThreadRunning: Boolean = false
    private val bufferSize = AudioRecord.getMinBufferSize(
        SAMPLE_RATE,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT
    )

    private var isFrontCamera by mutableStateOf(true)
    private var isSelfVideoEnabled by mutableStateOf(false)

    private fun setUpCallViewModeButton() {
        val colorScheme = viewThemeUtils.getColorScheme(this)
        binding!!.callViewModeButton.setContent {
            MaterialTheme(colorScheme = colorScheme) {
                val participantUiStates by callViewModel.participants.collectAsState()
                val viewMode by callViewModel.viewMode.collectAsState()

                // A single participant is shown fullscreen in all view modes
                if (participantUiStates.size > 1) {
                    CallViewModeButton(viewMode = viewMode) { selectedViewMode ->
                        callViewModel.setViewMode(selectedViewMode)
                        lifecycleScope.launch(Dispatchers.IO) {
                            appPreferences.callViewMode = selectedViewMode.preferenceValue
                        }
                    }
                } else {
                    // Keeps the height of the header, so the participants do not move when the button is shown
                    Spacer(modifier = Modifier.height(CALL_VIEW_MODE_BUTTON_SIZE))
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility", "Detekt.LongMethod")
    override fun onCreate(savedInstanceState: Bundle?) {
        Log.d(TAG, "onCreate")
        super.onCreate(savedInstanceState)
        sharedApplication!!.componentApplication.inject(this)
        conversationUser = setUpBoundUserOrFinish() ?: return
        if (intent.extras == null) {
            Log.d(TAG, "extras is null")
            finish()
            return
        }

        callViewModel = ViewModelProvider(this, viewModelFactory)[CallViewModel::class.java]
        if (!callViewModel.hasViewMode) {
            lifecycleScope.launch {
                val viewMode = withContext(Dispatchers.IO) {
                    CallViewMode.fromPreferenceValue(appPreferences.callViewMode)
                }
                callViewModel.restoreViewMode(viewMode)
            }
        }

        rootEglBase = EglBase.create()
        binding = CallActivityBinding.inflate(layoutInflater)
        setContentView(binding!!.root)

        applyDarkSystemBarStyle()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            ViewCompat.setOnApplyWindowInsetsListener(binding!!.callLayout) { view, insets ->
                val systemBarInsets = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout()
                )
                view.setPadding(
                    systemBarInsets.left,
                    systemBarInsets.top,
                    systemBarInsets.right,
                    systemBarInsets.bottom
                )
                WindowInsetsCompat.CONSUMED
            }
        }

        binding!!.screenShareFullscreenView.setContent {
            MaterialTheme {
                val screenShareParticipantUiState by callViewModel.activeScreenShareSession.collectAsState()
                if (screenShareParticipantUiState != null) {
                    binding!!.selfVideoViewWrapper.visibility = View.GONE
                    ScreenShareComponent(
                        participantUiState = screenShareParticipantUiState!!,
                        eglBase = rootEglBase!!,
                        onCloseIconClick = {
                            callViewModel.setActiveScreenShareSession(null)
                            initViews()
                        }
                    )
                }
            }
        }

        setUpCallViewModeButton()
        hideNavigationIfNoPipAvailable()

        powerManagerUtils = PowerManagerUtils()

        binding!!.microphoneButton.setOnTouchListener(MicrophoneButtonTouchListener())
        pulseAnimation = PulseAnimation.create().with(binding!!.microphoneButton)
            .setDuration(PULSE_ANIMATION_DURATION)
            .setRepeatCount(PulseAnimation.INFINITE)
            .setRepeatMode(PulseAnimation.REVERSE)
        reactionAnimator = ReactionAnimator(context, binding!!.reactionAnimationWrapper, viewThemeUtils)

        isBoundToService = applicationContext.bindService(
            Intent(applicationContext, CallForegroundService::class.java),
            serviceConnection,
            Context.BIND_AUTO_CREATE
        )
    }

    private fun attachToService(service: CallForegroundService) {
        val extras = intent.extras
        if (extras == null) {
            unbindFromCallForegroundService()
            finish()
            return
        }

        lifecycleScope.launch { service.uiState.collect { renderUiState(it) } }
        lifecycleScope.launch { service.uiEffects.collect { handleUiEffect(it) } }

        service.attachSession(extras, conversationUser)
        lastUiState = service.uiState.value

        binding!!.composeParticipantGrid.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalImageAuthHeader provides conversationUser.getCredentials()) {
                    val callUiState by service.uiState.collectAsState()
                    val screenShareParticipantUiState by callViewModel.activeScreenShareSession.collectAsState()
                    val participantUiStates by callViewModel.participants.collectAsState(initial = emptyList())
                    val speakers by callViewModel.speakers.collectAsState()
                    val viewMode by callViewModel.viewMode.collectAsState()
                    val speakerViewOrder by callViewModel.speakerViewOrder.collectAsState()

                    if (screenShareParticipantUiState == null) {
                        if (viewMode.isSpeakerView) {
                            ParticipantSpeakerView(
                                eglBase = rootEglBase!!,
                                participantUiStates = participantUiStates,
                                speakerViewOrder = speakerViewOrder,
                                isParticipantBarVisible = viewMode == CallViewMode.SPEAKER_WITH_PARTICIPANT_BAR,
                                isVoiceOnlyCall = callUiState.isVoiceOnlyCall,
                                onVisibleSessionKeysChanged = callViewModel::setVisibleSessionKeys,
                                onScreenShareIconClick = { callViewModel.setActiveScreenShareSession(it) }
                            )
                        } else {
                            ParticipantGrid(
                                participantUiStates = participantUiStates,
                                eglBase = rootEglBase!!,
                                isVoiceOnlyCall = callUiState.isVoiceOnlyCall,
                                speakers = speakers,
                                onVisibleSessionKeysChanged = callViewModel::setVisibleSessionKeys,
                                onClick = {},
                                onScreenShareIconClick = { callViewModel.setActiveScreenShareSession(it) }
                            )
                        }
                    }
                }
            }
        }

        observeTelecomAudioRoute()
        observeParticipantCountForPip()
        initRaiseHandViewModel()
        initCallRecordingViewModel(lastUiState.recordingState)
        initScreenSharingIndicator()
        initClickListeners()
        initFeaturesVisibility()
        checkInitialDevicePermissions()

        pendingNewIntent?.let { queuedIntent ->
            pendingNewIntent = null
            onNewIntent(queuedIntent)
        }
    }

    private fun renderUiState(state: CallUiState) {
        if (!state.isSessionAttached || isDestroyed) {
            return
        }
        lastUiState = state
        val currentBinding = binding ?: return
        currentBinding.callConversationNameTextView.text = state.conversationName
        currentBinding.pipCallConversationNameTextView.text = state.conversationName
        applyScreenSharePermission()
        updateRemoteAudioPlayout()

        if (!isInPipMode || state.isLeaving) {
            renderOverlay(state.overlay)
        }

        if (!state.showRecordingConsentDialog) {
            recordingConsentDialog?.dismiss()
            recordingConsentDialog = null
        } else if (recordingConsentDialog?.isShowing != true && !isFinishing) {
            val dialogBuilder = MaterialAlertDialogBuilder(this)
                .setTitle(R.string.recording_consent_title)
                .setMessage(R.string.recording_consent_description)
                .setCancelable(false)
                .setPositiveButton(R.string.nc_yes) { _, _ -> callForegroundService?.onRecordingConsentDecision(true) }
                .setNegativeButton(R.string.nc_no) { _, _ -> callForegroundService?.onRecordingConsentDecision(false) }
            viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
            val dialog = dialogBuilder.show()
            viewThemeUtils.platform.colorTextButtons(
                dialog.getButton(AlertDialog.BUTTON_POSITIVE),
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            )
            recordingConsentDialog = dialog
        }
    }

    private fun renderOverlay(overlay: CallOverlayUiState) {
        val currentBinding = binding ?: return
        overlay.statusTextRes?.let { currentBinding.callStates.callStateTextView.setText(it) }
        currentBinding.callStates.callStateRelativeLayout.visibility =
            if (overlay.showOverlay) View.VISIBLE else View.INVISIBLE
        currentBinding.callStates.callStateProgressBar.visibility =
            if (overlay.showProgress) View.VISIBLE else View.GONE
        currentBinding.composeParticipantGrid.visibility =
            if (overlay.showParticipantGrid) View.VISIBLE else View.INVISIBLE
        if (overlay.errorIconRes != null) {
            currentBinding.callStates.errorImageView.setImageResource(overlay.errorIconRes)
            currentBinding.callStates.errorImageView.visibility = View.VISIBLE
        } else {
            currentBinding.callStates.errorImageView.visibility = View.GONE
        }
    }

    private fun handleUiEffect(effect: CallUiEffect) {
        when (effect) {
            CallUiEffect.InitiateCallEngine -> initiateCall()
            is CallUiEffect.TeardownCallEngine -> teardownCallEngine(effect.shutDownView)
            CallUiEffect.RequestCallingSound -> requestCallingSound()
            CallUiEffect.StopCallingSound -> stopCallingSound()
            is CallUiEffect.ShowErrorSnackbar ->
                binding?.root?.let { Snackbar.make(it, effect.messageRes, Snackbar.LENGTH_LONG).show() }

            is CallUiEffect.OpenConversationListAndFinish -> {
                lastUiState = uiState
                openConversationListInPrimaryTask(effect.userId)
                unbindFromCallForegroundService()
                finishAndRemoveTask()
            }

            is CallUiEffect.SwitchToBreakoutChatAndFinish -> {
                lastUiState = uiState
                val bundle = Bundle().apply {
                    putBoolean(KEY_SWITCH_TO_ROOM, true)
                    putBoolean(KEY_START_CALL_AFTER_ROOM_SWITCH, true)
                    putBoolean(KEY_CALL_VOICE_ONLY, effect.isVoiceOnly)
                    uiState.currentConversation
                        ?.takeIf { it.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL }
                        ?.let { putStringArrayList(BundleKeys.KEY_CALL_SILENT_FOR, arrayListOf(it.name)) }
                }
                startActivity(
                    ChatActivity.createIntent(context, effect.userId, effect.roomToken, bundle)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
                unbindFromCallForegroundService()
                finish()
            }

            is CallUiEffect.FinishAndRemoveTask -> {
                lastUiState = uiState
                effect.pendingCallIntent?.let { pendingRestartIntent = it }
                unbindFromCallForegroundService()
                finishAndRemoveTask()
            }
        }
    }

    private fun unbindFromCallForegroundService() {
        if (isBoundToService) {
            isBoundToService = false
            try {
                applicationContext.unbindService(serviceConnection)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Failed to unbind CallForegroundService", e)
            }
        }
        callForegroundService = null
    }

    /**
     * Ends the call when it has to be end-to-end encrypted but can not be; media is never sent unencrypted instead.
     */
    private fun failCallEncryption(@StringRes reason: Int) {
        if (uiState.isLeaving) {
            return
        }
        Log.e(TAG, "Ending call: ${context.getString(reason)}")
        runOnUiThread { Toast.makeText(context, reason, Toast.LENGTH_LONG).show() }
        callForegroundService?.hangup(shutDownView = true, endCallForAll = false)
    }

    /**
     * The key exchange of the call, null when calls are not end-to-end encrypted or it is not set up yet.
     */
    private fun callEncryption(): CallEncryption? =
        if (uiState.isCallEndToEndEncryptionEnabled) webSocketClient?.callEncryption else null

    // Encrypted calls only work through the MCU, which is the only place with a key exchange
    private fun ensureMcuForCallEncryption(): Boolean {
        if (uiState.isCallEndToEndEncryptionEnabled && !hasMCU) {
            failCallEncryption(R.string.nc_call_e2ee_requires_hpb)
            return false
        }
        return true
    }

    // The key exchange is created when the room is joined, so it has to exist before publishing
    private fun ensureCallEncryption(): Boolean {
        if (uiState.isCallEndToEndEncryptionEnabled && callEncryption() == null) {
            failCallEncryption(R.string.nc_call_e2ee_setup_failed)
            return false
        }
        return true
    }

    private fun createMessageSender(): MessageSender =
        if (hasMCU) {
            MessageSenderMcu(
                signalingMessageSender,
                getParticipantSessionKeys(),
                peerConnectionWrapperList,
                webSocketClient!!.sessionId
            )
        } else {
            MessageSenderNoMcu(
                signalingMessageSender,
                getParticipantSessionKeys(),
                peerConnectionWrapperList
            )
        }

    private fun initCallRecordingViewModel(recordingState: Int) {
        callRecordingViewModel = ViewModelProvider(this, viewModelFactory).get(
            CallRecordingViewModel::class.java
        )
        callRecordingViewModel!!.setData(conversationUser, uiState.roomToken)
        callRecordingViewModel!!.setRecordingState(recordingState)
        callRecordingViewModel!!.viewState.observe(this) { viewState: CallRecordingViewModel.ViewState? ->
            if (viewState is RecordingStartedState) {
                binding!!.callRecordingIndicator.setImageResource(R.drawable.record_stop)
                binding!!.callRecordingIndicator.visibility = View.VISIBLE
                if (viewState.showStartedInfo) {
                    vibrateShort(context)
                    Snackbar.make(
                        binding!!.root,
                        context.resources.getString(R.string.record_active_info),
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            } else if (viewState is RecordingStartingState) {
                if (uiState.isAllowedToStartOrStopRecording) {
                    binding!!.callRecordingIndicator.setImageResource(R.drawable.record_starting)
                    binding!!.callRecordingIndicator.visibility = View.VISIBLE
                } else {
                    binding!!.callRecordingIndicator.visibility = View.GONE
                }
            } else if (viewState is RecordingConfirmStopState) {
                if (uiState.isAllowedToStartOrStopRecording) {
                    val dialogBuilder = MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.record_stop_confirm_title)
                        .setMessage(R.string.record_stop_confirm_message)
                        .setPositiveButton(R.string.record_stop_description) { _: DialogInterface?, _: Int ->
                            callRecordingViewModel!!.stopRecording()
                        }
                        .setNegativeButton(R.string.nc_common_dismiss) { _: DialogInterface?, _: Int ->
                            callRecordingViewModel!!.dismissStopRecording()
                        }
                    viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
                    val dialog = dialogBuilder.show()
                    viewThemeUtils.platform.colorTextButtons(
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE),
                        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                    )
                } else {
                    Log.e(TAG, "Being in RecordingConfirmStopState as non moderator. This should not happen!")
                }
            } else if (viewState is RecordingErrorState) {
                if (uiState.isAllowedToStartOrStopRecording) {
                    Snackbar.make(
                        binding!!.root,
                        context.resources.getString(R.string.record_failed_info),
                        Snackbar.LENGTH_LONG
                    ).show()
                }
                binding!!.callRecordingIndicator.visibility = View.GONE
            } else {
                binding!!.callRecordingIndicator.visibility = View.GONE
            }
        }
    }

    private fun initScreenSharingIndicator() {
        lifecycleScope.launch {
            callViewModel.isLocalScreenSharing.collect { isSharing ->
                binding?.callScreenSharingIndicator?.visibility = if (isSharing) View.VISIBLE else View.GONE
            }
        }
        binding!!.callScreenSharingIndicator.setOnClickListener { showStopScreenSharingDialog() }
    }

    private fun showStopScreenSharingDialog() {
        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.nc_stop_screen_sharing)
            .setMessage(R.string.nc_stop_screen_sharing_confirm_message)
            .setPositiveButton(R.string.nc_stop_screen_sharing) { _: DialogInterface?, _: Int ->
                localScreenShareController.stop()
            }
            .setNegativeButton(R.string.nc_common_dismiss, null)
        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
        val dialog = dialogBuilder.show()
        viewThemeUtils.platform.colorTextButtons(
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        )
    }

    private fun initRaiseHandViewModel() {
        raiseHandViewModel = ViewModelProvider(this, viewModelFactory).get(RaiseHandViewModel::class.java)
        raiseHandViewModel!!.setData(conversationUser, uiState.roomToken, uiState.isBreakoutRoom)
        raiseHandViewModel!!.viewState.observe(this) { viewState: RaiseHandViewModel.ViewState? ->
            var raised = false
            if (viewState is RaisedHandState) {
                binding!!.lowerHandButton.visibility = View.VISIBLE
                raised = true
            } else if (viewState is LoweredHandState) {
                binding!!.lowerHandButton.visibility = View.GONE
                raised = false
            }
            if (uiState.isConnectionEstablished) {
                for (peerConnectionWrapper in peerConnectionWrapperList) {
                    peerConnectionWrapper.raiseHand(raised)
                }
            }
        }
    }

    private fun initBackgroundBlurViewModel(surfaceTextureHelper: SurfaceTextureHelper) {
        if (!ImageSegmenterHelper.isAvailable()) return
        blurBackgroundViewModel.viewState.observe(this) { state ->
            val isOn = state == BackgroundBlurOn

            val processor = if (isOn) {
                BackgroundBlurFrameProcessor(context, surfaceTextureHelper)
            } else {
                null
            }

            videoSource?.setVideoProcessor(processor)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val service = callForegroundService ?: run {
            pendingNewIntent = Intent(intent)
            return
        }
        if (service.onNewIntent(intent) == NewIntentDecision.UPDATE_CURRENT_INTENT) {
            setIntent(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasSpreedFeatureCapability(
                conversationUser.capabilities!!.spreedCapability!!,
                SpreedFeatures.RECORDING_V1
            ) &&
            othersInCall &&
            elapsedSeconds.toInt() >= CALL_TIME_ONE_HOUR
        ) {
            showCallRunningSinceOneHourOrMoreInfo()
        }
    }

    fun sendReaction(emoji: String?) {
        addReactionForAnimation(emoji, conversationUser!!.displayName)
        if (uiState.isConnectionEstablished) {
            for (peerConnectionWrapper in peerConnectionWrapperList) {
                peerConnectionWrapper.sendReaction(emoji)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        active = true
        updateExcludeFromRecents(true)
        if (uiState.isSessionAttached) {
            initFeaturesVisibility()
        }
        try {
            cache!!.evictAll()
        } catch (e: IOException) {
            Log.e(TAG, "Failed to evict cache")
        }
    }

    /**
     * The call task is excluded from recents, so it is not shown there next to the conversations while the call is on
     * screen or in picture in picture. Once in background, for example, when sharing the screen or when picture in
     * picture is not possible or was closed, the system removes background tasks excluded from recents as soon as
     * another task is used, which destroys the activity and ends the call. Therefore the call is shown in recents while
     * in background, so it keeps running until it is ended or removed from recents.
     */
    private fun updateExcludeFromRecents(isExcluded: Boolean) {
        if (isFinishing || isDestroyed) {
            return
        }
        try {
            getSystemService(ActivityManager::class.java).appTasks
                .firstOrNull { it.taskInfo?.taskIdCompat == taskId }
                ?.setExcludeFromRecents(isExcluded)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Failed to update whether the call is excluded from recents", e)
        }
    }

    override fun onStop() {
        super.onStop()
        Log.d(
            TAG,
            "CallActivity.onStop: isInPipMode=$isInPipMode currentCallStatus=${uiState.status}" +
                " isFinishing=$isFinishing isChangingConfigurations=$isChangingConfigurations"
        )
        active = false
        updateExcludeFromRecents(false)

        if (isMicInputAudioThreadRunning) {
            stopMicInputDetection()
        }
    }

    private fun stopMicInputDetection() {
        if (micInputAudioRecordThread != null) {
            micInputAudioRecorder.stop()
            micInputAudioRecorder.release()
            isMicInputAudioThreadRunning = false
            micInputAudioRecordThread = null
        }
    }

    private fun enableBluetoothManager() {
        if (audioManager != null) {
            audioManager!!.startBluetoothManager()
        }
    }

    private fun initFeaturesVisibility() {
        val visible = uiState.isAllowedToStartOrStopRecording || uiState.isAllowedToRaiseHand || isAllowedToShareScreen
        binding!!.moreCallActions.visibility = if (visible) View.VISIBLE else View.GONE
    }

    @SuppressLint("ClickableViewAccessibility", "Detekt.LongMethod")
    private fun initClickListeners() {
        binding!!.audioOutputButton.setOnClickListener {
            audioOutputDialog = AudioOutputDialog(this)
            audioOutputDialog!!.show()
        }
        binding!!.moreCallActions.setOnClickListener {
            moreCallActionsDialog = MoreCallActionsDialog(this)
            moreCallActionsDialog!!.show()
        }

        uiState.hangupPopupTextRes?.let { popupTextRes ->
            binding!!.hangupButton.setOnLongClickListener {
                binding!!.endCallPopupMenu.visibility = View.VISIBLE
                binding!!.endCallPopupMenu.setText(popupTextRes)
                true
            }
        }
        binding!!.hangupButton.setOnClickListener {
            callForegroundService?.hangup(
                shutDownView = true,
                endCallForAll = uiState.resolveEndCallForAll(HangupTrigger.PRIMARY_BUTTON)
            )
        }
        binding!!.endCallPopupMenu.setOnClickListener {
            callForegroundService?.hangup(
                shutDownView = true,
                endCallForAll = uiState.resolveEndCallForAll(HangupTrigger.SECONDARY_POPUP)
            )
            binding!!.endCallPopupMenu.visibility = View.GONE
        }
        binding!!.lowerHandButton.setOnClickListener { raiseHandViewModel!!.lowerHand() }
        binding!!.pictureInPictureButton.setOnClickListener { enterPipMode() }

        if (uiState.canPublishAudioStream) {
            binding!!.microphoneButton.setOnClickListener { onMicrophoneClick() }
            binding!!.microphoneButton.setOnLongClickListener {
                if (!microphoneOn) {
                    callControlHandler.removeCallbacksAndMessages(null)
                    callInfosHandler.removeCallbacksAndMessages(null)
                    cameraSwitchHandler.removeCallbacksAndMessages(null)
                    isPushToTalkActive = true
                    binding!!.callControls.visibility = View.VISIBLE
                }
                onMicrophoneClick()
                true
            }
        } else {
            binding!!.microphoneButton.setOnClickListener {
                Snackbar.make(binding!!.root, R.string.nc_not_allowed_to_activate_audio, Snackbar.LENGTH_SHORT).show()
            }
        }

        if (uiState.canPublishVideoStream) {
            binding!!.cameraButton.setOnClickListener { onCameraClick() }
        } else {
            binding!!.cameraButton.setOnClickListener {
                Snackbar.make(binding!!.root, R.string.nc_not_allowed_to_activate_video, Snackbar.LENGTH_SHORT).show()
            }
        }

        binding!!.callStates.callStateRelativeLayout.setOnClickListener {
            if (uiState.status == CallStatus.CALLING_TIMEOUT) {
                callForegroundService?.transitionCallStatus(CallStatus.RECONNECTING)
                callForegroundService?.hangup(shutDownView = false, endCallForAll = false)
            }
        }
        binding!!.callRecordingIndicator.setOnClickListener {
            if (uiState.isAllowedToStartOrStopRecording) {
                if (callRecordingViewModel!!.viewState.value is RecordingStartingState) {
                    // A fresh instance is created every time, as the dialog's lifecycle is destroyed on dismiss and
                    // reusing the instance would leave its lifecycle-scoped observers inactive.
                    moreCallActionsDialog = MoreCallActionsDialog(this)
                    moreCallActionsDialog!!.show()
                } else {
                    callRecordingViewModel!!.clickRecordButton()
                }
            } else {
                Snackbar.make(
                    binding!!.root,
                    context.resources.getString(R.string.record_active_info),
                    Snackbar.LENGTH_LONG
                ).show()
            }
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun createCameraEnumerator() {
        var camera2EnumeratorIsSupported = false
        try {
            camera2EnumeratorIsSupported = Camera2Enumerator.isSupported(this)
        } catch (t: Throwable) {
            Log.w(TAG, "Camera2Enumerator threw an error", t)
        }
        cameraEnumerator = if (camera2EnumeratorIsSupported) {
            Camera2Enumerator(this)
        } else {
            Camera1Enumerator(WebRTCUtils.shouldEnableVideoHardwareAcceleration())
        }
    }

    private fun basicInitialization() {
        createCameraEnumerator()

        // Create a new PeerConnectionFactory instance.
        val options = PeerConnectionFactory.Options()
        val defaultVideoEncoderFactory = DefaultVideoEncoderFactory(
            rootEglBase!!.eglBaseContext,
            true,
            true
        )
        val defaultVideoDecoderFactory = DefaultVideoDecoderFactory(
            rootEglBase!!.eglBaseContext
        )
        peerConnectionFactory = PeerConnectionFactory.builder()
            .setOptions(options)
            .setVideoEncoderFactory(defaultVideoEncoderFactory)
            .setVideoDecoderFactory(defaultVideoDecoderFactory)
            .createPeerConnectionFactory()

        // Create MediaConstraints - Will be useful for specifying video and audio constraints.
        audioConstraints = MediaConstraints()
        videoConstraints = MediaConstraints()
        localStream = peerConnectionFactory!!.createLocalMediaStream("NCMS")

        // Create and audio manager that will take care of audio routing,
        // audio modes, audio device enumeration etc.
        audioManager = WebRtcAudioManager.create(applicationContext, uiState.isVoiceOnlyCall)
        audioManager!!.setPhoneCallListener(::onPhoneCallStateChanged)
        // Store existing audio settings and change audio mode to
        // MODE_IN_COMMUNICATION for best possible VoIP performance.
        Log.d(TAG, "Starting the audio manager...")
        audioManager!!.start { currentDevice: AudioDevice, availableDevices: Set<AudioDevice> ->
            onAudioManagerDevicesChanged(
                currentDevice,
                availableDevices
            )
        }
        if (uiState.isVoiceOnlyCall) {
            setDefaultAudioOutputChannel(AudioDevice.EARPIECE)
        } else {
            setDefaultAudioOutputChannel(AudioDevice.SPEAKER_PHONE)
        }
        applyTelecomAudioRoute(telecomManager.audioRoute.value)
        iceServers = ArrayList()

        // create sdpConstraints
        sdpConstraints = MediaConstraints()
        sdpConstraintsForMCUPublisher = MediaConstraints()
        sdpConstraints!!.mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        var offerToReceiveVideoString = "true"
        if (uiState.isVoiceOnlyCall) {
            offerToReceiveVideoString = "false"
        }
        sdpConstraints!!.mandatory.add(
            MediaConstraints.KeyValuePair("OfferToReceiveVideo", offerToReceiveVideoString)
        )
        sdpConstraintsForMCUPublisher!!.mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
        sdpConstraintsForMCUPublisher!!.mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        sdpConstraintsForMCUPublisher!!.optional.add(MediaConstraints.KeyValuePair("internalSctpDataChannels", "true"))
        sdpConstraintsForMCUPublisher!!.optional.add(MediaConstraints.KeyValuePair("DtlsSrtpKeyAgreement", "true"))
        sdpConstraints!!.optional.add(MediaConstraints.KeyValuePair("internalSctpDataChannels", "true"))
        sdpConstraints!!.optional.add(MediaConstraints.KeyValuePair("DtlsSrtpKeyAgreement", "true"))
        if (!uiState.isVoiceOnlyCall) {
            cameraInitialization()
        }
        microphoneInitialization()
    }

    private val telecomAudioRouter = WebRtcAudioManager.ExternalAudioRouter { device ->
        val endpointType = TelecomAudioDevices.toEndpointType(device)
        if (endpointType == null) {
            audioManager?.onExternalAudioDeviceRequestFinished(device, false)
        } else {
            telecomManager.requestAudioEndpoint(endpointType) { accepted ->
                runOnUiThread { audioManager?.onExternalAudioDeviceRequestFinished(device, accepted) }
            }
        }
    }

    private val telecomMuteSync = TelecomMuteSync()

    // While a Telecom call exists, Telecom owns the audio route; WebRtcAudioManager then switches through it.
    // Mute changes made via Telecom (headset, car, watch) are applied to the microphone.
    private fun observeTelecomAudioRoute() {
        lifecycleScope.launch {
            telecomManager.audioRoute.collect { route -> applyTelecomAudioRoute(route) }
        }
        lifecycleScope.launch {
            telecomManager.isMuted.collect { muted ->
                val muteToApply = telecomMuteSync.onTelecomMuteReported(muted, SystemClock.elapsedRealtime())
                muteToApply?.let { applyTelecomMute(it) }
            }
        }
    }

    // A mute change from Telecom during push to talk, applied once push to talk ends
    private var pendingTelecomMute: Boolean? = null

    private fun applyTelecomMute(muted: Boolean) {
        if (isPushToTalkActive) {
            pendingTelecomMute = muted
            return
        }
        val canApply = uiState.canPublishAudioStream && permissionUtil?.isMicrophonePermissionGranted() == true
        // microphoneOn == muted means the microphone state differs from Telecom's
        if (canApply && microphoneOn == muted) {
            Log.d(TAG, "Applying mute state from Telecom: muted=$muted")
            // not saved as default for later calls: the user didn't mute in the app
            onMicrophoneClick(saveAsDefault = false)
        }
    }

    private fun applyTelecomAudioRoute(route: TelecomAudioRoute?) {
        val activeAudioManager = audioManager ?: return
        // Only the route of this call's Telecom call counts
        val callRoute = route?.takeIf { it.roomToken == uiState.roomToken }
        val currentDevice = callRoute?.currentEndpoint?.let { TelecomAudioDevices.toAudioDevice(it.type) }
            ?: AudioDevice.NONE
        if (callRoute == null || currentDevice == AudioDevice.NONE) {
            activeAudioManager.setExternalAudioRoute(null, AudioDevice.NONE, emptySet())
            return
        }
        activeAudioManager.setExternalAudioRoute(
            telecomAudioRouter,
            currentDevice,
            TelecomAudioDevices.availableDevices(callRoute)
        )
    }

    fun setDefaultAudioOutputChannel(selectedAudioDevice: AudioDevice?) {
        if (audioManager != null) {
            audioManager!!.setDefaultAudioDevice(selectedAudioDevice)
            updateAudioOutputButton(audioManager!!.audioDeviceForUi)
        }
    }

    fun setAudioOutputChannel(selectedAudioDevice: AudioDevice?): Boolean {
        val activeAudioManager = audioManager ?: return false
        val accepted = activeAudioManager.selectAudioDevice(selectedAudioDevice)
        if (accepted) {
            updateAudioOutputButton(activeAudioManager.audioDeviceForUi)
        }
        return accepted
    }

    private fun updateAudioOutputButton(activeAudioDevice: AudioDevice) {
        when (activeAudioDevice) {
            AudioDevice.BLUETOOTH -> binding!!.audioOutputButton.setImageResource(
                R.drawable.ic_baseline_bluetooth_audio_24
            )

            AudioDevice.SPEAKER_PHONE -> binding!!.audioOutputButton.setImageResource(
                R.drawable.ic_volume_up_white_24dp
            )

            AudioDevice.EARPIECE -> binding!!.audioOutputButton.setImageResource(
                R.drawable.ic_baseline_phone_in_talk_24
            )

            AudioDevice.WIRED_HEADSET -> binding!!.audioOutputButton.setImageResource(
                R.drawable.ic_baseline_headset_mic_24
            )

            else -> Log.e(TAG, "Icon for audio output not available")
        }
        DrawableCompat.setTint(binding!!.audioOutputButton.drawable, Color.WHITE)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            hideEndCallPopupMenuOnTouchOutside(event)
        }
        return super.dispatchTouchEvent(event)
    }

    private fun hideEndCallPopupMenuOnTouchOutside(event: MotionEvent) {
        val endCallPopupMenu = binding?.endCallPopupMenu ?: return
        if (endCallPopupMenu.isVisible) {
            val location = IntArray(2)
            endCallPopupMenu.getLocationOnScreen(location)
            val popupMenuBounds = Rect(
                location[0],
                location[1],
                location[0] + endCallPopupMenu.width,
                location[1] + endCallPopupMenu.height
            )
            if (!popupMenuBounds.contains(event.rawX.toInt(), event.rawY.toInt())) {
                endCallPopupMenu.visibility = View.GONE
            }
        }
    }

    private fun initViews() {
        Log.d(TAG, "initViews")
        if (!isPipModePossible) {
            binding!!.pictureInPictureButton.visibility = View.GONE
        }

        if (uiState.isVoiceOnlyCall) {
            binding!!.cameraButton.visibility = View.GONE
            binding!!.selfVideoViewWrapper.visibility = View.GONE
        } else {
            initSelfVideoViewForNormalMode()
        }
        initPipMode()
        binding!!.composeParticipantGrid.z = 0f
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun initSelfVideoViewForNormalMode() {
        binding!!.selfVideoViewWrapper.visibility = View.VISIBLE

        binding!!.selfVideoComposeView.setContent {
            SelfVideoView(
                eglBase = rootEglBase!!.eglBaseContext,
                videoTrack = localVideoTrack,
                isFrontCamera = isFrontCamera,
                isVideoEnabled = isSelfVideoEnabled,
                onSwitchCamera = if ((cameraEnumerator?.deviceNames?.size ?: 0) > 1) {
                    { onSwitched -> switchCamera(onSwitched) }
                } else {
                    null
                }
            )
        }

        binding!!.pipSelfVideoRenderer.clearImage()
        binding!!.pipSelfVideoRenderer.release()
    }

    private fun initPipMode() {
        if (isInPipMode) {
            updateUiForPipMode()
        }
    }

    private fun checkInitialDevicePermissions() {
        val permissionsToRequest: MutableList<String> = ArrayList()
        val rationaleList: MutableList<String> = ArrayList()
        if (permissionUtil!!.isMicrophonePermissionGranted()) {
            Log.d(TAG, "Microphone permission already granted")
        } else if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            permissionsToRequest.add(Manifest.permission.RECORD_AUDIO)
            rationaleList.add(resources.getString(R.string.nc_microphone_permission_hint))
        } else {
            permissionsToRequest.add(Manifest.permission.RECORD_AUDIO)
        }

        if (!uiState.isVoiceOnlyCall) {
            if (permissionUtil!!.isCameraPermissionGranted()) {
                Log.d(TAG, "Camera permission already granted")
            } else if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                permissionsToRequest.add(Manifest.permission.CAMERA)
                rationaleList.add(resources.getString(R.string.nc_camera_permission_hint))
            } else {
                permissionsToRequest.add(Manifest.permission.CAMERA)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (permissionUtil!!.isBluetoothPermissionGranted()) {
                enableBluetoothManager()
            } else if (shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
                permissionsToRequest.add(Manifest.permission.BLUETOOTH_CONNECT)
                rationaleList.add(resources.getString(R.string.nc_bluetooth_permission_hint))
            } else {
                permissionsToRequest.add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }

        // Check notification permission for Android 13+ (API 33+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (permissionUtil!!.isPostNotificationsPermissionGranted()) {
                Log.d(TAG, "Notification permission already granted")
            } else if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
                rationaleList.add(resources.getString(R.string.nc_notification_permission_hint))
            } else {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        addLocalNetworkPermissionOnFirstCall(permissionsToRequest)

        if (permissionsToRequest.isNotEmpty()) {
            if (rationaleList.isNotEmpty()) {
                showRationaleDialog(permissionsToRequest, rationaleList)
            } else {
                requestPermissionLauncher.launch(permissionsToRequest.toTypedArray())
            }
        } else if (!uiState.isConnectionEstablished) {
            prepareCall()
        }
    }

    // Peers on the same local network only connect directly with the local network permission. Without it the call
    // still works through the TURN server, so don't ask again after a denial. After a second denial, here or on the
    // conversation list, the request is still added, but the system answers it without showing a prompt.
    private fun addLocalNetworkPermissionOnFirstCall(permissionsToRequest: MutableList<String>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
            !permissionUtil!!.isLocalNetworkPermissionGranted() &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK)
        ) {
            permissionsToRequest.add(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }

    private fun prepareCall() {
        releaseCallingSound()
        basicInitialization()
        initViews()
        callForegroundService?.checkRecordingConsentAndInitiate()

        if (permissionUtil!!.isMicrophonePermissionGranted()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !permissionUtil!!.isPostNotificationsPermissionGranted()
            ) {
                // the call works without the persistent notification, but returning to it is harder
                Log.w(TAG, "Notification permission not granted - no persistent notification will be shown")
                Snackbar.make(
                    binding!!.root,
                    resources.getString(R.string.nc_notification_permission_hint),
                    SEC_10
                ).show()
            } else {
                callForegroundService?.promoteToForeground(intent.extras)
            }

            if (!microphoneOn && !appPreferences.callMicrophoneMuted && !phoneCallMediaPause.holdBackMicrophone()) {
                onMicrophoneClick()
            }
        } else {
            Log.w(TAG, "DEBUG: Microphone permission not granted - skipping foreground service start")
        }

        if (uiState.isVoiceOnlyCall) {
            binding!!.selfVideoViewWrapper.visibility = View.GONE
        } else if (permissionUtil!!.isCameraPermissionGranted()) {
            binding!!.selfVideoViewWrapper.visibility = View.VISIBLE
            // don't enable the camera if call was answered via notification
            if (!uiState.isIncomingCallFromNotification && !phoneCallMediaPause.holdBackCamera()) {
                onCameraClick()
            }
            if (cameraEnumerator!!.deviceNames.isEmpty()) {
                binding!!.cameraButton.visibility = View.GONE
            }
        }
    }

    private fun showRationaleDialog(permissionToRequest: String, rationale: String) {
        val rationaleList: MutableList<String> = ArrayList()
        val permissionsToRequest: MutableList<String> = ArrayList()
        rationaleList.add(rationale)
        permissionsToRequest.add(permissionToRequest)
        showRationaleDialog(permissionsToRequest, rationaleList)
    }

    private fun showRationaleDialog(permissionsToRequest: List<String>, rationaleList: List<String>) {
        val rationalesWithLineBreaks = StringBuilder()
        for (rationale in rationaleList) {
            rationalesWithLineBreaks.append(rationale).append("\n\n")
        }

        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.nc_permissions_rationale_dialog_title)
            .setMessage(rationalesWithLineBreaks)
            .setPositiveButton(R.string.nc_permissions_ask) { _, _ ->
                requestPermissionLauncher.launch(permissionsToRequest.toTypedArray())
            }
            .setNegativeButton(R.string.nc_common_dismiss) { _, _ ->
                // Proceed with the call even when permissions (e.g. notifications) are dismissed
                if (!uiState.isConnectionEstablished) {
                    prepareCall()
                }
            }
        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
        dialogBuilder.show()
    }

    private fun showRationaleDialogForSettings(rationaleList: List<String>) {
        val rationalesWithLineBreaks = StringBuilder()
        rationalesWithLineBreaks.append(resources.getString(R.string.nc_permissions_denied))
        rationalesWithLineBreaks.append('\n')
        rationalesWithLineBreaks.append(resources.getString(R.string.nc_permissions_settings_hint))
        rationalesWithLineBreaks.append("\n\n")
        for (rationale in rationaleList) {
            rationalesWithLineBreaks.append(rationale).append("\n\n")
        }
        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.nc_permissions_rationale_dialog_title)
            .setMessage(rationalesWithLineBreaks)
            .setPositiveButton(R.string.nc_permissions_settings) { _, _ ->
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                intent.data = Uri.fromParts("package", packageName, null)
                startActivity(intent)
            }
            .setNegativeButton(R.string.nc_common_dismiss, null)
        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
        dialogBuilder.show()
    }

    private fun onAudioManagerDevicesChanged(currentDevice: AudioDevice, availableDevices: Set<AudioDevice>) {
        Log.d(TAG, "onAudioManagerDevicesChanged: $availableDevices, currentDevice: $currentDevice")
        audioRouteReady = audioManager?.isAudioRouteReady == true
        updateAudioRouteReadyTimeout()
        updateRemoteAudioPlayout()
        if (audioRouteReady) {
            maybeStartCallingSound()
        } else {
            releaseCallingSound()
        }
        val shouldDisableProximityLock = uiState.isVoiceOnlyCall &&
            (
                currentDevice == AudioDevice.WIRED_HEADSET ||
                    currentDevice == AudioDevice.SPEAKER_PHONE ||
                    currentDevice == AudioDevice.BLUETOOTH
                )
        if (shouldDisableProximityLock) {
            powerManagerUtils!!.updatePhoneState(PowerManagerUtils.PhoneState.WITHOUT_PROXIMITY_SENSOR_LOCK)
        } else {
            powerManagerUtils!!.updatePhoneState(PowerManagerUtils.PhoneState.WITH_PROXIMITY_SENSOR_LOCK)
        }
        if (audioOutputDialog != null) {
            audioOutputDialog!!.updateOutputDeviceList()
        }
        updateAudioOutputButton(audioManager?.audioDeviceForUi ?: currentDevice)
    }

    private fun cameraInitialization() {
        videoCapturer = createCameraCapturer(cameraEnumerator)

        // Create a VideoSource instance
        if (videoCapturer != null) {
            val surfaceTextureHelper = SurfaceTextureHelper.create(
                "CaptureThread",
                rootEglBase!!.eglBaseContext
            )
            videoSource = peerConnectionFactory!!.createVideoSource(false)

            videoCapturer!!.initialize(surfaceTextureHelper, applicationContext, videoSource!!.capturerObserver)
            initBackgroundBlurViewModel(surfaceTextureHelper)
        }
        localVideoTrack = peerConnectionFactory!!.createVideoTrack("NCv0", videoSource)
        localStream!!.addTrack(localVideoTrack)
        localVideoTrack!!.setEnabled(false)
        localCallParticipantModel.isVideoEnabled = false
    }

    private fun microphoneInitialization() {
        startMicInputDetection()

        // create an AudioSource instance
        audioSource = peerConnectionFactory!!.createAudioSource(audioConstraints)
        localAudioTrack = peerConnectionFactory!!.createAudioTrack("NCa0", audioSource)
        localAudioTrack!!.setEnabled(false)
        localStream!!.addTrack(localAudioTrack)
        localCallParticipantModel.isAudioEnabled = false
    }

    @SuppressLint("MissingPermission")
    private fun startMicInputDetection() {
        // concurrent audio capture isn't supported before Android 10
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return
        }

        if (permissionUtil!!.isMicrophonePermissionGranted() && micInputAudioRecordThread == null) {
            micInputAudioRecorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
            isMicInputAudioThreadRunning = true
            micInputAudioRecorder.startRecording()
            micInputAudioRecordThread = Thread(
                Runnable {
                    while (isMicInputAudioThreadRunning) {
                        val byteArr = ByteArray(bufferSize / 2)
                        micInputAudioRecorder.read(byteArr, 0, byteArr.size)
                        val isCurrentlySpeaking = abs(byteArr[0].toDouble()) > MICROPHONE_VALUE_THRESHOLD

                        localCallParticipantModel.isSpeaking = isCurrentlySpeaking

                        Thread.sleep(MICROPHONE_VALUE_SLEEP)
                    }
                }
            )
            micInputAudioRecordThread!!.start()
        }
    }

    private fun createCameraCapturer(enumerator: CameraEnumerator?): VideoCapturer? {
        val deviceNames = enumerator!!.deviceNames

        // First, try to find front facing camera
        Logging.d(TAG, "Looking for front facing cameras.")
        for (deviceName in deviceNames) {
            if (enumerator.isFrontFacing(deviceName)) {
                Logging.d(TAG, "Creating front facing camera capturer.")
                val videoCapturer: VideoCapturer? = enumerator.createCapturer(deviceName, null)
                if (videoCapturer != null) {
                    isFrontCamera = true
                    return videoCapturer
                }
            }
        }

        // Front facing camera not found, try something else
        Logging.d(TAG, "Looking for other cameras.")
        for (deviceName in deviceNames) {
            if (!enumerator.isFrontFacing(deviceName)) {
                Logging.d(TAG, "Creating other camera capturer.")
                val videoCapturer: VideoCapturer? = enumerator.createCapturer(deviceName, null)
                if (videoCapturer != null) {
                    isFrontCamera = false
                    return videoCapturer
                }
            }
        }
        return null
    }

    /** @param saveAsDefault whether the new state becomes the microphone default for later calls */
    fun onMicrophoneClick(saveAsDefault: Boolean = true) {
        if (!uiState.canPublishAudioStream) {
            microphoneOn = false
            binding!!.microphoneButton.setImageResource(R.drawable.ic_mic_off_white_24px)
            toggleMedia(false, false)
            return
        }
        if (permissionUtil!!.isMicrophonePermissionGranted()) {
            if (!isPushToTalkActive) {
                phoneCallMediaPause.onMicrophoneChangedByUser()
                setMicrophoneOn(!microphoneOn)
                if (saveAsDefault) {
                    appPreferences.callMicrophoneMuted = !microphoneOn
                }
            } else {
                binding!!.microphoneButton.setImageResource(R.drawable.ic_mic_white_24px)
                pulseAnimation!!.start()
                toggleMedia(true, false)
            }
        } else if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            showRationaleDialog(
                Manifest.permission.RECORD_AUDIO,
                resources.getString(R.string.nc_microphone_permission_hint)
            )
        } else {
            requestPermissionLauncher.launch(PERMISSIONS_MICROPHONE)
        }
    }

    private fun onCameraClick() {
        if (!uiState.canPublishVideoStream) {
            videoOn = false
            binding!!.cameraButton.setImageResource(R.drawable.ic_videocam_off_white_24px)
            return
        }
        if (permissionUtil!!.isCameraPermissionGranted()) {
            phoneCallMediaPause.onCameraChangedByUser()
            if (videoOn) {
                blurBackgroundViewModel.turnOffBlur()
            }
            setCameraOn(!videoOn)
        } else if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            showRationaleDialog(
                Manifest.permission.CAMERA,
                resources.getString(R.string.nc_camera_permission_hint)
            )
        } else {
            requestPermissionLauncher.launch(PERMISSIONS_CAMERA)
        }
    }

    private fun setMicrophoneOn(on: Boolean) {
        microphoneOn = on
        if (microphoneOn) {
            binding!!.microphoneButton.setImageResource(R.drawable.ic_mic_white_24px)
            updatePictureInPictureActions(
                R.drawable.ic_mic_white_24px,
                resources.getString(R.string.nc_pip_microphone_mute),
                MICROPHONE_PIP_REQUEST_MUTE
            )
        } else {
            binding!!.microphoneButton.setImageResource(R.drawable.ic_mic_off_white_24px)
            updatePictureInPictureActions(
                R.drawable.ic_mic_off_white_24px,
                resources.getString(R.string.nc_pip_microphone_unmute),
                MICROPHONE_PIP_REQUEST_UNMUTE
            )
        }
        toggleMedia(microphoneOn, false)
    }

    private fun setCameraOn(on: Boolean) {
        videoOn = on
        if (videoOn) {
            binding!!.cameraButton.setImageResource(R.drawable.ic_videocam_white_24px)
        } else {
            binding!!.cameraButton.setImageResource(R.drawable.ic_videocam_off_white_24px)
        }
        toggleMedia(videoOn && !isProximityNear, true)
    }

    /**
     * Turns the microphone and camera off while a cellular phone call is active, so the other participants do not
     * receive them, and turns them on again when the phone call ends, see [PhoneCallMediaPause].
     */
    private fun onPhoneCallStateChanged(isActive: Boolean) {
        stopPushToTalk()
        val current = PhoneCallMediaPause.Media(microphone = microphoneOn, camera = videoOn)
        if (isActive) {
            val paused = phoneCallMediaPause.onPhoneCallStarted(current)
            Log.i(TAG, "Phone call active, pausing microphone=${paused.microphone} camera=${paused.camera}")
            if (paused.microphone) {
                setMicrophoneOn(false)
            }
            if (paused.camera) {
                setCameraOn(false)
            }
        } else {
            val restored = phoneCallMediaPause.onPhoneCallEnded(current)
            Log.i(TAG, "Phone call ended, restoring microphone=${restored.microphone} camera=${restored.camera}")
            if (restored.microphone) {
                setMicrophoneOn(true)
            }
            if (restored.camera) {
                setCameraOn(true)
            }
        }
    }

    /**
     * Switches between the available cameras. [onSwitched] is called with whether the front camera is used when
     * switching finished, also if it failed.
     */
    fun switchCamera(onSwitched: (isFrontCamera: Boolean) -> Unit = {}) {
        val cameraVideoCapturer = videoCapturer as CameraVideoCapturer?
        if (cameraVideoCapturer == null) {
            onSwitched(isFrontCamera)
            return
        }
        val wasFrontCamera = isFrontCamera
        cameraVideoCapturer.switchCamera(object : CameraSwitchHandler {
            override fun onCameraSwitchDone(currentCameraIsFront: Boolean) {
                isFrontCamera = currentCameraIsFront
                onSwitched(currentCameraIsFront)
            }

            override fun onCameraSwitchError(s: String) {
                Log.e(TAG, "Error while switching camera: $s")
                onSwitched(wasFrontCamera)
            }
        })
    }

    private fun toggleMedia(enable: Boolean, video: Boolean) {
        if (video) {
            if (enable) {
                binding!!.cameraButton.alpha = OPACITY_ENABLED
                startVideoCapture(
                    isPortrait = true
                )
                setupOrientationListener(context)
            } else {
                binding!!.cameraButton.alpha = OPACITY_DISABLED
                if (videoCapturer != null) {
                    try {
                        videoCapturer!!.stopCapture()
                    } catch (e: InterruptedException) {
                        Log.d(TAG, "Failed to stop capturing video while sensor is near the ear")
                    }
                }
            }
            if (localStream != null && localStream!!.videoTracks.size > 0) {
                localStream!!.videoTracks[0].setEnabled(enable)
                localCallParticipantModel.isVideoEnabled = enable
            }
            isSelfVideoEnabled = enable
            if (enable && isInPipMode) {
                pipUiInitialized = false
                updateUiForPipMode()
            } else if (enable) {
                binding!!.selfVideoViewWrapper.visibility = View.VISIBLE
                binding!!.pipSelfVideoRenderer.visibility = View.VISIBLE

                initSelfVideoViewForNormalMode()
            } else {
                binding!!.selfVideoViewWrapper.visibility = View.INVISIBLE
                binding!!.pipSelfVideoRenderer.visibility = View.INVISIBLE

                binding!!.pipSelfVideoRenderer.clearImage()
                binding!!.pipSelfVideoRenderer.release()
            }
        } else {
            if (enable) {
                binding!!.microphoneButton.alpha = OPACITY_ENABLED
                if (telecomManager.isMuted.value == true) {
                    // muted via Telecom (e.g. headset button): the microphone would stay silent otherwise
                    telecomMuteSync.onSystemMicrophoneUnmutedByApp(SystemClock.elapsedRealtime())
                    audioManager?.unmuteSystemMicrophone()
                }
            } else {
                binding!!.microphoneButton.alpha = OPACITY_DISABLED
            }
            if (localStream != null && localStream!!.audioTracks.size > 0) {
                localStream!!.audioTracks[0].setEnabled(enable)
                localCallParticipantModel.isAudioEnabled = enable
            }
        }
    }

    /**
     * Opens the participant picker for turning the one-to-one call into a group conversation. The two participants
     * of the call are preselected and hidden.
     */
    fun selectParticipantsForGroupConversation() {
        val conversation = uiState.currentConversation ?: return
        val callParticipants = arrayListOf(
            AutocompleteUserDto(conversationUser.userId, conversationUser.displayName, USERS_SOURCE),
            AutocompleteUserDto(conversation.name, conversation.displayName, USERS_SOURCE)
        )
        groupConversationParticipantsLauncher.launch(
            Intent(this, ContactsActivity::class.java).apply {
                putExtra(BundleKeys.KEY_INTERNAL_USER_ID, conversationUser.id)
                putExtra(BundleKeys.KEY_ADD_PARTICIPANTS, true)
                putParcelableArrayListExtra(KEY_SELECTED_PARTICIPANTS, callParticipants)
                putExtra(KEY_HIDE_ALREADY_EXISTING_PARTICIPANTS, true)
                putExtra(BundleKeys.KEY_TOKEN, uiState.roomToken)
            }
        )
    }

    /**
     * Creates a group conversation extending the one-to-one conversation with [participants]. With an external
     * signaling server the server then moves everyone in the call to it; with internal signaling only this device
     * switches.
     */
    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun moveCallToGroupConversation(participants: List<AutocompleteUserDto>) {
        val state = uiState
        val conversation = state.currentConversation ?: return
        val apiVersion = ApiUtils.getConversationApiVersion(conversationUser, intArrayOf(ApiUtils.API_V4, 1))
        val body = ConversationInfoViewModel.extendedConversationRequest(
            listOf(conversationUser.displayName, conversation.displayName),
            participants,
            state.roomToken
        )
        lifecycleScope.launch {
            val token = try {
                conversationsRepository.createRoom(
                    state.credentials,
                    ApiUtils.getUrlForRooms(apiVersion, state.baseUrl),
                    body
                ).ocs?.data?.token
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create the group conversation", e)
                null
            }
            when {
                token == null ->
                    Snackbar.make(binding!!.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                !hasExternalSignalingServer ->
                    callForegroundService?.hangup(shutDownView = true, endCallForAll = false, switchToRoomToken = token)
            }
        }
    }

    fun clickRaiseOrLowerHandButton() {
        raiseHandViewModel!!.clickHandButton()
    }

    fun toggleBackgroundBlur() {
        blurBackgroundViewModel.toggleBackgroundBlur()
    }

    public override fun onDestroy() {
        val state = uiState
        Log.d(TAG, "onDestroy: currentCallStatus=${state.status}")

        recordingConsentDialog?.dismiss()
        recordingConsentDialog = null

        if (state.isSessionAttached) {
            if (signalingMessageReceiver != null) {
                signalingMessageReceiver!!.removeListener(localParticipantMessageListener)
                signalingMessageReceiver!!.removeListener(offerMessageListener)
            }
            if (localStream != null) {
                localStream!!.dispose()
                localStream = null
                Log.d(TAG, "Disposed localStream")
            } else {
                Log.d(TAG, "localStream is null")
            }
            if (!state.isLeaving) {
                teardownCallEngine(shutDownView = true)
                callForegroundService?.hangup(shutDownView = true, endCallForAll = false)
            }
            unbindFromCallForegroundService()

            powerManagerUtils?.updatePhoneState(PowerManagerUtils.PhoneState.IDLE)

            pendingRestartIntent?.let {
                Log.d(TAG, "onDestroy: starting CallActivity for pending call intent")
                startActivity(it)
            }
        } else {
            unbindFromCallForegroundService()
            // The screen that started the call marked it as dialing, which hangup() would reset. Without resetting
            // it here, chats would keep treating the app as being in a call.
            ApplicationWideCurrentRoomHolder.getInstance().isDialing = false
            telecomManager.endCurrentCall(intent.getStringExtra(KEY_ROOM_TOKEN))
        }

        super.onDestroy()
    }

    private fun fetchSignalingSettings() {
        Log.d(TAG, "fetchSignalingSettings")
        val apiVersion = ApiUtils.getSignalingApiVersion(conversationUser, intArrayOf(ApiUtils.API_V3, 2, 1))
        val state = uiState
        ncApi!!.getSignalingSettings(
            state.credentials,
            ApiUtils.getUrlForSignalingSettings(apiVersion, state.baseUrl, state.roomToken)
        )
            .subscribeOn(Schedulers.io())
            .retry(API_RETRIES)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe(object : Observer<SignalingSettingsOverall> {
                override fun onSubscribe(d: Disposable) {
                    // unused atm
                }

                override fun onNext(signalingSettingsOverall: SignalingSettingsOverall) {
                    if (signalingSettingsOverall.ocs != null &&
                        signalingSettingsOverall.ocs!!.settings != null
                    ) {
                        externalSignalingServer = ExternalSignalingServer()
                        if (!TextUtils.isEmpty(signalingSettingsOverall.ocs!!.settings!!.externalSignalingServer) &&
                            !TextUtils.isEmpty(signalingSettingsOverall.ocs!!.settings!!.externalSignalingTicket)
                        ) {
                            externalSignalingServer = ExternalSignalingServer()
                            externalSignalingServer!!.externalSignalingServer =
                                signalingSettingsOverall.ocs!!.settings!!.externalSignalingServer
                            externalSignalingServer!!.externalSignalingTicket =
                                signalingSettingsOverall.ocs!!.settings!!.externalSignalingTicket
                            externalSignalingServer!!.federation =
                                signalingSettingsOverall.ocs!!.settings!!.federation
                            hasExternalSignalingServer = true
                        } else {
                            hasExternalSignalingServer = false
                        }
                        Log.d(TAG, "   hasExternalSignalingServer: $hasExternalSignalingServer")

                        if ("?" != conversationUser!!.userId && conversationUser!!.id != null) {
                            Log.d(
                                TAG,
                                "Update externalSignalingServer for: " + conversationUser!!.id +
                                    " / " + conversationUser!!.userId
                            )
                            val userId = conversationUser!!.id!!
                            val server = externalSignalingServer!!
                            CoroutineScope(Dispatchers.IO).launch {
                                userManager.updateExternalSignalingServer(userId, server)
                            }
                        } else {
                            conversationUser!!.externalSignalingServer = externalSignalingServer
                        }

                        addIceServers(signalingSettingsOverall, apiVersion)
                    }
                    // The signaling, STUN and TURN servers can be on the local network even when the server isn't.
                    // Without the permission the call still starts, and fails to reach them.
                    isAwaitingLocalNetwork = true
                    localNetworkPermission.ensure(callServerUrls(signalingSettingsOverall.ocs?.settings))
                }

                override fun onError(e: Throwable) {
                    Log.e(TAG, e.message, e)
                }

                override fun onComplete() {
                    // unused atm
                }
            })
    }

    private fun callServerUrls(settings: SignalingSettingsDto?): List<String?> {
        val iceServers = settings?.stunServers.orEmpty() + settings?.turnServers.orEmpty()
        val iceServerUrls = iceServers.flatMap { it.urls.orEmpty() + it.url }
        return iceServerUrls + settings?.externalSignalingServer
    }

    private fun addIceServers(signalingSettingsOverall: SignalingSettingsOverall, apiVersion: Int) {
        if (signalingSettingsOverall.ocs!!.settings!!.stunServers != null) {
            val stunServers = signalingSettingsOverall.ocs!!.settings!!.stunServers
            if (apiVersion == ApiUtils.API_V3) {
                for ((_, urls) in stunServers!!) {
                    if (urls != null) {
                        for (url in urls) {
                            Log.d(TAG, "   STUN server url: $url")
                            iceServers!!.add(PeerConnection.IceServer(url))
                        }
                    }
                }
            } else {
                if (signalingSettingsOverall.ocs!!.settings!!.stunServers != null) {
                    for ((url) in stunServers!!) {
                        Log.d(TAG, "   STUN server url: $url")
                        iceServers!!.add(PeerConnection.IceServer(url))
                    }
                }
            }
        }

        if (signalingSettingsOverall.ocs!!.settings!!.turnServers != null) {
            val turnServers = signalingSettingsOverall.ocs!!.settings!!.turnServers
            for ((_, urls, username, credential) in turnServers!!) {
                if (urls != null) {
                    for (url in urls) {
                        Log.d(TAG, "   TURN server url: $url")
                        iceServers!!.add(PeerConnection.IceServer(url, username, credential))
                    }
                }
            }
        }
    }

    private fun checkCapabilities() {
        val state = uiState
        ncApi!!.getCapabilities(state.credentials, ApiUtils.getUrlForCapabilities(state.baseUrl))
            .retry(API_RETRIES)
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe(object : Observer<CapabilitiesOverall> {
                override fun onSubscribe(d: Disposable) {
                    // unused atm
                }

                override fun onNext(capabilitiesOverall: CapabilitiesOverall) {
                    // FIXME check for compatible Call API version
                    // The policy comes from these fresh capabilities, not from the cached ones of the user
                    capabilitiesOverall.ocs?.data?.capabilities?.let {
                        conversationUser.capabilities = it
                    }
                    if (hasExternalSignalingServer) {
                        setupAndInitiateWebSocketsConnection()
                    } else if (uiState.isCallEndToEndEncryptionEnabled) {
                        failCallEncryption(R.string.nc_call_e2ee_requires_hpb)
                    } else {
                        signalingMessageReceiver = internalSignalingMessageReceiver
                        signalingMessageReceiver!!.addListener(localParticipantMessageListener)
                        signalingMessageReceiver!!.addListener(offerMessageListener)
                        signalingMessageSender = internalSignalingMessageSender

                        hasMCU = false

                        messageSender = MessageSenderNoMcu(
                            signalingMessageSender,
                            getParticipantSessionKeys(),
                            peerConnectionWrapperList
                        )

                        joinRoomAndCall()
                    }
                }

                override fun onError(e: Throwable) {
                    logger.e(TAG, "Failed to fetch capabilities", e)
                    Snackbar.make(binding!!.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                    // unused atm
                }

                override fun onComplete() {
                    // unused atm
                }
            })
    }

    private fun getParticipantSessionKeys(): Set<String> =
        callViewModel.participants.value
            .mapNotNull { it.sessionKey }
            .toSet()

    private fun joinRoomAndCall() {
        val sessionId = ApplicationWideCurrentRoomHolder.getInstance().session.orEmpty()
        callForegroundService?.session?.update { it.copy(joinRoomInitiated = true, callSession = sessionId) }
        val state = uiState
        val apiVersion = ApiUtils.getConversationApiVersion(conversationUser, intArrayOf(ApiUtils.API_V4, 1))
        Log.d(TAG, "joinRoomAndCall")
        Log.d(TAG, "   baseUrl= ${state.baseUrl}")
        Log.d(TAG, "   roomToken= ${state.roomToken}")
        Log.d(TAG, "   callSession= $sessionId")
        val url = ApiUtils.getUrlForParticipantsActive(apiVersion, state.baseUrl, state.roomToken)
        Log.d(TAG, "   url= $url")

        // if session is empty, e.g. we when we got here by notification, we need to join the room to get a session
        if (sessionId.isEmpty()) {
            ncApi!!.joinRoom(state.credentials, url, state.conversationPassword)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .retry(API_RETRIES)
                .subscribe(object : Observer<RoomOverall> {
                    override fun onSubscribe(d: Disposable) {
                        // unused atm
                    }

                    override fun onNext(roomOverall: RoomOverall) {
                        val conversation = roomOverall.ocs!!.data!!
                        callForegroundService?.onConversationUpdated(conversation)
                        callRecordingViewModel!!.setRecordingState(conversation.callRecording)
                        Log.d(TAG, " new callSession by joinRoom= ${conversation.sessionId}")
                        callOrJoinRoomViaWebSocket()
                    }

                    override fun onError(e: Throwable) {
                        Log.e(TAG, "joinRoom onError", e)
                    }

                    override fun onComplete() {
                        Log.d(TAG, "joinRoom onComplete")
                    }
                })
        } else {
            // we are in a room and start a call -> same session needs to be used
            callOrJoinRoomViaWebSocket()
        }
    }

    private fun callOrJoinRoomViaWebSocket() {
        if (hasExternalSignalingServer) {
            webSocketClient!!.joinRoomWithRoomTokenAndSession(
                uiState.roomToken,
                uiState.callSession.ifEmpty { null },
                externalSignalingServer!!.federation
            )
        } else {
            performCall()
        }
    }

    private fun performCall() {
        val state = uiState
        fun getRoomAndContinue() {
            val getRoomApiVersion = ApiUtils.getConversationApiVersion(
                conversationUser,
                intArrayOf(ApiUtils.API_V4, 1)
            )
            ncApi!!.getRoom(
                state.credentials,
                ApiUtils.getUrlForRoom(getRoomApiVersion, state.baseUrl, state.roomToken)
            )
                .retry(API_RETRIES)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(object : Observer<RoomOverall> {
                    override fun onSubscribe(d: Disposable) {
                        // unused atm
                    }

                    override fun onNext(roomOverall: RoomOverall) {
                        val conversation = roomOverall.ocs!!.data!!
                        callForegroundService?.onConversationUpdated(conversation)
                        callRecordingViewModel!!.setRecordingState(conversation.callRecording)
                        startCallTimeCounter(conversation.callStartTime)

                        if (!uiState.isLeaving) {
                            if (uiState.status !== CallStatus.IN_CONVERSATION) {
                                callForegroundService?.transitionCallStatus(CallStatus.JOINED)
                            }
                            ApplicationWideCurrentRoomHolder.getInstance().isInCall = true
                            ApplicationWideCurrentRoomHolder.getInstance().isDialing = false
                            if (!hasExternalSignalingServer) {
                                pullSignalingMessages()
                            }
                        }
                    }

                    override fun onError(e: Throwable) {
                        Log.e(TAG, "Failed to get room", e)
                    }

                    override fun onComplete() {
                        // unused atm
                    }
                })
        }

        var inCallFlag = ParticipantDto.InCallFlags.IN_CALL
        if (state.canPublishAudioStream) {
            inCallFlag += ParticipantDto.InCallFlags.WITH_AUDIO
        }
        if (!state.isVoiceOnlyCall && state.canPublishVideoStream) {
            inCallFlag += ParticipantDto.InCallFlags.WITH_VIDEO
        }
        callParticipantList = CallParticipantList(signalingMessageReceiver)
        callParticipantList!!.addObserver(callParticipantListObserver)
        signalingMessageReceiver!!.removeListener(screenSharePermissionListener)
        signalingMessageReceiver!!.addListener(screenSharePermissionListener)

        if (hasMCU) {
            localStateBroadcaster = LocalStateBroadcasterMcu(localCallParticipantModel, messageSender)
        } else {
            localStateBroadcaster = LocalStateBroadcasterNoMcu(
                localCallParticipantModel,
                messageSender as MessageSenderNoMcu
            )
        }

        val apiVersion = ApiUtils.getCallApiVersion(conversationUser, intArrayOf(ApiUtils.API_V4, 1))
        ncApi!!.joinCall(
            state.credentials,
            ApiUtils.getUrlForCall(apiVersion, state.baseUrl, state.roomToken),
            inCallFlag,
            state.isCallWithoutNotification,
            state.recordingConsentGiven,
            state.callSilentFor.ifEmpty { null }
        )
            .subscribeOn(Schedulers.io())
            .retry(API_RETRIES)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe(object : Observer<GenericOverall> {
                override fun onSubscribe(d: Disposable) {
                    // unused atm
                }

                override fun onNext(genericOverall: GenericOverall) {
                    getRoomAndContinue()
                }

                override fun onError(e: Throwable) {
                    logger.e(TAG, "Failed to join call", e)
                    Snackbar.make(binding!!.root, R.string.nc_common_error_sorry, Snackbar.LENGTH_LONG).show()
                    callForegroundService?.hangup(shutDownView = true, endCallForAll = false)
                }

                override fun onComplete() {
                    // unused atm
                }
            })
    }

    private fun startCallTimeCounter(callStartTime: Long) {
        if (callStartTime != 0L &&
            hasSpreedFeatureCapability(
                conversationUser!!.capabilities!!.spreedCapability!!,
                SpreedFeatures.RECORDING_V1
            )
        ) {
            binding!!.callDuration.visibility = View.VISIBLE
            callTimeHandler.removeCallbacksAndMessages(null)
            val currentTimeInSec = System.currentTimeMillis() / SECOND_IN_MILLIS
            elapsedSeconds = currentTimeInSec - callStartTime

            val callTimeTask: Runnable = object : Runnable {
                override fun run() {
                    if (othersInCall) {
                        binding!!.callDuration.text = DateUtils.formatElapsedTime(elapsedSeconds)
                        if (elapsedSeconds.toInt() == CALL_TIME_ONE_HOUR) {
                            showCallRunningSinceOneHourOrMoreInfo()
                        }
                    } else {
                        binding!!.callDuration.text = CALL_DURATION_EMPTY
                    }

                    elapsedSeconds += 1
                    callTimeHandler.postDelayed(this, CALL_TIME_COUNTER_DELAY)
                }
            }
            callTimeHandler.post(callTimeTask)
        } else {
            binding!!.callDuration.visibility = View.GONE
        }
    }

    private fun showCallRunningSinceOneHourOrMoreInfo() {
        binding!!.callDuration.setTypeface(null, Typeface.BOLD)
        vibrateShort(context)
        Snackbar.make(
            binding!!.root,
            context.resources.getString(R.string.call_running_since_one_hour),
            Snackbar.LENGTH_LONG
        ).show()
    }

    private fun pullSignalingMessages() {
        val signalingApiVersion = ApiUtils.getSignalingApiVersion(conversationUser, intArrayOf(ApiUtils.API_V3, 2, 1))
        val delayOnError = AtomicInteger(0)
        val state = uiState

        ncApi!!.pullSignalingMessages(
            state.credentials,
            ApiUtils.getUrlForSignaling(signalingApiVersion, state.baseUrl, state.roomToken)
        )
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .repeatWhen { observable: Observable<Any?>? -> observable }
            .takeWhile { uiState.isConnectionEstablished }
            .doOnNext { delayOnError.set(0) }
            .retryWhen { errors: Observable<Throwable?> ->
                errors.flatMap { error: Throwable? ->
                    if (!uiState.isConnectionEstablished) {
                        return@flatMap Observable.error<Long>(error)
                    }
                    if (delayOnError.get() == 0) {
                        delayOnError.set(1)
                    } else if (delayOnError.get() < DELAY_ON_ERROR_STOP_THRESHOLD) {
                        delayOnError.set(delayOnError.get() * 2)
                    }
                    Observable.timer(delayOnError.get().toLong(), TimeUnit.SECONDS)
                }
            }
            .subscribe(object : Observer<SignalingOverall> {
                override fun onSubscribe(d: Disposable) {
                    signalingDisposable = d
                }

                override fun onNext(signalingOverall: SignalingOverall) {
                    receivedSignalingMessages(signalingOverall.ocs!!.signalings)
                }

                override fun onError(e: Throwable) {
                    dispose(signalingDisposable)
                }

                override fun onComplete() {
                    dispose(signalingDisposable)
                }
            })
    }

    private fun setupAndInitiateWebSocketsConnection() {
        if (webSocketConnectionHelper == null) {
            webSocketConnectionHelper = WebSocketConnectionHelper()
        }
        if (webSocketClient == null) {
            webSocketClient = WebSocketConnectionHelper.getExternalSignalingInstanceForServer(
                externalSignalingServer!!.externalSignalingServer,
                conversationUser,
                externalSignalingServer!!.externalSignalingTicket,
                uiState.credentials.isEmpty()
            )
            // Although setupAndInitiateWebSocketsConnection could be called several times the web socket is
            // initialized just once, so the message receiver is also initialized just once.
            signalingMessageReceiver = webSocketClient!!.getSignalingMessageReceiver()
            signalingMessageReceiver!!.addListener(localParticipantMessageListener)
            signalingMessageReceiver!!.addListener(offerMessageListener)
            signalingMessageSender = webSocketClient!!.signalingMessageSender

            // If the connection with the signaling server was not established yet the value will be false, but it will
            // be overwritten with the right value once the response to the "hello" message is received.
            hasMCU = webSocketClient!!.hasMCU()
            Log.d(TAG, "hasMCU is $hasMCU")

            messageSender = createMessageSender()
        } else {
            if (webSocketClient!!.isConnected && uiState.status === CallStatus.PUBLISHER_FAILED) {
                webSocketClient!!.restartWebSocket()
            }
        }
        // An already connected signaling server sends no new "hello", so the MCU requirement is checked here
        if (webSocketClient!!.isConnected && !ensureMcuForCallEncryption()) {
            return
        }
        joinRoomAndCall()
    }

    private fun initiateCall() {
        if (uiState.isConnectionEstablished) {
            Log.d(TAG, "connection already established")
            return
        }
        fetchSignalingSettings()
    }

    @Suppress("Detekt.NestedBlockDepth")
    @Subscribe(threadMode = ThreadMode.BACKGROUND)
    fun onMessageEvent(webSocketCommunicationEvent: WebSocketCommunicationEvent) {
        if (uiState.isLeaving) {
            return
        }
        if (webSocketCommunicationEvent.hashMap != null) {
            when (webSocketCommunicationEvent.type) {
                "hello" -> {
                    Log.d(TAG, "onMessageEvent 'hello'")

                    hasMCU = webSocketClient!!.hasMCU()
                    Log.d(TAG, "hasMCU is $hasMCU")

                    if (!ensureMcuForCallEncryption()) {
                        return
                    }

                    messageSender = createMessageSender()

                    if (!webSocketCommunicationEvent.hashMap.containsKey("oldResumeId")) {
                        if (uiState.status === CallStatus.RECONNECTING) {
                            callForegroundService?.hangup(shutDownView = false, endCallForAll = false)
                        } else {
                            callForegroundService?.transitionCallStatus(CallStatus.RECONNECTING)
                            runOnUiThread { initiateCall() }
                        }
                    }
                }

                "roomJoined" -> {
                    val state = uiState
                    Log.d(
                        TAG,
                        "onMessageEvent 'roomJoined' joinRoomInitiated=${state.joinRoomInitiated}" +
                            " currentCallStatus=${state.status}"
                    )
                    if (!state.joinRoomInitiated) {
                        Log.d(TAG, "Ignoring stale roomJoined event (joinRoomAndCall not yet called)")
                        return
                    }
                    startSendingNick()
                    if (webSocketCommunicationEvent.hashMap["roomToken"] == state.roomToken) {
                        if (state.status === CallStatus.IN_CONVERSATION) {
                            Log.d(
                                TAG,
                                "Already in conversation, skipping performCall()" +
                                    " (ChatActivity resume triggered spurious roomJoined)"
                            )
                        } else {
                            callForegroundService?.session?.update { it.copy(roomJoinRefreshes = 0) }
                            performCall()
                        }
                    }
                }

                "roomJoinFailed" -> {
                    Log.d(TAG, "onMessageEvent 'roomJoinFailed'")
                    if (callForegroundService?.onRoomJoinFailed() == true) {
                        joinRoomAndCall()
                    } else if (uiState.status !== CallStatus.IN_CONVERSATION) {
                        Log.e(TAG, "Joining the room for the call failed repeatedly, leaving")
                        runOnUiThread {
                            Toast.makeText(context, R.string.nc_call_join_failed, Toast.LENGTH_LONG).show()
                            finish()
                        }
                    }
                }

                "recordingStatus" -> {
                    Log.d(TAG, "onMessageEvent 'recordingStatus'")
                    if (webSocketCommunicationEvent.hashMap.containsKey(KEY_RECORDING_STATE)) {
                        val recordingStateString = webSocketCommunicationEvent.hashMap[KEY_RECORDING_STATE]
                        if (recordingStateString != null) {
                            runOnUiThread { callRecordingViewModel!!.setRecordingState(recordingStateString.toInt()) }
                        }
                    }
                }
            }
        }
    }

    private fun dispose(disposable: Disposable?) {
        if (disposable != null && !disposable.isDisposed) {
            disposable.dispose()
        } else if (disposable == null) {
            if (signalingDisposable != null && !signalingDisposable!!.isDisposed) {
                signalingDisposable!!.dispose()
                signalingDisposable = null
            }
        }
    }

    private fun receivedSignalingMessages(signalingList: List<SignalingDto>?) {
        if (signalingList != null) {
            for (signaling in signalingList) {
                try {
                    receivedSignalingMessage(signaling)
                } catch (e: IOException) {
                    Log.e(TAG, "Failed to process received signaling message", e)
                }
            }
        }
    }

    @Throws(IOException::class)
    private fun receivedSignalingMessage(signaling: SignalingDto) {
        val messageType = signaling.type
        if (!uiState.isConnectingOrEstablished) {
            return
        }

        when (messageType) {
            "usersInRoom" ->
                internalSignalingMessageReceiver.process(signaling.messageWrapper as List<Map<String?, Any?>>)

            "message" -> {
                val ncSignalingMessage = LoganSquare.parse(
                    signaling.messageWrapper.toString(),
                    NCSignalingMessageDto::class.java
                )
                internalSignalingMessageReceiver.process(ncSignalingMessage)
            }

            else ->
                Log.e(TAG, "unexpected message type when receiving signaling message")
        }
    }

    private fun teardownCallEngine(shutDownView: Boolean) {
        stopOrSuspendScreenSharing(shutDownView)

        stopCallingSound()
        callTimeHandler.removeCallbacksAndMessages(null)
        dispose(null)
        dispose(nickSendingDisposable)
        nickSendingDisposable = null

        if (shutDownView) {
            terminateAudioVideo()
            powerManagerUtils?.updatePhoneState(PowerManagerUtils.PhoneState.IDLE)
        }

        val peerConnectionIdsToEnd: MutableList<String> = ArrayList(peerConnectionWrapperList.size)
        for (wrapper in peerConnectionWrapperList) {
            peerConnectionIdsToEnd.add(wrapper.sessionId)
        }
        for (sessionId in peerConnectionIdsToEnd) {
            endPeerConnection(sessionId, "video")
            endPeerConnection(sessionId, "screen")
        }
        val callParticipantIdsToEnd: MutableList<String> = ArrayList(callViewModel.participants.value.size)
        for (sessionId in callViewModel.participants.value.map { it.sessionKey }) {
            sessionId?.let {
                callParticipantIdsToEnd.add(it)
            }
        }
        for (sessionId in callParticipantIdsToEnd) {
            removeCallParticipant(sessionId)
        }

        localStateBroadcaster?.destroy()
        localStateBroadcaster = null
        callParticipantList?.removeObserver(callParticipantListObserver)
        callParticipantList?.destroy()
        callParticipantList = null
        signalingMessageReceiver?.removeListener(screenSharePermissionListener)
    }

    private fun terminateAudioVideo() {
        if (videoCapturer != null) {
            try {
                videoCapturer!!.stopCapture()
            } catch (e: InterruptedException) {
                Log.e(TAG, "Failed to stop capturing while hanging up")
            }
            videoCapturer!!.dispose()
            videoCapturer = null
        }

        binding?.pipSelfVideoRenderer?.clearImage()
        binding?.pipSelfVideoRenderer?.release()
        if (audioSource != null) {
            audioSource!!.dispose()
            audioSource = null
        }
        runOnUiThread {
            audioRouteReady = false
            cancelAudioRouteReadyTimeout()
            synchronized(remoteAudioPlayoutLock) {
                remoteAudioPlayoutEnabled = false
                peerConnectionWrapperList.forEach { it.setRemoteAudioPlayoutEnabled(false) }
            }
            if (audioManager != null) {
                audioManager!!.stop()
                audioManager = null
            }
            phoneCallMediaPause.reset()
        }
        if (videoSource != null) {
            videoSource = null
        }
        if (peerConnectionFactory != null) {
            peerConnectionFactory = null
        }
        localAudioTrack = null
        localVideoTrack = null
        if (uiState.credentials.isEmpty() && hasExternalSignalingServer) {
            WebSocketConnectionHelper.deleteExternalSignalingInstanceForUserEntity(-1)
        }
    }

    private fun openConversationListInPrimaryTask(userId: Long) {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val appTasks = activityManager
            ?.appTasks
            ?.filter { appTask -> appTask.taskInfoOrNull()?.baseActivity?.packageName == packageName }
            .orEmpty()

        // the task of the app, also when it was started through the internal entry point, e.g. from a notification
        val primaryTask = AppTasks.findRunningAppTask(this, appTasks) { it.taskIdCompat != taskId }
            ?: appTasks.firstOrNull { appTask ->
                val taskInfo = appTask.taskInfoOrNull()
                taskInfo != null && taskInfo.taskIdCompat != taskId && !isCallOrShareTask(taskInfo)
            }

        val listIntent = ConversationsListActivity.createInPlaceAccountSwitchIntent(context, userId)
        val isShownInPrimaryTask = primaryTask != null &&
            primaryTask.startActivityIfPresent(context, listIntent) &&
            primaryTask.moveToFrontIfPresent()
        if (isShownInPrimaryTask) {
            val primaryTaskId = primaryTask.taskInfoOrNull()?.taskIdCompat
            appTasks
                .filter { appTask ->
                    val taskInfo = appTask.taskInfoOrNull()
                    taskInfo != null &&
                        !isCallOrShareTask(taskInfo) &&
                        taskInfo.taskIdCompat != primaryTaskId &&
                        taskInfo.taskIdCompat != taskId
                }
                .forEach { it.finishAndRemoveTaskIfPresent() }
        } else {
            startActivity(AppTasks.createRestartIntent(context, userId))
        }
    }

    /**
     * Whether [taskInfo] is the task of a call, or of a share (see ShareActivity), whose list would lose the shared
     * content if the conversation list of the call was opened in it, or the task was removed.
     */
    private fun isCallOrShareTask(taskInfo: ActivityManager.RecentTaskInfo): Boolean {
        val baseActivityName = taskInfo.baseActivity?.className
        return baseActivityName == CallActivity::class.java.name ||
            baseActivityName == CallNotificationActivity::class.java.name ||
            taskInfo.isShareTask
    }

    private fun startVideoCapture(isPortrait: Boolean) {
        val (width, height) = if (isPortrait) {
            WIDTH_4_TO_3_RATIO to HEIGHT_4_TO_3_RATIO
        } else {
            WIDTH_16_TO_9_RATIO to HEIGHT_16_TO_9_RATIO
        }

        videoCapturer?.let {
            it.stopCapture()
            it.startCapture(width, height, FRAME_RATE)
        }
    }

    private fun setupOrientationListener(context: Context) {
        var lastAspectRatio = ""

        val orientationEventListener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                when (orientation) {
                    in ANGLE_0..ANGLE_PORTRAIT_RIGHT_THRESHOLD,
                    in ANGLE_PORTRAIT_LEFT_THRESHOLD..ANGLE_FULL -> {
                        if (lastAspectRatio != RATIO_4_TO_3) {
                            lastAspectRatio = RATIO_4_TO_3
                            startVideoCapture(true)
                        }
                    }

                    in ANGLE_LANDSCAPE_RIGHT_THRESHOLD_MIN..ANGLE_LANDSCAPE_RIGHT_THRESHOLD_MAX,
                    in ANGLE_LANDSCAPE_LEFT_THRESHOLD_MIN..ANGLE_LANDSCAPE_LEFT_THRESHOLD_MAX -> {
                        if (lastAspectRatio != RATIO_16_TO_9) {
                            lastAspectRatio = RATIO_16_TO_9
                            startVideoCapture(false)
                        }
                    }
                }
            }
        }
        orientationEventListener.enable()
    }

    @Suppress("Detekt.ComplexMethod")
    private fun handleCallParticipantsChanged(
        joined: Collection<ParticipantDto>,
        updated: Collection<ParticipantDto>,
        left: Collection<ParticipantDto>,
        unchanged: Collection<ParticipantDto>
    ) {
        Log.d(TAG, "handleCallParticipantsChanged")

        // The signaling session is the same as the Nextcloud session only when internal signaling is used.
        // With external signaling (HPB), participant session IDs are HPB session IDs regardless of MCU.
        var currentSessionId = uiState.callSession.ifEmpty { null }
        if (webSocketClient != null) {
            currentSessionId = webSocketClient!!.sessionId
        }
        Log.d(TAG, "   currentSessionId is $currentSessionId")

        val participantsInCall: MutableList<ParticipantDto> = ArrayList()
        participantsInCall.addAll(joined)
        participantsInCall.addAll(updated)
        participantsInCall.addAll(unchanged)

        var isSelfInCall = false
        var selfParticipant: ParticipantDto? = null

        for (participant in participantsInCall) {
            val inCallFlag = participant.inCall
            if (participant.sessionId != currentSessionId) {
                Log.d(
                    TAG,
                    "   inCallFlag of participant " +
                        participant.sessionId!!.substring(0, SESSION_ID_PREFFIX_END) +
                        " : " +
                        inCallFlag
                )
            } else {
                Log.d(TAG, "   inCallFlag of currentSessionId: $inCallFlag")
                isSelfInCall = inCallFlag != 0L
                selfParticipant = participant
            }
        }

        if (!isSelfInCall &&
            !uiState.isLeaving &&
            ApplicationWideCurrentRoomHolder.getInstance().isInCall
        ) {
            Log.d(TAG, "Most probably a moderator ended the call for all.")
            callForegroundService?.hangup(shutDownView = true, endCallForAll = false)
            return
        }

        if (!isSelfInCall) {
            Log.d(TAG, "Self not in call, disconnecting from all other sessions")
            stopOrSuspendScreenSharing(shutDownView = false)
            removeSessions(participantsInCall)
            return
        }
        if (uiState.isLeaving || (hasMCU && !ensureCallEncryption())) {
            return
        }
        if (hasMCU) {
            setUpOwnPublishers()
        }
        handleJoinedCallParticipantsChanged(selfParticipant, joined, currentSessionId)

        // Must consider everyone currently in the call, not only the participants that joined with this update.
        // Otherwise any update without joins (e.g. a participant toggling audio/video) resets it to false.
        othersInCall = participantsInCall.any { it.sessionId != currentSessionId && it.inCall != 0L }

        // Only transition when someone else actually joined, so that mere updates (e.g. audio/video toggles) can not
        // switch the status to IN_CONVERSATION while the call is being re-established.
        val othersJoined = joined.any { it.sessionId != currentSessionId }
        if (othersJoined && uiState.status !== CallStatus.IN_CONVERSATION) {
            callForegroundService?.transitionCallStatus(CallStatus.IN_CONVERSATION)
        }
        removeSessions(left)
    }

    /**
     * Ensures that the own publishing peers are set up. The screen share publisher is closed while reconnecting, so it
     * is set up again once back in the call.
     */
    private fun setUpOwnPublishers() {
        getOrCreatePeerConnectionWrapperForSessionIdAndType(webSocketClient!!.sessionId, VIDEO_STREAM_TYPE_VIDEO, true)
        localScreenShareController.ensurePublisher()
    }

    private fun removeSessions(sessions: Collection<ParticipantDto>) {
        for ((_, _, _, _, _, _, _, _, _, _, session) in sessions) {
            Log.d(TAG, "   session that will be removed is: $session")
            endPeerConnection(session, "video")
            endPeerConnection(session, "screen")
            localScreenShareController.onParticipantLeft(session)
            removeCallParticipant(session)
        }
    }

    private fun handleJoinedCallParticipantsChanged(
        selfParticipant: ParticipantDto?,
        joined: Collection<ParticipantDto>,
        currentSessionId: String?
    ) {
        val selfParticipantHasAudioOrVideo = participantInCallFlagsHaveAudioOrVideo(selfParticipant)
        for (participant in joined) {
            if (uiState.isLeaving) {
                return
            }
            val sessionId = participant.sessionId
            if (sessionId == null) {
                Log.w(TAG, "Null sessionId for call participant, this should not happen: $participant")
                continue
            }
            if (sessionId == currentSessionId) {
                continue
            }
            val participantHasAudioOrVideo = participantInCallFlagsHaveAudioOrVideo(participant)
            val shouldCreatePeerConnection = hasMCUAndAudioVideo(participantHasAudioOrVideo) ||
                hasNoMCUAndAudioVideo(
                    participantHasAudioOrVideo,
                    selfParticipantHasAudioOrVideo,
                    sessionId,
                    currentSessionId!!
                )
            Log.d(
                TAG,
                "   newSession joined: $sessionId " +
                    "(actorType=${participant.actorType}, " +
                    "inCall=${participant.inCall}, " +
                    "hasAudioOrVideo=$participantHasAudioOrVideo, " +
                    "createPeerConnection=$shouldCreatePeerConnection)"
            )
            addCallParticipant(sessionId)

            if (participant.actorType != null && participant.actorId != null) {
                callViewModel.getParticipant(sessionId)?.updateActor(participant.actorType, participant.actorId)
            }

            if (participant.internal != null) {
                callViewModel.getParticipant(sessionId)?.updateIsInternal(participant.internal == true)
            }

            val nick: String? = if (hasExternalSignalingServer) {
                webSocketClient!!.getDisplayNameForSession(sessionId)
            } else {
                if (offerAnswerNickProviders[sessionId] != null) offerAnswerNickProviders[sessionId]?.nick else ""
            }

            callViewModel.getParticipant(sessionId)?.updateNick(nick)

            // FIXME Without MCU, PeerConnectionWrapper only sends an offer if the local session ID is higher than the
            // remote session ID. However, if the other participant does not have audio nor video that participant
            // will not send an offer, so no connection is actually established when the remote participant has a
            // higher session ID but is not publishing media.
            if (shouldCreatePeerConnection) {
                Log.d(TAG, "   → Creating PeerConnection for $sessionId")
                getOrCreatePeerConnectionWrapperForSessionIdAndType(sessionId, VIDEO_STREAM_TYPE_VIDEO, false)
            } else {
                Log.d(
                    TAG,
                    "   → Skipping PeerConnection for $sessionId " +
                        "(hasAudioOrVideo=$participantHasAudioOrVideo, " +
                        "sessionIdCompare=${sessionId < currentSessionId})"
                )
                callViewModel.getParticipant(sessionId)?.setPeerConnection(null)
            }
        }
    }

    private fun hasMCUAndAudioVideo(participantHasAudioOrVideo: Boolean): Boolean = hasMCU && participantHasAudioOrVideo

    private fun hasNoMCUAndAudioVideo(
        participantHasAudioOrVideo: Boolean,
        selfParticipantHasAudioOrVideo: Boolean,
        sessionId: String,
        currentSessionId: String
    ): Boolean =
        !hasMCU && selfParticipantHasAudioOrVideo && (!participantHasAudioOrVideo || sessionId < currentSessionId)

    private fun participantInCallFlagsHaveAudioOrVideo(participant: ParticipantDto?): Boolean =
        if (participant == null) {
            false
        } else {
            participant.inCall and ParticipantDto.InCallFlags.WITH_AUDIO.toLong() > 0 ||
                !uiState.isVoiceOnlyCall &&
                participant.inCall and ParticipantDto.InCallFlags.WITH_VIDEO.toLong() > 0
        }

    private fun getPeerConnectionWrapperForSessionIdAndType(sessionId: String?, type: String): PeerConnectionWrapper? {
        for (wrapper in peerConnectionWrapperList) {
            if (wrapper.sessionId == sessionId && wrapper.videoStreamType == type) {
                return wrapper
            }
        }
        return null
    }

    private fun getOrCreatePeerConnectionWrapperForSessionIdAndType(
        sessionId: String?,
        type: String,
        publisher: Boolean
    ): PeerConnectionWrapper? {
        var peerConnectionWrapper = getPeerConnectionWrapperForSessionIdAndType(sessionId, type)

        return if (peerConnectionWrapper != null) {
            peerConnectionWrapper
        } else {
            if (peerConnectionFactory == null) {
                logger.e(TAG, "peerConnectionFactory was null in getOrCreatePeerConnectionWrapperForSessionIdAndType")
                Snackbar.make(
                    binding!!.root,
                    context.resources.getString(R.string.nc_common_error_sorry),
                    Snackbar.LENGTH_LONG
                ).show()
                callForegroundService?.hangup(shutDownView = true, endCallForAll = false)
                return null
            }
            peerConnectionWrapper = createPeerConnectionWrapperForSessionIdAndType(publisher, sessionId, type)
                ?: return null
            synchronized(remoteAudioPlayoutLock) {
                peerConnectionWrapperList.add(peerConnectionWrapper)
                peerConnectionWrapper.setRemoteAudioPlayoutEnabled(remoteAudioPlayoutEnabled)
            }
            if (!publisher) {
                if (!callViewModel.doesParticipantExist(sessionId)) {
                    addCallParticipant(sessionId)
                }

                if ("screen" == type) {
                    callViewModel.getParticipant(sessionId)?.setScreenPeerConnection(peerConnectionWrapper)
                } else {
                    callViewModel.getParticipant(sessionId)?.setPeerConnection(peerConnectionWrapper)
                }
            }
            if (publisher) {
                peerConnectionWrapper.addObserver(selfPeerConnectionObserver)
                startSendingNick()
            }
            peerConnectionWrapper
        }
    }

    private fun createPeerConnectionWrapperForSessionIdAndType(
        publisher: Boolean,
        sessionId: String?,
        type: String
    ): PeerConnectionWrapper? {
        fun getPeerConnectionFactory(type: String): PeerConnectionFactory? {
            fun initScreenSharePeerConnectionFactory(): PeerConnectionFactory? {
                val options = PeerConnectionFactory.Options()
                val softwareVideoEncoderFactory = SoftwareVideoEncoderFactory()
                val softwareVideoDecoderFactory = SoftwareVideoDecoderFactory()
                screenSharePeerConnectionFactory = PeerConnectionFactory.builder()
                    .setOptions(options)
                    .setVideoEncoderFactory(softwareVideoEncoderFactory)
                    .setVideoDecoderFactory(softwareVideoDecoderFactory)
                    .createPeerConnectionFactory()
                return screenSharePeerConnectionFactory
            }

            val tempPeerConnectionFactory = if (type == "screen") {
                screenSharePeerConnectionFactory ?: run {
                    initScreenSharePeerConnectionFactory()
                }
            } else {
                peerConnectionFactory
            }
            return tempPeerConnectionFactory
        }

        val tempPeerConnectionFactory: PeerConnectionFactory?
        val tempSdpConstraints: MediaConstraints?
        val tempIsMCUPublisher: Boolean
        val tempHasMCU: Boolean
        val tempLocalStream: MediaStream?
        if (hasMCU && publisher) {
            tempPeerConnectionFactory = peerConnectionFactory
            tempSdpConstraints = sdpConstraintsForMCUPublisher
            tempIsMCUPublisher = true
            tempHasMCU = true
            tempLocalStream = localStream
        } else if (hasMCU) {
            tempPeerConnectionFactory = getPeerConnectionFactory(type)
            tempSdpConstraints = MediaConstraintsHelper(sdpConstraints)
                .copy()
                .applyIf(type == "screen") { replaceOrAddConstraint("OfferToReceiveVideo", "true") }
                .build()
            tempIsMCUPublisher = false
            tempHasMCU = true
            tempLocalStream = null
        } else {
            tempPeerConnectionFactory = getPeerConnectionFactory(type)
            tempSdpConstraints = MediaConstraintsHelper(sdpConstraints)
                .copy()
                .applyIf(type == "screen") { replaceOrAddConstraint("OfferToReceiveVideo", "true") }
                .build()
            tempIsMCUPublisher = false
            tempHasMCU = false
            tempLocalStream = if ("screen" != type) {
                localStream
            } else {
                null
            }
        }

        val (senderKeyRing, receiverKeyRing) = keyRingsFor(tempIsMCUPublisher, tempHasMCU, sessionId)

        return try {
            PeerConnectionWrapper(
                tempPeerConnectionFactory,
                iceServers,
                tempSdpConstraints,
                sessionId,
                // #6169: the remote sessionId is a signaling-layer session ID when external signaling
                // is used, so the offerer election must compare same-namespace IDs. Pass the local
                // signaling session (matching the currentSessionId resolution used elsewhere); with
                // internal signaling webSocketClient == null, so callSession is used as before.
                getOwnSessionId(),
                tempLocalStream,
                tempIsMCUPublisher,
                tempHasMCU,
                type,
                signalingMessageReceiver,
                signalingMessageSender,
                uiState.isCallEndToEndEncryptionEnabled,
                senderKeyRing,
                receiverKeyRing
            )
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Not creating a connection to $sessionId", e)
            failCallEncryption(R.string.nc_call_e2ee_setup_failed)
            null
        }
    }

    // The key exchange only exists with the MCU: own keys go to the publisher, the remote keys to each subscriber.
    private fun keyRingsFor(
        isMCUPublisher: Boolean,
        hasMCU: Boolean,
        sessionId: String?
    ): Pair<FrameKeyRing?, FrameKeyRing?> {
        val callEncryption = callEncryption() ?: return null to null
        return when {
            isMCUPublisher -> callEncryption.ownKeyRing to null
            hasMCU && sessionId != null -> null to callEncryption.keyRing(sessionId)
            else -> null to null
        }
    }

    private fun addCallParticipant(sessionId: String?) {
        val callParticipantMessageListener: CallParticipantMessageListener =
            CallActivityCallParticipantMessageListener(sessionId)
        callParticipantMessageListeners[sessionId] = callParticipantMessageListener
        signalingMessageReceiver!!.addListener(callParticipantMessageListener, sessionId)
        if (!hasExternalSignalingServer) {
            val offerAnswerNickProvider = OfferAnswerNickProvider(sessionId)
            offerAnswerNickProviders[sessionId] = offerAnswerNickProvider
            signalingMessageReceiver!!.addListener(
                offerAnswerNickProvider.videoWebRtcMessageListener,
                sessionId,
                "video"
            )
            signalingMessageReceiver!!.addListener(
                offerAnswerNickProvider.screenWebRtcMessageListener,
                sessionId,
                "screen"
            )
        }

        val state = uiState
        callViewModel.addParticipant(
            state.baseUrl,
            state.roomToken,
            sessionId!!,
            signalingMessageReceiver!!
        )

        // Pass the live StateFlow so LocalStateBroadcasterNoMcu can observe ICE state changes
        // and send the local state exactly when the data channel becomes ready.
        localStateBroadcaster?.handleCallParticipantAdded(callViewModel.getParticipant(sessionId)!!.uiState)

        localScreenShareController.onParticipantJoined(sessionId)

        initPipMode()
    }

    private fun endPeerConnection(sessionId: String?, type: String) {
        val peerConnectionWrapper = getPeerConnectionWrapperForSessionIdAndType(sessionId, type) ?: return
        if (webSocketClient != null &&
            webSocketClient!!.sessionId != null &&
            webSocketClient!!.sessionId == sessionId
        ) {
            peerConnectionWrapper.removeObserver(selfPeerConnectionObserver)
        }

        if ("screen" == type) {
            callViewModel.getParticipant(sessionId)?.setScreenPeerConnection(null)
        } else {
            callViewModel.getParticipant(sessionId)?.setPeerConnection(null)
        }

        peerConnectionWrapper.removePeerConnection()
        peerConnectionWrapperList.remove(peerConnectionWrapper)
    }

    private fun removeCallParticipant(sessionId: String?) {
        if (!callViewModel.doesParticipantExist(sessionId)) {
            return
        }

        callViewModel.removeParticipant(sessionId!!)

        localStateBroadcaster?.handleCallParticipantRemoved(sessionId)

        val listener = callParticipantMessageListeners.remove(sessionId)
        signalingMessageReceiver!!.removeListener(listener)
        val offerAnswerNickProvider = offerAnswerNickProviders.remove(sessionId)
        if (offerAnswerNickProvider != null) {
            signalingMessageReceiver!!.removeListener(offerAnswerNickProvider.videoWebRtcMessageListener)
            signalingMessageReceiver!!.removeListener(offerAnswerNickProvider.screenWebRtcMessageListener)
        }
        initPipMode()
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onMessageEvent(configurationChangeEvent: ConfigurationChangeEvent?) {
        powerManagerUtils!!.setOrientation(Objects.requireNonNull(resources).configuration.orientation)
        initPipMode()
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onMessageEvent(proximitySensorEvent: ProximitySensorEvent) {
        isProximityNear =
            proximitySensorEvent.proximitySensorEventType == ProximitySensorEvent.ProximitySensorEventType.SENSOR_NEAR
        if (!uiState.isVoiceOnlyCall) {
            val enableVideo = proximitySensorEvent.proximitySensorEventType ==
                ProximitySensorEvent.ProximitySensorEventType.SENSOR_FAR &&
                videoOn
            if (permissionUtil!!.isCameraPermissionGranted() &&
                uiState.isConnectingOrEstablished &&
                videoOn &&
                localVideoTrack != null &&
                enableVideo != localVideoTrack!!.enabled()
            ) {
                toggleMedia(enableVideo, true)
            }
        }
    }

    private fun startSendingNick() {
        dispose(nickSendingDisposable)
        nickSendingDisposable = null
        val dataChannelMessage = DataChannelMessageDto()
        dataChannelMessage.type = "nickChanged"
        val nickChangedPayload: MutableMap<String, String> = HashMap()
        nickChangedPayload["userid"] = conversationUser!!.userId!!
        nickChangedPayload["name"] = conversationUser!!.displayName!!
        dataChannelMessage.payloadMap = nickChangedPayload.toMap()
        for (peerConnectionWrapper in peerConnectionWrapperList) {
            if (peerConnectionWrapper.isMCUPublisher) {
                Observable
                    .interval(1, TimeUnit.SECONDS)
                    .takeWhile { uiState.isConnectionEstablished && !isDestroyed }
                    .observeOn(Schedulers.io())
                    .subscribe(object : Observer<Long> {
                        override fun onSubscribe(d: Disposable) {
                            nickSendingDisposable = d
                        }

                        override fun onNext(aLong: Long) {
                            peerConnectionWrapper.send(dataChannelMessage)
                        }

                        override fun onError(e: Throwable) {
                            // unused atm
                        }

                        override fun onComplete() {
                            // unused atm
                        }
                    })
                break
            }
        }
    }

    private fun requestCallingSound() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread { requestCallingSound() }
            return
        }
        callingSoundRequested = true
        maybeStartCallingSound()
    }

    private fun isRemoteAudioPlayoutAllowed(): Boolean =
        uiState.isConnectionEstablished && (audioRouteReady || audioRouteReadyTimedOut)

    private fun updateAudioRouteReadyTimeout() {
        if (audioRouteReady) {
            cancelAudioRouteReadyTimeout()
        } else if (!audioRouteReadyTimedOut && !audioRouteReadyTimeoutScheduled) {
            audioRouteReadyTimeoutScheduled = true
            audioRouteHandler.postDelayed(audioRouteReadyTimeoutRunnable, AUDIO_ROUTE_READY_TIMEOUT)
        }
    }

    private fun cancelAudioRouteReadyTimeout() {
        audioRouteHandler.removeCallbacks(audioRouteReadyTimeoutRunnable)
        audioRouteReadyTimeoutScheduled = false
        audioRouteReadyTimedOut = false
    }

    private fun onAudioRouteReadyTimeout() {
        audioRouteReadyTimeoutScheduled = false
        if (audioManager == null || audioRouteReady) {
            return
        }
        Log.w(TAG, "Audio route was not confirmed in time, playing remote audio on the current route")
        audioRouteReadyTimedOut = true
        updateRemoteAudioPlayout()
    }

    private fun updateRemoteAudioPlayout() {
        synchronized(remoteAudioPlayoutLock) {
            val enabled = isRemoteAudioPlayoutAllowed()
            remoteAudioPlayoutEnabled = enabled
            peerConnectionWrapperList.forEach { it.setRemoteAudioPlayoutEnabled(enabled) }
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun maybeStartCallingSound() {
        if (!callingSoundRequested || mediaPlayer != null || audioManager?.isAudioRouteReady != true) {
            return
        }
        val ringtoneUri: Uri? = if (uiState.isIncomingCallFromNotification) {
            getCallRingtoneUri(applicationContext, appPreferences)
        } else {
            ("android.resource://" + applicationContext.packageName + "/raw/tr110_1_kap8_3_freiton1").toUri()
        }
        if (ringtoneUri != null) {
            val player = MediaPlayer()
            mediaPlayer = player
            try {
                player.setDataSource(this, ringtoneUri)
                val audioAttributes = AudioAttributes.Builder().setContentType(
                    AudioAttributes.CONTENT_TYPE_SONIFICATION
                )
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .build()
                player.setAudioAttributes(audioAttributes)
                player.setOnPreparedListener { preparedPlayer ->
                    if (mediaPlayer === preparedPlayer &&
                        callingSoundRequested &&
                        audioManager?.isAudioRouteReady == true
                    ) {
                        preparedPlayer.isLooping = true
                        preparedPlayer.start()
                    } else {
                        if (mediaPlayer === preparedPlayer) {
                            mediaPlayer = null
                        }
                        preparedPlayer.release()
                    }
                }
                player.prepareAsync()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to play calling sound", e)
                if (mediaPlayer === player) {
                    mediaPlayer = null
                }
                player.release()
            }
        }
    }

    private fun stopCallingSound() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread { stopCallingSound() }
            return
        }
        callingSoundRequested = false
        releaseCallingSound()
    }

    private fun releaseCallingSound() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread { releaseCallingSound() }
            return
        }
        val player = mediaPlayer ?: return
        mediaPlayer = null
        player.setOnPreparedListener(null)
        try {
            if (player.isPlaying) {
                player.stop()
            }
        } catch (e: IllegalStateException) {
            Log.e(TAG, "mediaPlayer was not initialized", e)
        } finally {
            player.release()
        }
    }

    fun addReactionForAnimation(emoji: String?, displayName: String?) {
        reactionAnimator!!.addReaction(emoji!!, displayName!!)
    }

    /**
     * Temporary implementation of SignalingMessageReceiver until signaling related code is extracted from
     * CallActivity.
     *
     *
     * All listeners are called in the main thread.
     */
    private class InternalSignalingMessageReceiver : SignalingMessageReceiver() {
        fun process(users: List<Map<String?, Any?>>) {
            processUsersInRoom(users)
        }

        fun process(message: NCSignalingMessageDto) {
            processSignalingMessage(message)
        }
    }

    private inner class OfferAnswerNickProvider(private val sessionId: String?) {
        val videoWebRtcMessageListener: WebRtcMessageListener = WebRtcMessageListener()
        val screenWebRtcMessageListener: WebRtcMessageListener = WebRtcMessageListener()
        var nick: String? = null
            private set

        private inner class WebRtcMessageListener : SignalingMessageReceiver.WebRtcMessageListener {
            override fun onOffer(sdp: String, nick: String?) {
                onOfferOrAnswer(nick)
            }

            override fun onAnswer(sdp: String, nick: String?) {
                onOfferOrAnswer(nick)
            }

            override fun onCandidate(sdpMid: String, sdpMLineIndex: Int, sdp: String) {
                // unused atm
            }

            override fun onEndOfCandidates() {
                // unused atm
            }
        }

        private fun onOfferOrAnswer(nick: String?) {
            this.nick = nick
            callViewModel.getParticipant(sessionId)?.updateNick(nick)
        }
    }

    private inner class CallActivityCallParticipantMessageListener(private val sessionId: String?) :
        CallParticipantMessageListener {
        override fun onRaiseHand(state: Boolean, timestamp: Long) {
            if (state) {
                CoroutineScope(Dispatchers.Main).launch {
                    callViewModel.getParticipant(sessionId)?.uiState?.value?.nick?.let {
                        Snackbar.make(
                            binding!!.root,
                            String.format(context.resources.getString(R.string.nc_call_raised_hand), it),
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }

        override fun onReaction(reaction: String) {
            CoroutineScope(Dispatchers.Main).launch {
                callViewModel.getParticipant(sessionId)?.uiState?.value?.nick?.let {
                    addReactionForAnimation(
                        emoji = reaction,
                        displayName = it
                    )
                }
            }
        }

        override fun onUnshareScreen() {
            endPeerConnection(sessionId, "screen")
        }
    }

    private inner class CallActivitySelfPeerConnectionObserver : PeerConnectionObserver {
        override fun onStreamAdded(mediaStream: MediaStream) {
            // unused atm
        }

        override fun onStreamRemoved(mediaStream: MediaStream) {
            // unused atm
        }

        override fun onIceConnectionStateChanged(iceConnectionState: IceConnectionState) {
            runOnUiThread {
                if (iceConnectionState == IceConnectionState.FAILED) {
                    // Don't hang up if the activity is just backgrounded (e.g., task switching).
                    // The ICE failure is likely transient due to the activity being stopped.
                    // The connection will recover when the activity resumes.
                    // While sharing the screen the call is expected to be in background and may not be resumed for
                    // a long time, so it reconnects instead.
                    if (!active &&
                        !localScreenShareController.isSharing &&
                        uiState.status === CallStatus.IN_CONVERSATION
                    ) {
                        Log.d(TAG, "ICE FAILED while backgrounded, skipping hangup (will recover on resume)")
                        return@runOnUiThread
                    }
                    callForegroundService?.transitionCallStatus(CallStatus.PUBLISHER_FAILED)
                    webSocketClient!!.clearResumeId()
                    callForegroundService?.hangup(shutDownView = false, endCallForAll = false)
                }
            }
        }
    }

    private inner class InternalSignalingMessageSender : SignalingMessageSender {
        override fun send(ncSignalingMessage: NCSignalingMessageDto) {
            addLocalParticipantNickIfNeeded(ncSignalingMessage)
            val serializedNcSignalingMessage: String = try {
                LoganSquare.serialize(ncSignalingMessage)
            } catch (e: IOException) {
                Log.e(TAG, "Failed to serialize signaling message", e)
                return
            }

            // The message wrapper can not be defined in a JSON model to be directly serialized, as sent messages
            // need to be serialized twice; first the signaling message, and then the wrapper as a whole. Received
            // messages, on the other hand, just need to be deserialized once.
            val state = uiState
            val stringBuilder = StringBuilder()
            stringBuilder.append('{')
                .append("\"fn\":\"")
                .append(StringEscapeUtils.escapeJson(serializedNcSignalingMessage))
                .append('\"')
                .append(',')
                .append("\"sessionId\":")
                .append('\"').append(StringEscapeUtils.escapeJson(state.callSession)).append('\"')
                .append(',')
                .append("\"ev\":\"message\"")
                .append('}')
            val strings: MutableList<String> = ArrayList()
            val stringToSend = stringBuilder.toString()
            strings.add(stringToSend)
            val apiVersion = ApiUtils.getSignalingApiVersion(conversationUser, intArrayOf(ApiUtils.API_V3, 2, 1))
            ncApi!!.sendSignalingMessages(
                state.credentials,
                ApiUtils.getUrlForSignaling(apiVersion, state.baseUrl, state.roomToken),
                strings.toString()
            )
                .retry(API_RETRIES)
                .subscribeOn(Schedulers.io())
                .subscribe(object : Observer<SignalingOverall> {
                    override fun onSubscribe(d: Disposable) {
                        // unused atm
                    }

                    override fun onNext(signalingOverall: SignalingOverall) {
                        // When sending messages to the internal signaling server the response has been empty since
                        // Talk v2.9.0, so it is not really needed to process it, but there is no harm either in
                        // doing that, as technically messages could be returned.
                        receivedSignalingMessages(signalingOverall.ocs!!.signalings)
                    }

                    override fun onError(e: Throwable) {
                        Log.e(TAG, "Failed to send signaling message", e)
                    }

                    override fun onComplete() {
                        // unused atm
                    }
                })
        }

        /**
         * Adds the local participant nick to offers and answers.
         *
         *
         * For legacy reasons the offers and answers sent when the internal signaling server is used are expected to
         * provide the nick of the local participant.
         *
         * @param ncSignalingMessage the message to add the nick to
         */
        private fun addLocalParticipantNickIfNeeded(ncSignalingMessage: NCSignalingMessageDto) {
            val type = ncSignalingMessage.type
            if ("offer" != type && "answer" != type) {
                return
            }
            val payload = ncSignalingMessage.payload
                ?: // Broken message, this should not happen
                return
            payload.nick = conversationUser!!.displayName
        }
    }

    private inner class MicrophoneButtonTouchListener : OnTouchListener {
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            v.onTouchEvent(event)
            if (isPushToTalkRelease(event.action)) {
                stopPushToTalk()
            }
            return true
        }
    }

    // ACTION_CANCEL must end push to talk just like ACTION_UP, otherwise the microphone stays enabled although
    // the gesture was aborted (e.g. by a system gesture or the notification shade) and the button shows "muted".
    private fun stopPushToTalk() {
        if (!isPushToTalkActive) {
            return
        }
        isPushToTalkActive = false
        binding!!.microphoneButton.setImageResource(R.drawable.ic_mic_off_white_24px)
        pulseAnimation!!.stop()
        toggleMedia(false, false)
        pendingTelecomMute?.let {
            pendingTelecomMute = null
            applyTelecomMute(it)
        }
    }

    @Subscribe(threadMode = ThreadMode.BACKGROUND)
    fun onMessageEvent(networkEvent: NetworkEvent) {
        if (networkEvent.networkConnectionEvent == NetworkEvent.NetworkConnectionEvent.NETWORK_CONNECTED ||
            networkEvent.networkConnectionEvent == NetworkEvent.NetworkConnectionEvent.NETWORK_DISCONNECTED
        ) {
            callForegroundService?.session?.cancelCallingTimeout()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        Log.d(
            TAG,
            "onPictureInPictureModeChanged: isInPictureInPictureMode=$isInPictureInPictureMode" +
                " currentCallStatus=${uiState.status}"
        )
        isInPipMode = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            mReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (MICROPHONE_PIP_INTENT_NAME != intent.action) {
                        return
                    }
                    when (intent.getIntExtra(MICROPHONE_PIP_INTENT_EXTRA_ACTION, 0)) {
                        MICROPHONE_PIP_REQUEST_MUTE, MICROPHONE_PIP_REQUEST_UNMUTE -> onMicrophoneClick()
                    }
                }
            }
            registerPermissionHandlerBroadcastReceiver(
                mReceiver,
                IntentFilter(MICROPHONE_PIP_INTENT_NAME),
                permissionUtil!!.privateBroadcastPermission,
                null,
                ReceiverFlag.NotExported
            )
            updateUiForPipMode()
        } else {
            unregisterReceiver(mReceiver)
            mReceiver = null
            updateUiForNormalMode()
        }
    }

    private fun updatePictureInPictureActions(@DrawableRes iconId: Int, title: String?, requestCode: Int) {
        if (isPipModePossible) {
            val actions = ArrayList<RemoteAction>()
            val icon = Icon.createWithResource(this, iconId)
            // immutable also before Android 12, where it was mutable by default
            val intent = PendingIntent.getBroadcast(
                this,
                requestCode,
                Intent(MICROPHONE_PIP_INTENT_NAME).putExtra(MICROPHONE_PIP_INTENT_EXTRA_ACTION, requestCode),
                PendingIntent.FLAG_IMMUTABLE
            )
            actions.add(RemoteAction(icon, title!!, title, intent))
            mPictureInPictureParamsBuilder.setActions(actions)
            setPictureInPictureParams(mPictureInPictureParamsBuilder.build())
        }
    }

    private var pipUiInitialized = false

    // The PIP layout depends on whether exactly one remote participant is shown, so it is redone when that changes
    private fun observeParticipantCountForPip() {
        lifecycleScope.launch {
            callViewModel.participants.map { it.size }.distinctUntilChanged().collect {
                if (isInPipMode) {
                    pipUiInitialized = false
                    updateUiForPipMode()
                }
            }
        }
    }

    override fun updateUiForPipMode() {
        Log.d(TAG, "updateUiForPipMode: pipUiInitialized=$pipUiInitialized")
        if (pipUiInitialized) {
            return
        }
        pipUiInitialized = true

        binding!!.callControls.visibility = View.GONE
        binding!!.selfVideoViewWrapper.visibility = View.GONE
        binding!!.callStates.callStateRelativeLayout.visibility = View.GONE
        binding!!.pipCallConversationNameTextView.text = uiState.conversationName

        if (callViewModel.participants.value.size == 1) {
            binding!!.pipOverlay.visibility = View.GONE
            binding!!.composeParticipantGrid.visibility = View.VISIBLE
        } else {
            binding!!.composeParticipantGrid.visibility = View.GONE

            if (localVideoTrack?.enabled() == true) {
                binding!!.pipOverlay.visibility = View.VISIBLE
                binding!!.pipSelfVideoRenderer.visibility = View.VISIBLE

                try {
                    binding!!.pipSelfVideoRenderer.init(rootEglBase!!.eglBaseContext, null)
                } catch (e: IllegalStateException) {
                    Log.d(TAG, "pipSelfVideoRenderer already initialized", e)
                }
                binding!!.pipSelfVideoRenderer.setZOrderMediaOverlay(true)
                // disabled because it causes some devices to crash
                binding!!.pipSelfVideoRenderer.setEnableHardwareScaler(false)
                binding!!.pipSelfVideoRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)

                localVideoTrack?.addSink(binding?.pipSelfVideoRenderer)
            } else {
                binding!!.pipOverlay.visibility = View.VISIBLE
                binding!!.pipSelfVideoRenderer.visibility = View.GONE
            }
        }
    }

    override fun updateUiForNormalMode() {
        Log.d(TAG, "updateUiForNormalMode")
        pipUiInitialized = false
        binding!!.pipOverlay.visibility = View.GONE
        renderOverlay(uiState.overlay)

        binding!!.callControls.visibility = View.VISIBLE
        initViews()
        binding!!.selfVideoViewWrapper.visibility = View.VISIBLE

        // returning from PIP resets the system bar appearance, so it must be re-applied
        applyDarkSystemBarStyle()
    }

    override fun suppressFitsSystemWindows() {
        binding!!.callLayout.fitsSystemWindows = false
    }

    /**
     * The call screen background is always dark, regardless of the system light/dark theme, so
     * status/navigation bar icons must always be light rather than following the system theme.
     * Must be re-applied after returning from PIP, since exiting PIP resets it to the system default.
     */
    private fun applyDarkSystemBarStyle() {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        eventBus.post(ConfigurationChangeEvent())
    }

    private fun updateScreenSharePermission(participants: List<ParticipantDto?>) {
        val ownSessionId = getOwnSessionId()
        val permissions = participants.firstOrNull { it?.sessionId == ownSessionId }?.participantPermissions ?: return
        val isAllowed = ParticipantPermissions.canPublishScreen(
            conversationUser.capabilities?.spreedCapability,
            permissions
        )

        runOnUiThread {
            signalingScreenSharePermission = isAllowed
            applyScreenSharePermission()
        }
    }

    /**
     * Must be called on the main thread.
     */
    private fun applyScreenSharePermission() {
        val isAllowed = signalingScreenSharePermission ?: uiState.canPublishScreenFromConversation
        if (isAllowed == isAllowedToShareScreen) {
            return
        }
        isAllowedToShareScreen = isAllowed
        callViewModel.setScreenSharingAllowed(isAllowed)
        if (binding == null) {
            return
        }
        initFeaturesVisibility()
        if (!isAllowed && localScreenShareController.isSharing) {
            localScreenShareController.stop()
            Snackbar.make(binding!!.root, R.string.nc_screen_sharing_not_allowed, Snackbar.LENGTH_LONG).show()
        }
    }

    fun toggleScreenSharing() {
        if (localScreenShareController.isSharing) {
            localScreenShareController.stop()
            return
        }
        if (localScreenShareController.isPending) {
            return
        }
        if (!isAllowedToShareScreen) {
            Snackbar.make(binding!!.root, R.string.nc_screen_sharing_not_allowed, Snackbar.LENGTH_LONG).show()
            return
        }
        if (!uiState.isConnectionEstablished) {
            Snackbar.make(binding!!.root, R.string.nc_screen_sharing_not_connected, Snackbar.LENGTH_LONG).show()
            return
        }
        if (!uiState.isForegroundServiceActive) {
            Snackbar.make(binding!!.root, R.string.nc_screen_sharing_permissions_missing, Snackbar.LENGTH_LONG).show()
            return
        }
        // The permission dialog moves the call to the background, which must not enter picture in picture.
        if (!localScreenShareController.requestStart()) {
            return
        }
        val mediaProjectionManager = getSystemService(MediaProjectionManager::class.java)
        try {
            screenSharingPermissionLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "Screen capture is not supported on this device", e)
            localScreenShareController.cancelPending()
            showScreenSharingError()
        }
    }

    private fun onScreenSharingPermissionResult(result: ActivityResult) {
        val permissionResultData = result.data
        if (result.resultCode != RESULT_OK || permissionResultData == null) {
            Log.d(TAG, "Screen sharing permission was not granted")
            localScreenShareController.cancelPending()
            return
        }
        localScreenShareController.onPermissionGranted(permissionResultData)
    }

    /**
     * The own signaling session, which differs from the call session with external signaling.
     */
    private fun getOwnSessionId(): String? =
        if (webSocketClient != null) webSocketClient!!.sessionId else uiState.callSession.ifEmpty { null }

    /**
     * While reconnecting the screen keeps being captured, so it is shared again once back in the call.
     */
    private fun stopOrSuspendScreenSharing(shutDownView: Boolean) {
        if (shutDownView || !uiState.isReconnecting) {
            localScreenShareController.stop()
        } else {
            localScreenShareController.suspend()
        }
    }

    /**
     * Picture in picture would be shown on top of the shared screen, so the call is just moved to the background
     * while sharing; the call notification shows that the screen is being shared.
     */
    override fun isAutomaticPipModeSuppressed(): Boolean =
        localScreenShareController.isSharing || localScreenShareController.isPending

    private fun showScreenSharingError() {
        Snackbar.make(binding!!.root, R.string.nc_screen_sharing_failed, Snackbar.LENGTH_LONG).show()
    }

    private inner class ScreenShareHost : LocalScreenShareController.Host {
        override val hasMCU: Boolean
            get() = this@CallActivity.hasMCU

        override val ownSessionId: String?
            get() = getOwnSessionId()

        override val participantSessionIds: Collection<String>
            get() = getParticipantSessionKeys()

        override val isCallActive: Boolean
            get() = uiState.isConnectionEstablished

        override val isScreenSharingAllowed: Boolean
            get() = isAllowedToShareScreen

        override fun startForegroundServiceScreenSharing(onResult: (isReady: Boolean) -> Unit) {
            val resultReceiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                    onResult(resultCode == CallForegroundService.RESULT_SCREEN_SHARING_READY)
                }
            }
            applicationContext.startService(
                Intent(applicationContext, CallForegroundService::class.java)
                    .setAction(CallForegroundService.ACTION_START_SCREEN_SHARING)
                    .putExtra(CallForegroundService.EXTRA_RESULT_RECEIVER, resultReceiver)
            )
        }

        override fun stopForegroundServiceScreenSharing() {
            applicationContext.startService(
                Intent(applicationContext, CallForegroundService::class.java)
                    .setAction(CallForegroundService.ACTION_STOP_SCREEN_SHARING)
            )
        }

        override fun createScreenCapture(permissionResultData: Intent, onStop: () -> Unit): ScreenCapture? {
            // Both are released when hanging up, which may happen in parallel from the signaling thread.
            val eglBase = rootEglBase ?: return null
            val factory = peerConnectionFactory ?: return null
            return AndroidScreenCapture(applicationContext, eglBase, factory, permissionResultData, onStop)
        }

        override fun createPeerConnection(sessionId: String, stream: MediaStream): PeerConnectionWrapper {
            val (senderKeyRing, receiverKeyRing) = keyRingsFor(hasMCU, hasMCU, sessionId)
            return PeerConnectionWrapper(
                peerConnectionFactory,
                iceServers,
                sdpConstraintsForMCUPublisher,
                sessionId,
                ownSessionId,
                stream,
                hasMCU,
                hasMCU,
                VIDEO_STREAM_TYPE_SCREEN,
                signalingMessageReceiver,
                signalingMessageSender,
                uiState.isCallEndToEndEncryptionEnabled,
                senderKeyRing,
                receiverKeyRing,
                true
            )
        }

        override fun send(message: NCSignalingMessageDto, sessionId: String) {
            messageSender?.send(message, sessionId)
        }

        override fun onStateChanged() {
            callViewModel.setLocalScreenSharing(localScreenShareController.isSharing)
            updatePipAutoEnter()
        }

        override fun onScreenSharingFailed() {
            showScreenSharingError()
        }

        override fun onEncryptionFailed() {
            failCallEncryption(R.string.nc_call_e2ee_setup_failed)
        }
    }

    companion object {
        var active = false

        const val VIDEO_STREAM_TYPE_VIDEO = "video"
        const val VIDEO_STREAM_TYPE_SCREEN = "screen"
        private val TAG = CallActivity::class.java.simpleName
        private val PERMISSIONS_CAMERA = arrayOf(
            Manifest.permission.CAMERA
        )
        private val PERMISSIONS_MICROPHONE = arrayOf(
            Manifest.permission.RECORD_AUDIO
        )
        private const val MICROPHONE_PIP_INTENT_NAME = "microphone_pip_intent"
        private const val USERS_SOURCE = "users"
        private const val MICROPHONE_PIP_INTENT_EXTRA_ACTION = "microphone_pip_action"
        private const val MICROPHONE_PIP_REQUEST_MUTE = 1
        private const val MICROPHONE_PIP_REQUEST_UNMUTE = 2

        const val OPACITY_ENABLED = 1.0f
        const val OPACITY_DISABLED = 0.7f
        const val OPACITY_INVISIBLE = 0.0f

        const val SECOND_IN_MILLIS: Long = 1000
        const val CALL_TIME_COUNTER_DELAY: Long = 1000
        const val CALL_TIME_ONE_HOUR = 3600
        const val CALL_DURATION_EMPTY = "--:--"
        const val API_RETRIES: Long = 3

        private const val SAMPLE_RATE = 8000
        private const val MICROPHONE_VALUE_THRESHOLD = 20
        private const val MICROPHONE_VALUE_SLEEP: Long = 1000

        private const val FRAME_RATE: Int = 30
        private const val WIDTH_16_TO_9_RATIO: Int = 1280
        private const val HEIGHT_16_TO_9_RATIO: Int = 720
        private const val WIDTH_4_TO_3_RATIO: Int = 640
        private const val HEIGHT_4_TO_3_RATIO: Int = 480

        private const val RATIO_4_TO_3 = "RATIO_4_TO_3"
        private const val RATIO_16_TO_9 = "RATIO_16_TO_9"
        private const val ANGLE_0 = 0
        private const val ANGLE_FULL = 360
        private const val ANGLE_PORTRAIT_RIGHT_THRESHOLD = 30
        private const val ANGLE_PORTRAIT_LEFT_THRESHOLD = 330
        private const val ANGLE_LANDSCAPE_RIGHT_THRESHOLD_MIN = 80
        private const val ANGLE_LANDSCAPE_RIGHT_THRESHOLD_MAX = 100
        private const val ANGLE_LANDSCAPE_LEFT_THRESHOLD_MIN = 260
        private const val ANGLE_LANDSCAPE_LEFT_THRESHOLD_MAX = 280

        // Longer than a Bluetooth connect plus disconnect timeout (2 x 4 s), after which the audio manager falls back
        // to another route by itself.
        private const val AUDIO_ROUTE_READY_TIMEOUT: Long = 10000
        private const val PULSE_ANIMATION_DURATION: Int = 310
        private const val SEC_10 = 10000

        internal fun isPushToTalkRelease(action: Int): Boolean =
            action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL

        private const val DELAY_ON_ERROR_STOP_THRESHOLD: Int = 16

        private const val SESSION_ID_PREFFIX_END: Int = 4
    }
}
