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
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.Log
import android.view.MotionEvent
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
import androidx.compose.ui.Modifier
import androidx.core.graphics.drawable.DrawableCompat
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
import com.nextcloud.talk.call.CallParticipantList
import com.nextcloud.talk.call.LocalStateBroadcaster
import com.nextcloud.talk.call.LocalStateBroadcasterMcu
import com.nextcloud.talk.call.LocalStateBroadcasterNoMcu
import com.nextcloud.talk.call.MessageSender
import com.nextcloud.talk.call.MessageSenderMcu
import com.nextcloud.talk.call.MessageSenderNoMcu
import com.nextcloud.talk.call.e2ee.CallEncryption
import com.nextcloud.talk.call.ReactionAnimator
import com.nextcloud.talk.call.components.CALL_VIEW_MODE_BUTTON_SIZE
import com.nextcloud.talk.call.components.CallViewMode
import com.nextcloud.talk.call.components.CallViewModeButton
import com.nextcloud.talk.call.components.ParticipantGrid
import com.nextcloud.talk.call.components.ParticipantSpeakerView
import com.nextcloud.talk.call.components.SelfVideoView
import com.nextcloud.talk.call.components.screenshare.ScreenShareComponent
import com.nextcloud.talk.chat.ChatActivity
import com.nextcloud.talk.callnotification.CallNotificationActivity
import com.nextcloud.talk.conversationlist.ConversationsListActivity
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.databinding.CallActivityBinding
import com.nextcloud.talk.events.ConfigurationChangeEvent
import com.nextcloud.talk.events.NetworkEvent
import com.nextcloud.talk.events.ProximitySensorEvent
import com.nextcloud.talk.events.WebSocketCommunicationEvent
import com.nextcloud.talk.models.ExternalSignalingServer
import com.nextcloud.talk.models.json.capabilities.CapabilitiesOverall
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
import com.nextcloud.talk.services.CallForegroundService
import com.nextcloud.talk.services.ScreenShareSignalingBridge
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
import com.nextcloud.talk.utils.taskIdCompat
import com.nextcloud.talk.utils.CapabilitiesUtil.hasSpreedFeatureCapability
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
import com.nextcloud.talk.utils.registerPermissionHandlerBroadcastReceiver
import com.nextcloud.talk.utils.singletons.ApplicationWideCurrentRoomHolder
import com.nextcloud.talk.utils.startActivityIfPresent
import com.nextcloud.talk.utils.taskInfoOrNull
import com.nextcloud.talk.viewmodels.CallRecordingViewModel
import com.nextcloud.talk.viewmodels.CallRecordingViewModel.RecordingConfirmStopState
import com.nextcloud.talk.viewmodels.CallRecordingViewModel.RecordingErrorState
import com.nextcloud.talk.viewmodels.CallRecordingViewModel.RecordingStartedState
import com.nextcloud.talk.viewmodels.CallRecordingViewModel.RecordingStartingState
import com.nextcloud.talk.webrtc.PeerConnectionWrapper.PeerConnectionObserver
import com.nextcloud.talk.webrtc.WebRtcAudioManager.AudioDevice
import com.nextcloud.talk.webrtc.WebSocketConnectionHelper
import com.nextcloud.talk.webrtc.WebSocketInstance
import io.reactivex.Observable
import io.reactivex.Observer
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cache
import org.apache.commons.lang3.StringEscapeUtils
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import org.webrtc.MediaStream
import org.webrtc.PeerConnection.IceConnectionState
import org.webrtc.RendererCommon
import java.io.IOException
import java.util.Objects
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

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
    lateinit var viewModelFactory: ViewModelProvider.Factory
    var callViewModel: CallViewModel = CallViewModel()
        internal set

    var callRecordingViewModel: CallRecordingViewModel? = null
    var raiseHandViewModel: RaiseHandViewModel? = null
    private var mReceiver: BroadcastReceiver? = null
    private var signalingDisposable: Disposable? = null
    private var nickSendingDisposable: Disposable? = null
    lateinit var conversationUser: User
    private val callControlHandler = Handler()
    private val callInfosHandler = Handler()
    private val cameraSwitchHandler = Handler()

    private val callTimeHandler = Handler(Looper.getMainLooper())

    @Volatile
    internal var callForegroundService: CallForegroundService? = null
    private var isBoundToService = false
    private var hasAttachedSession = false
    private var pendingNewIntent: Intent? = null
    private var pendingRestartIntent: Intent? = null
    private var recordingConsentDialog: AlertDialog? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val boundService = (service as? CallForegroundService.LocalBinder)?.getService() ?: return
            if (isFinishing || isDestroyed) {
                boundService.endUnattachedCall(intent.getStringExtra(KEY_ROOM_TOKEN))
                unbindFromCallForegroundService()
                return
            }
            callForegroundService = boundService
            attachToService(boundService)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            callForegroundService = null
            isBoundToService = false
        }
    }

    private var pulseAnimation: PulseAnimation? = null
    private val internalSignalingMessageReceiver = InternalSignalingMessageReceiver()
    private var signalingMessageReceiver: SignalingMessageReceiver? = null
    private val internalSignalingMessageSender = InternalSignalingMessageSender()
    private var signalingMessageSender: SignalingMessageSender? = null
    private var messageSender: MessageSender? = null
    private var localStateBroadcaster: LocalStateBroadcaster? = null
    private val offerAnswerNickProviders: MutableMap<String?, OfferAnswerNickProvider?> = HashMap()
    private val callParticipantMessageListeners: MutableMap<String?, CallParticipantMessageListener> = HashMap()
    private val selfPeerConnectionObserver: PeerConnectionObserver = CallActivitySelfPeerConnectionObserver()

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
    private val offerMessageListener = OfferMessageListener { sessionId, roomType, _, _ ->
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

    private var binding: CallActivityBinding? = null
    private var audioOutputDialog: AudioOutputDialog? = null
    private var moreCallActionsDialog: MoreCallActionsDialog? = null
    private var elapsedSeconds: Long = 0

    private val screenSharingPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result: ActivityResult ->
        callForegroundService?.onScreenSharingPermissionResult(result.resultCode == RESULT_OK, result.data)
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
                    callForegroundService?.audioManager?.startBluetoothManager()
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

        if (!callViewModel.isConnectionEstablished) {
            prepareCall()
        }
    }
    private var reactionAnimator: ReactionAnimator? = null
    private var othersInCall = false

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

        hideNavigationIfNoPipAvailable()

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

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    private fun attachToService(service: CallForegroundService) {
        val extras = intent.extras
        if (extras == null) {
            service.endUnattachedCall(intent.getStringExtra(KEY_ROOM_TOKEN))
            unbindFromCallForegroundService()
            finish()
            return
        }

        service.screenShareSignalingHost = object : ScreenShareSignalingBridge {
            override val hasMCU: Boolean
                get() = this@CallActivity.hasMCU
            override val ownSessionId: String?
                get() = getOwnSessionId()
            override val participantSessionIds: Collection<String>
                get() = getParticipantSessionKeys()
            override val signalingMessageReceiver: SignalingMessageReceiver?
                get() = this@CallActivity.signalingMessageReceiver
            override val signalingMessageSender: SignalingMessageSender?
                get() = this@CallActivity.signalingMessageSender
            override val callEncryption: CallEncryption?
                get() = callEncryption()

            override fun send(message: NCSignalingMessageDto, sessionId: String) {
                messageSender?.send(message, sessionId)
            }

            override fun onEncryptionFailed() {
                failCallEncryption(R.string.nc_call_e2ee_setup_failed)
            }
        }

        callViewModel = service.callViewModel
        if (!callViewModel.hasViewMode) {
            lifecycleScope.launch {
                val viewMode = withContext(Dispatchers.IO) {
                    CallViewMode.fromPreferenceValue(appPreferences.callViewMode)
                }
                callViewModel.restoreViewMode(viewMode)
            }
        }

        service.attachSession(extras, conversationUser)
        hasAttachedSession = true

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

        lifecycleScope.launch {
            launch { callViewModel.uiEffects.collect { handleUiEffect(it) } }
            launch {
                callViewModel.conversationName.collect { name ->
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    binding?.callConversationNameTextView?.text = name
                    binding?.pipCallConversationNameTextView?.text = name
                }
            }
            launch {
                callViewModel.audio.map { it.deviceForUi }.distinctUntilChanged().collect { device ->
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    if (device != AudioDevice.NONE) {
                        updateAudioOutputButton(device)
                    }
                }
            }
            launch {
                callViewModel.audio.collect {
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    audioOutputDialog?.takeIf { it.isShowing }?.updateOutputDeviceList()
                }
            }
            launch {
                combine(callViewModel.microphoneOn, callViewModel.isPushToTalkActive) { mic, ptt -> mic || ptt }
                    .distinctUntilChanged()
                    .collect { micActive ->
                        if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                        binding?.microphoneButton?.setImageResource(
                            if (micActive) R.drawable.ic_mic_white_24px else R.drawable.ic_mic_off_white_24px
                        )
                        binding?.microphoneButton?.alpha = if (micActive) OPACITY_ENABLED else OPACITY_DISABLED
                    }
            }
            launch {
                callViewModel.microphoneOn.collect { micOn ->
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    if (micOn) {
                        updatePictureInPictureActions(
                            R.drawable.ic_mic_white_24px,
                            resources.getString(R.string.nc_pip_microphone_mute),
                            MICROPHONE_PIP_REQUEST_MUTE
                        )
                    } else {
                        updatePictureInPictureActions(
                            R.drawable.ic_mic_off_white_24px,
                            resources.getString(R.string.nc_pip_microphone_unmute),
                            MICROPHONE_PIP_REQUEST_UNMUTE
                        )
                    }
                }
            }
            launch {
                callViewModel.isPushToTalkActive.collect { active ->
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    if (active) pulseAnimation?.start() else pulseAnimation?.stop()
                }
            }
            launch {
                callViewModel.hasCamera.collect { hasCam ->
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    binding?.cameraButton?.visibility =
                        if (callViewModel.isVoiceOnlyCall || !hasCam) View.GONE else View.VISIBLE
                }
            }
            launch {
                combine(callViewModel.videoOn, callViewModel.isLocalVideoEnabled) { video, localEnabled ->
                    video to localEnabled
                }.collect { (videoOn, isLocalVideoEnabled) ->
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    binding?.cameraButton?.setImageResource(
                        if (videoOn) R.drawable.ic_videocam_white_24px else R.drawable.ic_videocam_off_white_24px
                    )
                    binding?.cameraButton?.alpha = if (isLocalVideoEnabled) OPACITY_ENABLED else OPACITY_DISABLED
                }
            }
            launch {
                combine(callViewModel.isLocalVideoEnabled, callViewModel.isWebRtcReady) { enabled, ready ->
                    enabled to (isInPipMode && ready)
                }.distinctUntilChanged().collect { (isLocalVideoEnabled, _) ->
                    val currentBinding = binding ?: return@collect
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    if (callViewModel.isVoiceOnlyCall) {
                        currentBinding.selfVideoViewWrapper.visibility = View.GONE
                    } else if (isLocalVideoEnabled) {
                        if (isInPipMode) {
                            pipUiInitialized = false
                            updateUiForPipMode()
                        } else if (callViewModel.activeScreenShareSession.value == null) {
                            currentBinding.selfVideoViewWrapper.visibility = View.VISIBLE
                            currentBinding.pipSelfVideoRenderer.visibility = View.VISIBLE
                        }
                    } else {
                        currentBinding.selfVideoViewWrapper.visibility = View.INVISIBLE
                        currentBinding.pipSelfVideoRenderer.visibility = View.INVISIBLE
                        callForegroundService?.localVideoTrack?.removeSink(currentBinding.pipSelfVideoRenderer)
                        currentBinding.pipSelfVideoRenderer.clearImage()
                        currentBinding.pipSelfVideoRenderer.release()
                    }
                }
            }
            launch {
                combine(callViewModel.isLocalScreenSharing, callViewModel.isScreenSharingPending) { sharing, pending ->
                    sharing to pending
                }.collect { (isSharing, _) ->
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    binding?.callScreenSharingIndicator?.visibility = if (isSharing) View.VISIBLE else View.GONE
                    updatePipAutoEnter()
                }
            }
            launch {
                combine(callViewModel.isScreenSharingAllowed, callViewModel.currentConversation) { _, _ ->
                    callViewModel.showMoreCallActions
                }.distinctUntilChanged().collect { show ->
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    binding?.moreCallActions?.visibility = if (show) View.VISIBLE else View.GONE
                }
            }
            launch {
                callViewModel.status.collect { status ->
                    if (status == null || isDestroyed) return@collect
                    if (!isInPipMode || status == CallStatus.LEAVING) {
                        renderOverlay(callViewModel.overlay)
                    }
                }
            }
            launch {
                callViewModel.showRecordingConsentDialog.collect { show ->
                    if (!callViewModel.isSessionAttached || isDestroyed) return@collect
                    if (!show) {
                        recordingConsentDialog?.dismiss()
                        recordingConsentDialog = null
                    } else if (recordingConsentDialog?.isShowing != true && !isFinishing) {
                        val dialogBuilder = MaterialAlertDialogBuilder(this@CallActivity)
                            .setTitle(R.string.recording_consent_title)
                            .setMessage(R.string.recording_consent_description)
                            .setCancelable(false)
                            .setPositiveButton(R.string.nc_yes) { _, _ ->
                                callForegroundService?.onRecordingConsentDecision(true)
                            }
                            .setNegativeButton(R.string.nc_no) { _, _ ->
                                callForegroundService?.onRecordingConsentDecision(false)
                            }
                        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this@CallActivity, dialogBuilder)
                        val dialog = dialogBuilder.show()
                        viewThemeUtils.platform.colorTextButtons(
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
                            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                        )
                        recordingConsentDialog = dialog
                    }
                }
            }
        }

        binding!!.screenShareFullscreenView.setContent {
            MaterialTheme {
                val isWebRtcReady by callViewModel.isWebRtcReady.collectAsState()
                val screenShareParticipantUiState by callViewModel.activeScreenShareSession.collectAsState()
                val eglBase = if (isWebRtcReady) service.rootEglBase else null
                if (screenShareParticipantUiState != null && eglBase != null) {
                    binding!!.selfVideoViewWrapper.visibility = View.GONE
                    ScreenShareComponent(
                        participantUiState = screenShareParticipantUiState!!,
                        eglBase = eglBase,
                        onCloseIconClick = {
                            callViewModel.setActiveScreenShareSession(null)
                            initViews()
                        }
                    )
                }
            }
        }

        binding!!.composeParticipantGrid.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalImageAuthHeader provides conversationUser.getCredentials()) {
                    val isWebRtcReady by callViewModel.isWebRtcReady.collectAsState()
                    val screenShareParticipantUiState by callViewModel.activeScreenShareSession.collectAsState()
                    val participantUiStates by callViewModel.participants.collectAsState(initial = emptyList())
                    val speakers by callViewModel.speakers.collectAsState()
                    val viewMode by callViewModel.viewMode.collectAsState()
                    val speakerViewOrder by callViewModel.speakerViewOrder.collectAsState()
                    val eglBase = if (isWebRtcReady) service.rootEglBase else null

                    if (screenShareParticipantUiState == null && eglBase != null) {
                        if (viewMode.isSpeakerView) {
                            ParticipantSpeakerView(
                                eglBase = eglBase,
                                participantUiStates = participantUiStates,
                                speakerViewOrder = speakerViewOrder,
                                isParticipantBarVisible = viewMode == CallViewMode.SPEAKER_WITH_PARTICIPANT_BAR,
                                isVoiceOnlyCall = callViewModel.isVoiceOnlyCall,
                                onVisibleSessionKeysChanged = callViewModel::setVisibleSessionKeys,
                                onScreenShareIconClick = { callViewModel.setActiveScreenShareSession(it) }
                            )
                        } else {
                            ParticipantGrid(
                                participantUiStates = participantUiStates,
                                eglBase = eglBase,
                                isVoiceOnlyCall = callViewModel.isVoiceOnlyCall,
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

        if (!callViewModel.isVoiceOnlyCall) {
            binding!!.selfVideoComposeView.setContent {
                val isWebRtcReady by callViewModel.isWebRtcReady.collectAsState()
                val isFrontCamera by callViewModel.isFrontCamera.collectAsState()
                val isLocalVideoEnabled by callViewModel.isLocalVideoEnabled.collectAsState()
                val canSwitchCamera by callViewModel.canSwitchCamera.collectAsState()
                val eglBase = if (isWebRtcReady) service.rootEglBase else null
                if (eglBase != null) {
                    SelfVideoView(
                        eglBase = eglBase.eglBaseContext,
                        videoTrack = service.localVideoTrack,
                        isFrontCamera = isFrontCamera,
                        isVideoEnabled = isLocalVideoEnabled,
                        onSwitchCamera = if (canSwitchCamera) {
                            { onSwitched -> service.switchCamera(onSwitched) }
                        } else {
                            null
                        }
                    )
                }
            }
        }

        observeParticipantCountForPip()
        initRaiseHandViewModel()
        initCallRecordingViewModel(callViewModel.recordingState)
        binding!!.callScreenSharingIndicator.setOnClickListener { showStopScreenSharingDialog() }
        initClickListeners()
        checkInitialDevicePermissions()

        pendingNewIntent?.let { queuedIntent ->
            pendingNewIntent = null
            onNewIntent(queuedIntent)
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
            is CallUiEffect.ShowErrorSnackbar ->
                binding?.root?.let { Snackbar.make(it, effect.messageRes, Snackbar.LENGTH_LONG).show() }

            is CallUiEffect.OpenConversationListAndFinish -> {
                openConversationListInPrimaryTask(effect.userId)
                unbindFromCallForegroundService()
                finishAndRemoveTask()
            }

            is CallUiEffect.SwitchToBreakoutChatAndFinish -> {
                val bundle = Bundle().apply {
                    putBoolean(KEY_SWITCH_TO_ROOM, true)
                    putBoolean(KEY_START_CALL_AFTER_ROOM_SWITCH, true)
                    putBoolean(KEY_CALL_VOICE_ONLY, effect.isVoiceOnly)
                }
                startActivity(
                    ChatActivity.createIntent(context, effect.userId, effect.roomToken, bundle)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
                unbindFromCallForegroundService()
                finish()
            }

            is CallUiEffect.FinishAndRemoveTask -> {
                effect.pendingCallIntent?.let { pendingRestartIntent = it }
                unbindFromCallForegroundService()
                finishAndRemoveTask()
            }
        }
    }

    private fun unbindFromCallForegroundService() {
        callForegroundService?.screenShareSignalingHost = null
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
        if (callViewModel.isLeaving) {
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
        if (callViewModel.isCallEndToEndEncryptionEnabled) webSocketClient?.callEncryption else null

    // Encrypted calls only work through the MCU, which is the only place with a key exchange
    private fun ensureMcuForCallEncryption(): Boolean {
        if (callViewModel.isCallEndToEndEncryptionEnabled && !hasMCU) {
            failCallEncryption(R.string.nc_call_e2ee_requires_hpb)
            return false
        }
        return true
    }

    // The key exchange is created when the room is joined, so it has to exist before publishing
    private fun ensureCallEncryption(): Boolean {
        if (callViewModel.isCallEndToEndEncryptionEnabled && callEncryption() == null) {
            failCallEncryption(R.string.nc_call_e2ee_setup_failed)
            return false
        }
        return true
    }

    private fun createMessageSender(): MessageSender {
        val wrappers = callForegroundService?.peerConnectionWrappers.orEmpty()
        return if (hasMCU) {
            MessageSenderMcu(
                signalingMessageSender,
                getParticipantSessionKeys(),
                wrappers,
                webSocketClient!!.sessionId
            )
        } else {
            MessageSenderNoMcu(
                signalingMessageSender,
                getParticipantSessionKeys(),
                wrappers
            )
        }
    }

    private fun initCallRecordingViewModel(recordingState: Int) {
        callRecordingViewModel = ViewModelProvider(this, viewModelFactory).get(
            CallRecordingViewModel::class.java
        )
        callRecordingViewModel!!.setData(conversationUser, callViewModel.roomToken)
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
                if (callViewModel.isAllowedToStartOrStopRecording) {
                    binding!!.callRecordingIndicator.setImageResource(R.drawable.record_starting)
                    binding!!.callRecordingIndicator.visibility = View.VISIBLE
                } else {
                    binding!!.callRecordingIndicator.visibility = View.GONE
                }
            } else if (viewState is RecordingConfirmStopState) {
                if (callViewModel.isAllowedToStartOrStopRecording) {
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
                if (callViewModel.isAllowedToStartOrStopRecording) {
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

    private fun showStopScreenSharingDialog() {
        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.nc_stop_screen_sharing)
            .setMessage(R.string.nc_stop_screen_sharing_confirm_message)
            .setPositiveButton(R.string.nc_stop_screen_sharing) { _: DialogInterface?, _: Int ->
                callForegroundService?.stopScreenSharing()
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
        raiseHandViewModel!!.setData(conversationUser, callViewModel.roomToken, callViewModel.isBreakoutRoom)
        raiseHandViewModel!!.viewState.observe(this) { viewState: RaiseHandViewModel.ViewState? ->
            var raised = false
            if (viewState is RaisedHandState) {
                binding!!.lowerHandButton.visibility = View.VISIBLE
                raised = true
            } else if (viewState is LoweredHandState) {
                binding!!.lowerHandButton.visibility = View.GONE
                raised = false
            }
            if (callViewModel.isConnectionEstablished) {
                callForegroundService?.peerConnectionWrappers?.forEach { it.raiseHand(raised) }
            }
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
        if (callViewModel.isConnectionEstablished) {
            callForegroundService?.peerConnectionWrappers?.forEach { it.sendReaction(emoji) }
        }
    }

    override fun onStart() {
        super.onStart()
        active = true
        updateExcludeFromRecents(true)
        if (callViewModel.isSessionAttached) {
            binding?.moreCallActions?.visibility = if (callViewModel.showMoreCallActions) View.VISIBLE else View.GONE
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
            "CallActivity.onStop: isInPipMode=$isInPipMode currentCallStatus=${callViewModel.status.value}" +
                " isFinishing=$isFinishing isChangingConfigurations=$isChangingConfigurations"
        )
        active = false
        updateExcludeFromRecents(false)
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

        callViewModel.hangupPopupTextRes?.let { popupTextRes ->
            binding!!.hangupButton.setOnLongClickListener {
                binding!!.endCallPopupMenu.visibility = View.VISIBLE
                binding!!.endCallPopupMenu.setText(popupTextRes)
                true
            }
        }
        binding!!.hangupButton.setOnClickListener {
            callForegroundService?.hangup(
                shutDownView = true,
                endCallForAll = callViewModel.resolveEndCallForAll(HangupTrigger.PRIMARY_BUTTON)
            )
        }
        binding!!.endCallPopupMenu.setOnClickListener {
            callForegroundService?.hangup(
                shutDownView = true,
                endCallForAll = callViewModel.resolveEndCallForAll(HangupTrigger.SECONDARY_POPUP)
            )
            binding!!.endCallPopupMenu.visibility = View.GONE
        }
        binding!!.lowerHandButton.setOnClickListener { raiseHandViewModel!!.lowerHand() }
        binding!!.pictureInPictureButton.setOnClickListener { enterPipMode() }

        if (callViewModel.canPublishAudioStream) {
            binding!!.microphoneButton.setOnClickListener { onMicrophoneClick() }
            binding!!.microphoneButton.setOnLongClickListener {
                if (!callViewModel.microphoneOn.value) {
                    if (permissionUtil!!.isMicrophonePermissionGranted()) {
                        callControlHandler.removeCallbacksAndMessages(null)
                        callInfosHandler.removeCallbacksAndMessages(null)
                        cameraSwitchHandler.removeCallbacksAndMessages(null)
                        binding!!.callControls.visibility = View.VISIBLE
                        callForegroundService?.startPushToTalk()
                    } else {
                        onMicrophoneClick()
                    }
                } else {
                    onMicrophoneClick()
                }
                true
            }
        } else {
            binding!!.microphoneButton.setOnClickListener {
                Snackbar.make(binding!!.root, R.string.nc_not_allowed_to_activate_audio, Snackbar.LENGTH_SHORT).show()
            }
        }

        if (callViewModel.canPublishVideoStream) {
            binding!!.cameraButton.setOnClickListener { onCameraClick() }
        } else {
            binding!!.cameraButton.setOnClickListener {
                Snackbar.make(binding!!.root, R.string.nc_not_allowed_to_activate_video, Snackbar.LENGTH_SHORT).show()
            }
        }

        binding!!.callStates.callStateRelativeLayout.setOnClickListener {
            if (callViewModel.status.value == CallStatus.CALLING_TIMEOUT) {
                callForegroundService?.transitionCallStatus(CallStatus.RECONNECTING)
                callForegroundService?.hangup(shutDownView = false, endCallForAll = false)
            }
        }
        binding!!.callRecordingIndicator.setOnClickListener {
            if (callViewModel.isAllowedToStartOrStopRecording) {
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

    fun setAudioOutputChannel(selectedAudioDevice: AudioDevice?): Boolean {
        val device = selectedAudioDevice ?: return false
        return callForegroundService?.selectAudioOutputChannel(device) == true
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

        if (callViewModel.isVoiceOnlyCall) {
            binding!!.cameraButton.visibility = View.GONE
            binding!!.selfVideoViewWrapper.visibility = View.GONE
        } else {
            binding!!.cameraButton.visibility = if (callViewModel.hasCamera.value) View.VISIBLE else View.GONE
            binding!!.selfVideoViewWrapper.visibility =
                if (callViewModel.isLocalVideoEnabled.value) View.VISIBLE else View.INVISIBLE
            if (!isInPipMode) {
                callForegroundService?.localVideoTrack?.removeSink(binding?.pipSelfVideoRenderer)
                binding!!.pipSelfVideoRenderer.clearImage()
                binding!!.pipSelfVideoRenderer.release()
            }
        }
        initPipMode()
        binding!!.composeParticipantGrid.z = 0f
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

        if (!callViewModel.isVoiceOnlyCall) {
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
                callForegroundService?.audioManager?.startBluetoothManager()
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
        } else if (!callViewModel.isConnectionEstablished) {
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
        val hasMicPermission = permissionUtil!!.isMicrophonePermissionGranted()
        val hasCameraPermission = permissionUtil!!.isCameraPermissionGranted()
        callForegroundService?.startWebRtcEngine(
            hasMicPermission = hasMicPermission,
            autoEnableMic = hasMicPermission,
            autoEnableCam = hasCameraPermission
        )
        initViews()
        callForegroundService?.checkRecordingConsentAndInitiate()

        if (hasMicPermission) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !permissionUtil!!.isPostNotificationsPermissionGranted()
            ) {
                // the call works without the persistent notification, but returning to it is harder
                Log.w(TAG, "Notification permission not granted - no persistent notification will be shown")
                Snackbar.make(
                    binding!!.root,
                    resources.getString(R.string.nc_notification_permission_hint),
                    SEC_10
                ).setAnchorView(binding!!.callControls).show()
            } else {
                callForegroundService?.promoteToForeground(intent.extras)
            }
        } else {
            Log.w(TAG, "DEBUG: Microphone permission not granted - skipping foreground service start")
        }
        callForegroundService?.startCallAudio()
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
                if (!callViewModel.isConnectionEstablished) {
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

    fun onMicrophoneClick() {
        if (!callViewModel.canPublishAudioStream) {
            callForegroundService?.setMicrophoneOn(false)
            return
        }
        if (permissionUtil!!.isMicrophonePermissionGranted()) {
            callForegroundService?.toggleMicrophone()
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
        if (!callViewModel.canPublishVideoStream) {
            callForegroundService?.setCameraOn(false)
            return
        }
        if (permissionUtil!!.isCameraPermissionGranted()) {
            callForegroundService?.toggleCamera()
        } else if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            showRationaleDialog(
                Manifest.permission.CAMERA,
                resources.getString(R.string.nc_camera_permission_hint)
            )
        } else {
            requestPermissionLauncher.launch(PERMISSIONS_CAMERA)
        }
    }

    fun clickRaiseOrLowerHandButton() {
        raiseHandViewModel!!.clickHandButton()
    }

    public override fun onDestroy() {
        Log.d(TAG, "onDestroy: currentCallStatus=${callViewModel.status.value}")

        recordingConsentDialog?.dismiss()
        recordingConsentDialog = null

        if (hasAttachedSession) {
            if (signalingMessageReceiver != null) {
                signalingMessageReceiver!!.removeListener(localParticipantMessageListener)
                signalingMessageReceiver!!.removeListener(offerMessageListener)
            }
            if (callViewModel.isSessionAttached && !callViewModel.isLeaving) {
                teardownCallEngine(shutDownView = true)
                callForegroundService?.hangup(shutDownView = true, endCallForAll = false)
            }
            unbindFromCallForegroundService()

            pendingRestartIntent?.let {
                Log.d(TAG, "onDestroy: starting CallActivity for pending call intent")
                startActivity(it)
            }
        } else {
            val roomToken = intent.getStringExtra(KEY_ROOM_TOKEN)
            val boundService = callForegroundService
            unbindFromCallForegroundService()
            // The screen that started the call marked it as dialing, which hangup() would reset. Without resetting
            // it here, chats would keep treating the app as being in a call.
            ApplicationWideCurrentRoomHolder.getInstance().isDialing = false
            if (boundService != null) {
                boundService.endUnattachedCall(roomToken)
            } else if (!roomToken.isNullOrBlank()) {
                try {
                    applicationContext.startService(
                        Intent(applicationContext, CallForegroundService::class.java)
                            .setAction(CallForegroundService.ACTION_END_UNATTACHED_CALL)
                            .putExtra(KEY_ROOM_TOKEN, roomToken)
                    )
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "Unable to start CallForegroundService to end unattached Telecom call", e)
                }
            }
        }

        super.onDestroy()
    }

    private fun fetchSignalingSettings() {
        Log.d(TAG, "fetchSignalingSettings")
        val apiVersion = ApiUtils.getSignalingApiVersion(conversationUser, intArrayOf(ApiUtils.API_V3, 2, 1))
        ncApi!!.getSignalingSettings(
            callViewModel.credentials,
            ApiUtils.getUrlForSignalingSettings(apiVersion, callViewModel.baseUrl, callViewModel.roomToken)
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

                        callForegroundService?.addIceServers(signalingSettingsOverall, apiVersion)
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

    private fun checkCapabilities() {
        ncApi!!.getCapabilities(callViewModel.credentials, ApiUtils.getUrlForCapabilities(callViewModel.baseUrl))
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
                    } else if (callViewModel.isCallEndToEndEncryptionEnabled) {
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
                            callForegroundService?.peerConnectionWrappers.orEmpty()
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
        callViewModel.joinRoomInitiated = true
        callViewModel.callSession = sessionId
        val apiVersion = ApiUtils.getConversationApiVersion(conversationUser, intArrayOf(ApiUtils.API_V4, 1))
        Log.d(TAG, "joinRoomAndCall")
        Log.d(TAG, "   baseUrl= ${callViewModel.baseUrl}")
        Log.d(TAG, "   roomToken= ${callViewModel.roomToken}")
        Log.d(TAG, "   callSession= $sessionId")
        val url = ApiUtils.getUrlForParticipantsActive(apiVersion, callViewModel.baseUrl, callViewModel.roomToken)
        Log.d(TAG, "   url= $url")

        // if session is empty, e.g. we when we got here by notification, we need to join the room to get a session
        if (sessionId.isEmpty()) {
            ncApi!!.joinRoom(callViewModel.credentials, url, callViewModel.conversationPassword)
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
                callViewModel.roomToken,
                callViewModel.callSession.ifEmpty { null },
                externalSignalingServer!!.federation
            )
        } else {
            performCall()
        }
    }

    private fun performCall() {
        fun getRoomAndContinue() {
            val getRoomApiVersion = ApiUtils.getConversationApiVersion(
                conversationUser,
                intArrayOf(ApiUtils.API_V4, 1)
            )
            ncApi!!.getRoom(
                callViewModel.credentials,
                ApiUtils.getUrlForRoom(getRoomApiVersion, callViewModel.baseUrl, callViewModel.roomToken)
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

                        if (!callViewModel.isLeaving) {
                            if (callViewModel.status.value !== CallStatus.IN_CONVERSATION) {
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
        if (callViewModel.canPublishAudioStream) {
            inCallFlag += ParticipantDto.InCallFlags.WITH_AUDIO
        }
        if (!callViewModel.isVoiceOnlyCall && callViewModel.canPublishVideoStream) {
            inCallFlag += ParticipantDto.InCallFlags.WITH_VIDEO
        }
        callParticipantList = CallParticipantList(signalingMessageReceiver)
        callParticipantList!!.addObserver(callParticipantListObserver)
        signalingMessageReceiver!!.removeListener(screenSharePermissionListener)
        signalingMessageReceiver!!.addListener(screenSharePermissionListener)

        callForegroundService?.localCallParticipantModel?.let { localModel ->
            localStateBroadcaster = if (hasMCU) {
                LocalStateBroadcasterMcu(localModel, messageSender)
            } else {
                LocalStateBroadcasterNoMcu(
                    localModel,
                    messageSender as MessageSenderNoMcu
                )
            }
        }

        val apiVersion = ApiUtils.getCallApiVersion(conversationUser, intArrayOf(ApiUtils.API_V4, 1))
        ncApi!!.joinCall(
            callViewModel.credentials,
            ApiUtils.getUrlForCall(apiVersion, callViewModel.baseUrl, callViewModel.roomToken),
            inCallFlag,
            callViewModel.isCallWithoutNotification,
            callViewModel.recordingConsentGiven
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

        ncApi!!.pullSignalingMessages(
            callViewModel.credentials,
            ApiUtils.getUrlForSignaling(signalingApiVersion, callViewModel.baseUrl, callViewModel.roomToken)
        )
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .repeatWhen { observable: Observable<Any?>? -> observable }
            .takeWhile { callViewModel.isConnectionEstablished }
            .doOnNext { delayOnError.set(0) }
            .retryWhen { errors: Observable<Throwable?> ->
                errors.flatMap { error: Throwable? ->
                    if (!callViewModel.isConnectionEstablished) {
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
                callViewModel.credentials.isEmpty()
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
            if (webSocketClient!!.isConnected && callViewModel.status.value === CallStatus.PUBLISHER_FAILED) {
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
        if (callViewModel.isConnectionEstablished) {
            Log.d(TAG, "connection already established")
            return
        }
        fetchSignalingSettings()
    }

    @Suppress("Detekt.NestedBlockDepth")
    @Subscribe(threadMode = ThreadMode.BACKGROUND)
    fun onMessageEvent(webSocketCommunicationEvent: WebSocketCommunicationEvent) {
        if (callViewModel.isLeaving) {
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
                        if (callViewModel.status.value === CallStatus.RECONNECTING) {
                            callForegroundService?.hangup(shutDownView = false, endCallForAll = false)
                        } else {
                            callForegroundService?.transitionCallStatus(CallStatus.RECONNECTING)
                            runOnUiThread { initiateCall() }
                        }
                    }
                }

                "roomJoined" -> {
                    Log.d(
                        TAG,
                        "onMessageEvent 'roomJoined' joinRoomInitiated=${callViewModel.joinRoomInitiated}" +
                            " currentCallStatus=${callViewModel.status.value}"
                    )
                    if (!callViewModel.joinRoomInitiated) {
                        Log.d(TAG, "Ignoring stale roomJoined event (joinRoomAndCall not yet called)")
                        return
                    }
                    startSendingNick()
                    if (webSocketCommunicationEvent.hashMap["roomToken"] == callViewModel.roomToken) {
                        if (callViewModel.status.value === CallStatus.IN_CONVERSATION) {
                            Log.d(
                                TAG,
                                "Already in conversation, skipping performCall()" +
                                    " (ChatActivity resume triggered spurious roomJoined)"
                            )
                        } else {
                            callViewModel.roomJoinRefreshes = 0
                            performCall()
                        }
                    }
                }

                "roomJoinFailed" -> {
                    Log.d(TAG, "onMessageEvent 'roomJoinFailed'")
                    if (callForegroundService?.onRoomJoinFailed() == true) {
                        joinRoomAndCall()
                    } else if (callViewModel.status.value !== CallStatus.IN_CONVERSATION) {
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
        if (!callViewModel.isConnectingOrEstablished) {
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
        callTimeHandler.removeCallbacksAndMessages(null)
        dispose(null)
        dispose(nickSendingDisposable)
        nickSendingDisposable = null

        val ownSessionId = webSocketClient?.sessionId
        callForegroundService?.peerConnectionWrappers?.forEach { wrapper ->
            if (ownSessionId != null && wrapper.sessionId == ownSessionId) {
                wrapper.removeObserver(selfPeerConnectionObserver)
            }
        }

        val callParticipantIdsToEnd = callViewModel.participants.value.mapNotNull { it.sessionKey }
        for (sessionId in callParticipantIdsToEnd) {
            callViewModel.getParticipant(sessionId)?.setPeerConnection(null)
            callViewModel.getParticipant(sessionId)?.setScreenPeerConnection(null)
            removeCallParticipant(sessionId)
        }

        localStateBroadcaster?.destroy()
        localStateBroadcaster = null
        callParticipantList?.removeObserver(callParticipantListObserver)
        callParticipantList?.destroy()
        callParticipantList = null
        signalingMessageReceiver?.removeListener(screenSharePermissionListener)

        if (shutDownView) {
            callForegroundService?.localVideoTrack?.removeSink(binding?.pipSelfVideoRenderer)
            binding?.pipSelfVideoRenderer?.clearImage()
            binding?.pipSelfVideoRenderer?.release()
            binding?.selfVideoComposeView?.disposeComposition()
            binding?.composeParticipantGrid?.disposeComposition()
            binding?.screenShareFullscreenView?.disposeComposition()
            if (callViewModel.credentials.isEmpty() && hasExternalSignalingServer) {
                WebSocketConnectionHelper.deleteExternalSignalingInstanceForUserEntity(-1)
            }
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
        var currentSessionId = callViewModel.callSession.ifEmpty { null }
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
            !callViewModel.isLeaving &&
            ApplicationWideCurrentRoomHolder.getInstance().isInCall
        ) {
            Log.d(TAG, "Most probably a moderator ended the call for all.")
            callForegroundService?.hangup(shutDownView = true, endCallForAll = false)
            return
        }

        if (!isSelfInCall) {
            Log.d(TAG, "Self not in call, disconnecting from all other sessions")
            if (callViewModel.isReconnecting) {
                callForegroundService?.localScreenShareController?.suspend()
            } else {
                callForegroundService?.stopScreenSharing()
            }
            removeSessions(participantsInCall)
            return
        }
        if (callViewModel.isLeaving || (hasMCU && !ensureCallEncryption())) {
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
        if (othersJoined && callViewModel.status.value !== CallStatus.IN_CONVERSATION) {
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
        callForegroundService?.localScreenShareController?.ensurePublisher()
    }

    private fun removeSessions(sessions: Collection<ParticipantDto>) {
        for ((_, _, _, _, _, _, _, _, _, _, session) in sessions) {
            Log.d(TAG, "   session that will be removed is: $session")
            endPeerConnection(session, "video")
            endPeerConnection(session, "screen")
            callForegroundService?.localScreenShareController?.onParticipantLeft(session)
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
            if (callViewModel.isLeaving) {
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
                !callViewModel.isVoiceOnlyCall &&
                participant.inCall and ParticipantDto.InCallFlags.WITH_VIDEO.toLong() > 0
        }

    private fun getOrCreatePeerConnectionWrapperForSessionIdAndType(
        sessionId: String?,
        type: String,
        publisher: Boolean
    ) {
        val service = callForegroundService ?: return
        var encryptionFailed = false
        val wrapper = service.getOrCreatePeerConnectionWrapper(
            sessionId = sessionId,
            type = type,
            publisher = publisher,
            hasMCU = hasMCU,
            ownSessionId = getOwnSessionId(),
            signalingMessageReceiver = signalingMessageReceiver,
            signalingMessageSender = signalingMessageSender,
            callEncryption = callEncryption(),
            onEncryptionFailed = {
                encryptionFailed = true
                failCallEncryption(R.string.nc_call_e2ee_setup_failed)
            },
            onCreated = { created ->
                if (!publisher) {
                    if (!callViewModel.doesParticipantExist(sessionId)) {
                        addCallParticipant(sessionId)
                    }
                    if ("screen" == type) {
                        callViewModel.getParticipant(sessionId)?.setScreenPeerConnection(created)
                    } else {
                        callViewModel.getParticipant(sessionId)?.setPeerConnection(created)
                    }
                } else {
                    created.addObserver(selfPeerConnectionObserver)
                    startSendingNick()
                }
            }
        )
        if (wrapper == null && !encryptionFailed && !callViewModel.isLeaving) {
            logger.e(TAG, "peerConnectionFactory was null in getOrCreatePeerConnectionWrapperForSessionIdAndType")
            runOnUiThread {
                binding?.root?.let {
                    Snackbar.make(it, context.resources.getString(R.string.nc_common_error_sorry), Snackbar.LENGTH_LONG)
                        .show()
                }
            }
            service.hangup(shutDownView = true, endCallForAll = false)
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

        callViewModel.addParticipant(
            callViewModel.baseUrl,
            callViewModel.roomToken,
            sessionId!!,
            signalingMessageReceiver!!
        )

        // Pass the live StateFlow so LocalStateBroadcasterNoMcu can observe ICE state changes
        // and send the local state exactly when the data channel becomes ready.
        localStateBroadcaster?.handleCallParticipantAdded(callViewModel.getParticipant(sessionId)!!.uiState)

        callForegroundService?.localScreenShareController?.onParticipantJoined(sessionId)

        initPipMode()
    }

    private fun endPeerConnection(sessionId: String?, type: String) {
        val peerConnectionWrapper = callForegroundService?.getPeerConnectionWrapper(sessionId, type) ?: return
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

        callForegroundService?.removePeerConnection(sessionId, type)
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
        callForegroundService?.powerManagerUtils?.setOrientation(
            Objects.requireNonNull(resources).configuration.orientation
        )
        initPipMode()
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onMessageEvent(proximitySensorEvent: ProximitySensorEvent) {
        if (permissionUtil!!.isCameraPermissionGranted()) {
            callForegroundService?.onProximityChanged(
                proximitySensorEvent.proximitySensorEventType ==
                    ProximitySensorEvent.ProximitySensorEventType.SENSOR_NEAR
            )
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
        for (peerConnectionWrapper in callForegroundService?.peerConnectionWrappers.orEmpty()) {
            if (peerConnectionWrapper.isMCUPublisher) {
                Observable
                    .interval(1, TimeUnit.SECONDS)
                    .takeWhile { callViewModel.isConnectionEstablished && !isDestroyed }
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
                        !callViewModel.isLocalScreenSharing.value &&
                        callViewModel.status.value === CallStatus.IN_CONVERSATION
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
            val stringBuilder = StringBuilder()
            stringBuilder.append('{')
                .append("\"fn\":\"")
                .append(StringEscapeUtils.escapeJson(serializedNcSignalingMessage))
                .append('\"')
                .append(',')
                .append("\"sessionId\":")
                .append('\"').append(StringEscapeUtils.escapeJson(callViewModel.callSession)).append('\"')
                .append(',')
                .append("\"ev\":\"message\"")
                .append('}')
            val strings: MutableList<String> = ArrayList()
            val stringToSend = stringBuilder.toString()
            strings.add(stringToSend)
            val apiVersion = ApiUtils.getSignalingApiVersion(conversationUser, intArrayOf(ApiUtils.API_V3, 2, 1))
            ncApi!!.sendSignalingMessages(
                callViewModel.credentials,
                ApiUtils.getUrlForSignaling(apiVersion, callViewModel.baseUrl, callViewModel.roomToken),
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
                callForegroundService?.stopPushToTalk()
            }
            return true
        }
    }

    @Subscribe(threadMode = ThreadMode.BACKGROUND)
    fun onMessageEvent(networkEvent: NetworkEvent) {
        if (networkEvent.networkConnectionEvent == NetworkEvent.NetworkConnectionEvent.NETWORK_CONNECTED ||
            networkEvent.networkConnectionEvent == NetworkEvent.NetworkConnectionEvent.NETWORK_DISCONNECTED
        ) {
            callViewModel.cancelCallingTimeout()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        Log.d(
            TAG,
            "onPictureInPictureModeChanged: isInPictureInPictureMode=$isInPictureInPictureMode" +
                " currentCallStatus=${callViewModel.status.value}"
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
        binding!!.pipCallConversationNameTextView.text = callViewModel.conversationName.value

        if (callViewModel.participants.value.size == 1) {
            binding!!.pipOverlay.visibility = View.GONE
            binding!!.composeParticipantGrid.visibility = View.VISIBLE
        } else {
            binding!!.composeParticipantGrid.visibility = View.GONE
            val videoTrack = callForegroundService?.localVideoTrack
            val eglBase = callForegroundService?.rootEglBase
            if (callViewModel.isLocalVideoEnabled.value && videoTrack != null && eglBase != null) {
                binding!!.pipOverlay.visibility = View.VISIBLE
                binding!!.pipSelfVideoRenderer.visibility = View.VISIBLE

                try {
                    binding!!.pipSelfVideoRenderer.init(eglBase.eglBaseContext, null)
                } catch (e: IllegalStateException) {
                    Log.d(TAG, "pipSelfVideoRenderer already initialized", e)
                }
                binding!!.pipSelfVideoRenderer.setZOrderMediaOverlay(true)
                // disabled because it causes some devices to crash
                binding!!.pipSelfVideoRenderer.setEnableHardwareScaler(false)
                binding!!.pipSelfVideoRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)

                videoTrack.addSink(binding?.pipSelfVideoRenderer)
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
        renderOverlay(callViewModel.overlay)

        binding!!.callControls.visibility = View.VISIBLE
        initViews()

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
            callForegroundService?.updateScreenSharePermission(isAllowed)
        }
    }

    fun toggleScreenSharing() {
        val service = callForegroundService ?: return
        if (callViewModel.isLocalScreenSharing.value) {
            service.stopScreenSharing()
            return
        }
        // The permission dialog moves the call to the background, which must not enter picture in picture.
        if (!service.requestStartScreenSharing()) {
            return
        }
        val mediaProjectionManager = getSystemService(MediaProjectionManager::class.java)
        try {
            screenSharingPermissionLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "Screen capture is not supported on this device", e)
            service.onScreenSharingPermissionResult(granted = false, data = null)
            binding?.root?.let {
                Snackbar.make(it, R.string.nc_screen_sharing_failed, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    /**
     * The own signaling session, which differs from the call session with external signaling.
     */
    private fun getOwnSessionId(): String? =
        if (webSocketClient != null) webSocketClient!!.sessionId else callViewModel.callSession.ifEmpty { null }

    /**
     * Picture in picture would be shown on top of the shared screen, so the call is just moved to the background
     * while sharing; the call notification shows that the screen is being shared.
     */
    override fun isAutomaticPipModeSuppressed(): Boolean =
        callViewModel.isLocalScreenSharing.value || callViewModel.isScreenSharingPending.value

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

        private const val PULSE_ANIMATION_DURATION: Int = 310
        private const val SEC_10 = 10000

        internal fun isPushToTalkRelease(action: Int): Boolean =
            action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL

        private const val DELAY_ON_ERROR_STOP_THRESHOLD: Int = 16

        private const val SESSION_ID_PREFFIX_END: Int = 4
    }
}
