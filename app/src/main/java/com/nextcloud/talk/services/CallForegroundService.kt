/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Nextcloud GmbH and Nextcloud contributors
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.services

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.OrientationEventListener
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import autodagger.AutoInjector
import com.nextcloud.talk.R
import com.nextcloud.talk.activities.CallActivity
import com.nextcloud.talk.activities.CallAudioUiState
import com.nextcloud.talk.activities.CallStatus
import com.nextcloud.talk.activities.CallUiEffect
import com.nextcloud.talk.activities.CallViewModel
import com.nextcloud.talk.activities.HangupTrigger
import com.nextcloud.talk.activities.NewIntentDecision
import com.nextcloud.talk.api.NcApi
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.call.AndroidScreenCapture
import com.nextcloud.talk.call.LocalScreenShareController
import com.nextcloud.talk.call.MediaConstraintsHelper
import com.nextcloud.talk.call.MutableLocalCallParticipantModel
import com.nextcloud.talk.call.PhoneCallMediaPause
import com.nextcloud.talk.call.ScreenCapture
import com.nextcloud.talk.call.TelecomAudioDevices
import com.nextcloud.talk.call.TelecomManager
import com.nextcloud.talk.call.TelecomMuteSync
import com.nextcloud.talk.call.e2ee.CallEncryption
import com.nextcloud.talk.call.e2ee.FrameKeyRing
import com.nextcloud.talk.camera.BackgroundBlurFrameProcessor
import com.nextcloud.talk.camera.ImageSegmenterHelper
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.conversations.ConversationDto
import com.nextcloud.talk.models.json.conversations.RoomOverall
import com.nextcloud.talk.models.json.signaling.NCSignalingMessageDto
import com.nextcloud.talk.models.json.signaling.settings.SignalingSettingsOverall
import com.nextcloud.talk.receivers.EndCallReceiver
import com.nextcloud.talk.receivers.EndCallReceiver.Companion.END_CALL_ACTION
import com.nextcloud.talk.signaling.SignalingMessageReceiver
import com.nextcloud.talk.signaling.SignalingMessageSender
import com.nextcloud.talk.users.UserManager
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.ConversationUtils.checkIfVoiceRoom
import com.nextcloud.talk.utils.NotificationUtils
import com.nextcloud.talk.utils.NotificationUtils.getCallRingtoneUri
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CALL_VOICE_ONLY
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CALL_WITHOUT_NOTIFICATION
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CONVERSATION_NAME
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CONVERSATION_PASSWORD
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_FROM_NOTIFICATION_START_CALL
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_INTERNAL_USER_ID
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_IS_BREAKOUT_ROOM
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_IS_MODERATOR
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_MODIFIED_BASE_URL
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_NOTIFICATION_TIMESTAMP
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_RECORDING_STATE
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_ONE_TO_ONE
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import com.nextcloud.talk.utils.power.PowerManagerUtils
import com.nextcloud.talk.utils.preferences.AppPreferences
import com.nextcloud.talk.utils.singletons.ApplicationWideCurrentRoomHolder
import com.nextcloud.talk.webrtc.PeerConnectionWrapper
import com.nextcloud.talk.webrtc.WebRTCUtils
import com.nextcloud.talk.webrtc.WebRtcAudioManager
import com.nextcloud.talk.webrtc.WebRtcAudioManager.AudioDevice
import io.reactivex.Observer
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import org.webrtc.PeerConnectionFactory
import org.webrtc.SoftwareVideoDecoderFactory
import org.webrtc.SoftwareVideoEncoderFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.math.abs

private fun Context.ongoingCallTitle(conversationName: String?): String =
    conversationName?.takeIf { it.isNotBlank() } ?: getString(R.string.nc_call_ongoing_notification_default_title)

interface ScreenShareSignalingBridge {
    val hasMCU: Boolean
    val ownSessionId: String?
    val participantSessionIds: Collection<String>
    val signalingMessageReceiver: SignalingMessageReceiver?
    val signalingMessageSender: SignalingMessageSender?
    val callEncryption: CallEncryption?
    fun send(message: NCSignalingMessageDto, sessionId: String)
    fun onEncryptionFailed()
}

@Suppress("TooManyFunctions", "LargeClass", "LongMethod", "CyclomaticComplexMethod")
@AutoInjector(NextcloudTalkApplication::class)
class CallForegroundService : Service() {

    @Inject
    lateinit var ncApi: NcApi

    @Inject
    lateinit var userManager: UserManager

    @Inject
    lateinit var telecomManager: TelecomManager

    @Inject
    lateinit var appPreferences: AppPreferences

    inner class LocalBinder : Binder() {
        fun getService(): CallForegroundService = this@CallForegroundService
    }

    private val localBinder = LocalBinder()
    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val callViewModel: CallViewModel = CallViewModel(
        scope = serviceScope,
        onTimeoutReached = {
            hangup(shutDownView = false, endCallForAll = false)
            // Nobody answered: the call is over for Telecom while the timeout screen stays open.
            telecomManager.endCurrentCall(callViewModel.roomToken)
        }
    )

    internal var engineExecutor: Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "CallEngineThread")
    }
    internal var hasMicPermission: () -> Boolean = {
        ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }
    internal var imageSegmenterAvailable: () -> Boolean = { ImageSegmenterHelper.isAvailable() }
    internal var initWebRtcNativeForTest: ((hasMicPermission: Boolean) -> Unit)? = null

    internal var audioManager: WebRtcAudioManager? = null
    internal var powerManagerUtils: PowerManagerUtils? = null
    internal val phoneCallMediaPause = PhoneCallMediaPause()
    internal var screenShareSignalingHost: ScreenShareSignalingBridge? = null

    internal val localCallParticipantModel: MutableLocalCallParticipantModel = MutableLocalCallParticipantModel()
    private val peerConnectionWrapperList: MutableList<PeerConnectionWrapper> = CopyOnWriteArrayList()
    val peerConnectionWrappers: List<PeerConnectionWrapper>
        get() = peerConnectionWrapperList

    // Guards remoteAudioPlayoutEnabled together with adding wrappers to peerConnectionWrapperList: wrappers are
    // created on the signaling thread while the route state is updated on the main thread.
    private val remoteAudioPlayoutLock = Any()

    @Volatile
    private var remoteAudioPlayoutEnabled = false

    @Volatile
    var rootEglBase: EglBase? = null
        internal set

    @Volatile
    var localVideoTrack: VideoTrack? = null
        internal set

    @Volatile
    internal var localAudioTrack: AudioTrack? = null

    @Volatile
    internal var peerConnectionFactory: PeerConnectionFactory? = null

    @Volatile
    private var screenSharePeerConnectionFactory: PeerConnectionFactory? = null

    @Volatile
    private var videoSource: VideoSource? = null

    @Volatile
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    @Volatile
    private var audioSource: AudioSource? = null

    @Volatile
    private var videoCapturer: VideoCapturer? = null

    @Volatile
    internal var localStream: MediaStream? = null

    @Volatile
    private var cameraEnumerator: CameraEnumerator? = null

    private var sdpConstraints: MediaConstraints? = null
    private var sdpConstraintsForMCUPublisher: MediaConstraints? = null
    private val iceServers: MutableList<PeerConnection.IceServer> = CopyOnWriteArrayList()

    @Volatile
    private var engineGeneration: Long = 0L

    @Volatile
    private var webRtcInitLatch: CountDownLatch? = null

    @Volatile
    private var webRtcEngineStarted: Boolean = false

    @Volatile
    private var isProximityNear: Boolean = false

    private var orientationEventListener: OrientationEventListener? = null
    private var lastAspectRatio: String = ""
    private var micInputAudioRecorder: AudioRecord? = null
    private var micInputAudioRecordThread: Thread? = null

    @Volatile
    private var isMicInputAudioThreadRunning: Boolean = false

    // The permission from signaling is more recent than the one from the conversation, so it takes precedence.
    private var signalingScreenSharePermission: Boolean? = null

    internal val localScreenShareController: LocalScreenShareController = LocalScreenShareController(
        host = object : LocalScreenShareController.Host {
            override val hasMCU: Boolean
                get() = screenShareSignalingHost?.hasMCU == true

            override val ownSessionId: String?
                get() = screenShareSignalingHost?.ownSessionId

            override val participantSessionIds: Collection<String>
                get() = screenShareSignalingHost?.participantSessionIds.orEmpty()

            override val isCallActive: Boolean
                get() = callViewModel.isConnectionEstablished

            override val isScreenSharingAllowed: Boolean
                get() = callViewModel.isScreenSharingAllowed.value

            override fun startForegroundServiceScreenSharing(onResult: (isReady: Boolean) -> Unit) {
                onResult(updateScreenSharingForegroundType(enabled = true))
            }

            override fun stopForegroundServiceScreenSharing() {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    updateScreenSharingForegroundType(enabled = false)
                } else {
                    handler.post { updateScreenSharingForegroundType(enabled = false) }
                }
            }

            override fun createScreenCapture(permissionResultData: Intent, onStop: () -> Unit): ScreenCapture? {
                val eglBase = rootEglBase
                val factory = peerConnectionFactory
                return if (eglBase != null && factory != null) {
                    AndroidScreenCapture(applicationContext, eglBase, factory, permissionResultData, onStop)
                } else {
                    null
                }
            }

            override fun createPeerConnection(sessionId: String, stream: MediaStream): PeerConnectionWrapper {
                val bridge = screenShareSignalingHost
                val hasMcu = bridge?.hasMCU == true
                val (senderKeyRing, receiverKeyRing) = keyRingsFor(
                    callEncryption = bridge?.callEncryption,
                    isMCUPublisher = hasMcu,
                    hasMCU = hasMcu,
                    sessionId = sessionId
                )
                return PeerConnectionWrapper(
                    peerConnectionFactory,
                    iceServers,
                    sdpConstraintsForMCUPublisher,
                    sessionId,
                    bridge?.ownSessionId,
                    stream,
                    hasMcu,
                    hasMcu,
                    CallActivity.VIDEO_STREAM_TYPE_SCREEN,
                    bridge?.signalingMessageReceiver,
                    bridge?.signalingMessageSender,
                    callViewModel.isCallEndToEndEncryptionEnabled,
                    senderKeyRing,
                    receiverKeyRing,
                    true
                )
            }

            override fun send(message: NCSignalingMessageDto, sessionId: String) {
                screenShareSignalingHost?.send(message, sessionId)
            }

            override fun onStateChanged() {
                callViewModel.isLocalScreenSharing.value = localScreenShareController.isSharing
                callViewModel.isScreenSharingPending.value = localScreenShareController.isPending
            }

            override fun onScreenSharingFailed() {
                callViewModel.uiEffects.tryEmit(CallUiEffect.ShowErrorSnackbar(R.string.nc_screen_sharing_failed))
            }

            override fun onEncryptionFailed() {
                screenShareSignalingHost?.onEncryptionFailed()
            }
        },
        runOnMainThread = { runnable ->
            if (Looper.myLooper() == Looper.getMainLooper()) {
                runnable.run()
            } else {
                handler.post(runnable)
            }
        }
    )

    internal var clockMillis: () -> Long = { SystemClock.elapsedRealtime() }
    internal var powerManagerFactory: () -> PowerManagerUtils? = {
        NextcloudTalkApplication.sharedApplication?.let { PowerManagerUtils() }
    }
    internal var audioManagerFactory: (Context, Boolean, PowerManagerUtils?) -> WebRtcAudioManager =
        { ctx, useProximity, powerManager ->
            WebRtcAudioManager.create(ctx, useProximity, powerManager)
        }
    internal var audioRouteReadyTimeoutMs: Long = AUDIO_ROUTE_READY_TIMEOUT_MS

    @Volatile
    internal var isCallingSoundRequested: Boolean = false
        private set

    private var telecomObserverJob: Job? = null
    private var telecomMuteSync = TelecomMuteSync()
    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var audioRouteReady: Boolean = false

    @Volatile
    private var audioRouteReadyTimedOut: Boolean = false
    private var audioRouteReadyTimeoutScheduled: Boolean = false
    private val audioRouteReadyTimeoutRunnable = Runnable {
        audioRouteReadyTimeoutScheduled = false
        if (audioManager != null && !audioRouteReady) {
            Log.w(TAG, "Audio route was not confirmed in time, playing remote audio on the current route")
            audioRouteReadyTimedOut = true
            publishAudioState()
        }
    }

    private var pendingTelecomMute: Boolean? = null

    private val telecomAudioRouter = WebRtcAudioManager.ExternalAudioRouter { device ->
        val endpointType = TelecomAudioDevices.toEndpointType(device)
        if (endpointType == null || !::telecomManager.isInitialized) {
            audioManager?.onExternalAudioDeviceRequestFinished(device, false)
        } else {
            telecomManager.requestAudioEndpoint(endpointType) { accepted ->
                handler.post { audioManager?.onExternalAudioDeviceRequestFinished(device, accepted) }
            }
        }
    }

    private var currentCallExtras: Bundle? = null
    private var pendingCallIntent: Intent? = null
    private var conversationAvatarBitmap: Bitmap? = null
    private var isScreenSharing = false
    private var isCallStarted = false
    private var isCallStyleAllowed = true
    private var recordingConsentDisposable: Disposable? = null

    override fun onCreate() {
        super.onCreate()
        NextcloudTalkApplication.sharedApplication?.componentApplication?.inject(this)
    }

    override fun onBind(intent: Intent?): IBinder = localBinder

    fun attachSession(extras: Bundle, user: User) {
        engineGeneration++
        webRtcEngineStarted = false
        webRtcInitLatch = null
        isProximityNear = false
        signalingScreenSharePermission = null
        currentCallExtras = Bundle(extras)
        pendingCallIntent = null

        val credentials = ApiUtils.getCredentials(user.username, user.token) ?: ""
        val modifiedBaseUrl = extras.getString(KEY_MODIFIED_BASE_URL, "")
        val hasNotificationKey = extras.containsKey(KEY_FROM_NOTIFICATION_START_CALL)
        callViewModel.apply {
            cancelCallingTimeout()
            roomToken = extras.getString(KEY_ROOM_TOKEN, "")
            conversationPassword = extras.getString(KEY_CONVERSATION_PASSWORD, "")
            conversationName.value = extras.getString(KEY_CONVERSATION_NAME, "")
            baseUrl = modifiedBaseUrl.ifEmpty { user.baseUrl ?: "" }
            this.credentials = credentials
            userId = user.id ?: -1L
            conversationUser = user
            callSession = ""
            joinRoomInitiated = false
            roomJoinRefreshes = 0
            isVoiceOnlyCall = extras.getBoolean(KEY_CALL_VOICE_ONLY, false)
            isCallWithoutNotification = extras.getBoolean(KEY_CALL_WITHOUT_NOTIFICATION, false)
            canPublishAudioStream = extras.getBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO)
            canPublishVideoStream = extras.getBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO)
            isModerator = extras.getBoolean(KEY_IS_MODERATOR, false)
            isOneToOneConversation = extras.getBoolean(KEY_ROOM_ONE_TO_ONE, false)
            isIncomingCallFromNotification = hasNotificationKey &&
                extras.getBoolean(KEY_FROM_NOTIFICATION_START_CALL)
            notificationId = if (hasNotificationKey) extras.getInt(KEY_NOTIFICATION_TIMESTAMP, 0) else 0
            isBreakoutRoom = extras.containsKey(KEY_IS_BREAKOUT_ROOM) &&
                extras.getBoolean(KEY_IS_BREAKOUT_ROOM)
            recordingState = extras.getInt(KEY_RECORDING_STATE, 0)
            recordingConsentGiven = false
            isForegroundServiceActive = false
            currentConversation.value = null
            audio.value = CallAudioUiState()
            microphoneOn.value = false
            videoOn.value = false
            isFrontCamera.value = true
            canSwitchCamera.value = false
            hasCamera.value = true
            isPushToTalkActive.value = false
            isLocalVideoEnabled.value = false
            isLocalScreenSharing.value = false
            isScreenSharingPending.value = false
            isScreenSharingAllowed.value = false
            isBackgroundBlurEnabled.value = false
            isWebRtcReady.value = false
            showRecordingConsentDialog.value = false
            transitionTo(CallStatus.CONNECTING, force = true)
        }

        if (callViewModel.isIncomingCallFromNotification) {
            // before cancelling the notification below, which would otherwise read as the ring being withdrawn
            telecomManager.markIncomingCallAnswered(callViewModel.roomToken)
        }
        if (callViewModel.notificationId != 0) {
            NotificationManagerCompat.from(this).cancel(callViewModel.notificationId)
        }

        if (!user.current) {
            ioScope.launch { userManager.setUserAsActive(user) }
        }

        telecomObserverJob?.cancel()
        telecomMuteSync = TelecomMuteSync()
        pendingTelecomMute = null

        if (::telecomManager.isInitialized) {
            telecomObserverJob = serviceScope.launch {
                launch {
                    telecomManager.audioRoute.collect { route ->
                        val activeAudioManager = audioManager ?: return@collect
                        val roomToken = callViewModel.roomToken
                        val callRoute = route?.takeIf { it.roomToken == roomToken && roomToken.isNotBlank() }
                        val currentDevice = callRoute?.currentEndpoint?.let {
                            TelecomAudioDevices.toAudioDevice(it.type)
                        } ?: AudioDevice.NONE
                        if (callRoute == null || currentDevice == AudioDevice.NONE) {
                            activeAudioManager.setExternalAudioRoute(null, AudioDevice.NONE, emptySet())
                        } else {
                            activeAudioManager.setExternalAudioRoute(
                                telecomAudioRouter,
                                currentDevice,
                                TelecomAudioDevices.availableDevices(callRoute)
                            )
                        }
                    }
                }
                launch {
                    telecomManager.isMuted.collect { muted ->
                        val muteToApply = telecomMuteSync.onTelecomMuteReported(muted, clockMillis())
                        if (muteToApply != null) {
                            if (callViewModel.isPushToTalkActive.value) {
                                pendingTelecomMute = muteToApply
                            } else {
                                applyTelecomMute(muteToApply)
                            }
                        }
                    }
                }
            }
        }

        isCallingSoundRequested = true
        maybeStartCallingSound()
    }

    fun startCallAudio() {
        releaseCallingSound()
        audioManager?.stop()
        audioManager = null

        val isVoiceOnlyCall = callViewModel.isVoiceOnlyCall
        val powerManager = powerManagerUtils ?: powerManagerFactory().also { powerManagerUtils = it }
        val manager = audioManagerFactory(applicationContext, isVoiceOnlyCall, powerManager)
        audioManager = manager

        manager.setPhoneCallListener { isActive ->
            if (callViewModel.isPushToTalkActive.value) {
                pendingTelecomMute = null
                stopPushToTalk()
            }
            val current = PhoneCallMediaPause.Media(
                microphone = callViewModel.microphoneOn.value,
                camera = callViewModel.videoOn.value
            )
            val changed = if (isActive) {
                phoneCallMediaPause.onPhoneCallStarted(current)
            } else {
                phoneCallMediaPause.onPhoneCallEnded(current)
            }
            val targetState = !isActive
            Log.i(
                TAG,
                "Phone call active=$isActive, setting microphone=${changed.microphone} " +
                    "camera=${changed.camera} to $targetState"
            )
            if (changed.microphone) setMicrophoneOn(targetState)
            if (changed.camera) setCameraOn(targetState)
        }

        val defaultDevice = if (isVoiceOnlyCall) AudioDevice.EARPIECE else AudioDevice.SPEAKER_PHONE
        val matchingRoute = if (::telecomManager.isInitialized) {
            telecomManager.audioRoute.value?.takeIf {
                it.roomToken == callViewModel.roomToken && it.roomToken.isNotBlank()
            }
        } else {
            null
        }
        val initialExternalDevice = matchingRoute?.currentEndpoint?.let {
            TelecomAudioDevices.toAudioDevice(it.type)
        } ?: AudioDevice.NONE

        val audioDeviceListener = WebRtcAudioManager.AudioManagerListener { currentDevice, availableDevices ->
            Log.d(TAG, "onAudioManagerDevicesChanged: $availableDevices, currentDevice: $currentDevice")
            audioRouteReady = audioManager?.isAudioRouteReady == true
            if (audioRouteReady) {
                cancelAudioRouteReadyTimeout()
            } else if (!audioRouteReadyTimedOut && !audioRouteReadyTimeoutScheduled) {
                audioRouteReadyTimeoutScheduled = true
                handler.postDelayed(audioRouteReadyTimeoutRunnable, audioRouteReadyTimeoutMs)
            }
            publishAudioState(currentDevice, availableDevices)
            if (audioRouteReady) {
                maybeStartCallingSound()
            } else {
                releaseCallingSound()
            }
            val shouldDisableProximityLock = callViewModel.isVoiceOnlyCall &&
                (
                    currentDevice == AudioDevice.WIRED_HEADSET ||
                        currentDevice == AudioDevice.SPEAKER_PHONE ||
                        currentDevice == AudioDevice.BLUETOOTH
                    )
            if (shouldDisableProximityLock) {
                powerManagerUtils?.updatePhoneState(PowerManagerUtils.PhoneState.WITHOUT_PROXIMITY_SENSOR_LOCK)
            } else {
                powerManagerUtils?.updatePhoneState(PowerManagerUtils.PhoneState.WITH_PROXIMITY_SENSOR_LOCK)
            }
        }

        Log.d(TAG, "Starting the audio manager...")
        if (matchingRoute != null && initialExternalDevice != AudioDevice.NONE) {
            manager.start(
                audioDeviceListener,
                defaultDevice,
                telecomAudioRouter,
                initialExternalDevice,
                TelecomAudioDevices.availableDevices(matchingRoute)
            )
        } else {
            manager.start(
                audioDeviceListener,
                defaultDevice,
                null,
                AudioDevice.NONE,
                emptySet()
            )
        }
        publishAudioState()
    }

    fun stopCallAudio() {
        isCallingSoundRequested = false
        releaseCallingSound()
        audioRouteReady = false
        cancelAudioRouteReadyTimeout()
        audioManager?.stop()
        audioManager = null
        phoneCallMediaPause.reset()
        powerManagerUtils?.updatePhoneState(PowerManagerUtils.PhoneState.IDLE)
        callViewModel.audio.value = CallAudioUiState()
        syncRemoteAudioPlayout()
    }

    fun selectAudioOutputChannel(device: AudioDevice): Boolean {
        val activeAudioManager = audioManager ?: return false
        val accepted = activeAudioManager.selectAudioDevice(device)
        if (accepted) {
            publishAudioState()
        }
        return accepted
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    @SuppressLint("MissingPermission")
    fun startWebRtcEngine(hasMicPermission: Boolean, autoEnableMic: Boolean, autoEnableCam: Boolean) {
        if (webRtcEngineStarted) {
            return
        }
        webRtcEngineStarted = true

        val isVoiceOnly = callViewModel.isVoiceOnlyCall
        val initialMicOn = autoEnableMic &&
            callViewModel.canPublishAudioStream &&
            (!::appPreferences.isInitialized || !appPreferences.callMicrophoneMuted) &&
            !phoneCallMediaPause.holdBackMicrophone()
        val initialCamOn = autoEnableCam &&
            !isVoiceOnly &&
            callViewModel.canPublishVideoStream &&
            !callViewModel.isIncomingCallFromNotification &&
            !phoneCallMediaPause.holdBackCamera()

        callViewModel.microphoneOn.value = initialMicOn
        callViewModel.videoOn.value = initialCamOn
        callViewModel.isLocalVideoEnabled.value = initialCamOn && !isProximityNear
        callViewModel.isWebRtcReady.value = false
        if (initialMicOn && ::telecomManager.isInitialized && telecomManager.isMuted.value == true) {
            telecomMuteSync.onSystemMicrophoneUnmutedByApp(clockMillis())
            audioManager?.unmuteSystemMicrophone()
        }

        val latch = CountDownLatch(1)
        webRtcInitLatch = latch
        val generation = engineGeneration

        engineExecutor.execute {
            try {
                if (engineGeneration != generation) {
                    return@execute
                }
                val testInit = initWebRtcNativeForTest
                var hasCamera = !isVoiceOnly
                var canSwitchCamera = false
                var isFrontCamera = true
                if (testInit != null) {
                    testInit(hasMicPermission)
                } else {
                    val eglBase = rootEglBase ?: EglBase.create().also { rootEglBase = it }
                    val camera2Supported = try {
                        Camera2Enumerator.isSupported(applicationContext)
                    } catch (t: Throwable) {
                        Log.w(TAG, "Camera2Enumerator threw an error", t)
                        false
                    }
                    val enumerator = if (camera2Supported) {
                        Camera2Enumerator(applicationContext)
                    } else {
                        Camera1Enumerator(WebRTCUtils.shouldEnableVideoHardwareAcceleration())
                    }
                    cameraEnumerator = enumerator

                    val factory = PeerConnectionFactory.builder()
                        .setOptions(PeerConnectionFactory.Options())
                        .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
                        .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
                        .createPeerConnectionFactory()
                    peerConnectionFactory = factory

                    val stream = factory.createLocalMediaStream("NCMS")
                    localStream = stream

                    sdpConstraints = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                        mandatory.add(
                            MediaConstraints.KeyValuePair(
                                "OfferToReceiveVideo",
                                if (isVoiceOnly) "false" else "true"
                            )
                        )
                        optional.add(MediaConstraints.KeyValuePair("internalSctpDataChannels", "true"))
                        optional.add(MediaConstraints.KeyValuePair("DtlsSrtpKeyAgreement", "true"))
                    }
                    sdpConstraintsForMCUPublisher = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
                        optional.add(MediaConstraints.KeyValuePair("internalSctpDataChannels", "true"))
                        optional.add(MediaConstraints.KeyValuePair("DtlsSrtpKeyAgreement", "true"))
                    }

                    if (!isVoiceOnly) {
                        val deviceNames = enumerator.deviceNames
                        hasCamera = deviceNames.isNotEmpty()
                        canSwitchCamera = deviceNames.size > 1

                        var capturer: VideoCapturer? = null
                        Logging.d(TAG, "Looking for front facing cameras.")
                        for (deviceName in deviceNames) {
                            if (enumerator.isFrontFacing(deviceName)) {
                                Logging.d(TAG, "Creating front facing camera capturer.")
                                capturer = enumerator.createCapturer(deviceName, null)
                                if (capturer != null) {
                                    isFrontCamera = true
                                    break
                                }
                            }
                        }
                        if (capturer == null) {
                            Logging.d(TAG, "Looking for other cameras.")
                            for (deviceName in deviceNames) {
                                if (!enumerator.isFrontFacing(deviceName)) {
                                    Logging.d(TAG, "Creating other camera capturer.")
                                    capturer = enumerator.createCapturer(deviceName, null)
                                    if (capturer != null) {
                                        isFrontCamera = false
                                        break
                                    }
                                }
                            }
                        }
                        videoCapturer = capturer
                        if (capturer != null) {
                            val helper = SurfaceTextureHelper.create("CaptureThread", eglBase.eglBaseContext)
                            surfaceTextureHelper = helper
                            val source = factory.createVideoSource(false)
                            videoSource = source
                            capturer.initialize(helper, applicationContext, source.capturerObserver)
                        }
                        val videoTrack = factory.createVideoTrack("NCv0", videoSource)
                        localVideoTrack = videoTrack
                        stream.addTrack(videoTrack)
                        videoTrack.setEnabled(false)
                        localCallParticipantModel.isVideoEnabled = false
                    }

                    // concurrent audio capture isn't supported before Android 10
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        hasMicPermission &&
                        micInputAudioRecordThread == null
                    ) {
                        val bufferSize = AudioRecord.getMinBufferSize(
                            SAMPLE_RATE,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT
                        )
                        if (bufferSize > 0) {
                            val recorder = AudioRecord(
                                MediaRecorder.AudioSource.MIC,
                                SAMPLE_RATE,
                                AudioFormat.CHANNEL_IN_MONO,
                                AudioFormat.ENCODING_PCM_16BIT,
                                bufferSize
                            )
                            if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                                micInputAudioRecorder = recorder
                                isMicInputAudioThreadRunning = true
                                recorder.startRecording()
                                micInputAudioRecordThread = Thread {
                                    try {
                                        while (isMicInputAudioThreadRunning && !Thread.currentThread().isInterrupted) {
                                            val byteArr = ByteArray(bufferSize / 2)
                                            val read = recorder.read(byteArr, 0, byteArr.size)
                                            if (read > 0) {
                                                localCallParticipantModel.isSpeaking =
                                                    abs(byteArr[0].toDouble()) > MICROPHONE_VALUE_THRESHOLD
                                            }
                                            Thread.sleep(MICROPHONE_VALUE_SLEEP)
                                        }
                                    } catch (_: InterruptedException) {
                                        // Stopped during call teardown
                                    }
                                }.also { it.start() }
                            } else {
                                recorder.release()
                            }
                        }
                    }

                    val aSource = factory.createAudioSource(MediaConstraints())
                    audioSource = aSource
                    val audioTrack = factory.createAudioTrack("NCa0", aSource)
                    localAudioTrack = audioTrack
                    audioTrack.setEnabled(false)
                    stream.addTrack(audioTrack)
                    localCallParticipantModel.isAudioEnabled = false
                }

                if (engineGeneration != generation) {
                    return@execute
                }

                val enableAudio = callViewModel.microphoneOn.value || callViewModel.isPushToTalkActive.value
                localAudioTrack?.setEnabled(enableAudio)
                localCallParticipantModel.isAudioEnabled = enableAudio

                val enableVideo = !callViewModel.isVoiceOnlyCall &&
                    hasCamera &&
                    callViewModel.videoOn.value &&
                    !isProximityNear
                if (enableVideo) {
                    startVideoCaptureOnEngineThread(isPortrait = true)
                    handler.post { setOrientationListenerEnabled(true) }
                }
                localVideoTrack?.setEnabled(enableVideo)
                localCallParticipantModel.isVideoEnabled = enableVideo

                callViewModel.hasCamera.value = hasCamera
                callViewModel.canSwitchCamera.value = canSwitchCamera
                callViewModel.isFrontCamera.value = isFrontCamera
                if (!hasCamera) {
                    callViewModel.videoOn.value = false
                }
                callViewModel.isLocalVideoEnabled.value = enableVideo
                callViewModel.isWebRtcReady.value = true
            } finally {
                latch.countDown()
            }
        }
    }

    fun addIceServers(signalingSettingsOverall: SignalingSettingsOverall, apiVersion: Int) {
        val settings = signalingSettingsOverall.ocs?.settings ?: return
        val stunUrls = if (apiVersion == ApiUtils.API_V3) {
            settings.stunServers.orEmpty().flatMap { it.urls.orEmpty() }
        } else {
            settings.stunServers.orEmpty().mapNotNull { it.url }
        }
        stunUrls.forEach { url ->
            Log.d(TAG, "   STUN server url: $url")
            iceServers.add(PeerConnection.IceServer.builder(url).createIceServer())
        }
        settings.turnServers.orEmpty().forEach { (_, urls, username, credential) ->
            urls.orEmpty().forEach { url ->
                Log.d(TAG, "   TURN server url: $url")
                iceServers.add(
                    PeerConnection.IceServer.builder(url)
                        .setUsername(username)
                        .setPassword(credential)
                        .createIceServer()
                )
            }
        }
    }

    fun getPeerConnectionWrapper(sessionId: String?, type: String): PeerConnectionWrapper? =
        peerConnectionWrapperList.firstOrNull { it.sessionId == sessionId && it.videoStreamType == type }

    @Suppress("LongParameterList")
    fun getOrCreatePeerConnectionWrapper(
        sessionId: String?,
        type: String,
        publisher: Boolean,
        hasMCU: Boolean,
        ownSessionId: String?,
        signalingMessageReceiver: SignalingMessageReceiver?,
        signalingMessageSender: SignalingMessageSender?,
        callEncryption: CallEncryption?,
        onEncryptionFailed: () -> Unit,
        onCreated: (PeerConnectionWrapper) -> Unit
    ): PeerConnectionWrapper? {
        getPeerConnectionWrapper(sessionId, type)?.let { return it }

        try {
            webRtcInitLatch?.await(WEBRTC_INIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Log.w(TAG, "Interrupted while awaiting WebRTC engine initialization", e)
            Thread.currentThread().interrupt()
        }

        val mainFactory = peerConnectionFactory
        val wrapper = if (mainFactory == null) {
            null
        } else {
            val isScreenType = type == CallActivity.VIDEO_STREAM_TYPE_SCREEN
            val tempFactory = if (isScreenType && !(hasMCU && publisher)) {
                screenSharePeerConnectionFactory ?: PeerConnectionFactory.builder()
                    .setOptions(PeerConnectionFactory.Options())
                    .setVideoEncoderFactory(SoftwareVideoEncoderFactory())
                    .setVideoDecoderFactory(SoftwareVideoDecoderFactory())
                    .createPeerConnectionFactory()
                    .also { screenSharePeerConnectionFactory = it }
            } else {
                mainFactory
            }

            val tempIsMCUPublisher = hasMCU && publisher
            val tempSdpConstraints = if (tempIsMCUPublisher) {
                sdpConstraintsForMCUPublisher
            } else {
                MediaConstraintsHelper(sdpConstraints)
                    .copy()
                    .applyIf(isScreenType) { replaceOrAddConstraint("OfferToReceiveVideo", "true") }
                    .build()
            }
            val tempLocalStream = if (tempIsMCUPublisher || (!hasMCU && !isScreenType)) localStream else null
            val (senderKeyRing, receiverKeyRing) = keyRingsFor(callEncryption, tempIsMCUPublisher, hasMCU, sessionId)

            try {
                PeerConnectionWrapper(
                    tempFactory,
                    iceServers,
                    tempSdpConstraints,
                    sessionId,
                    ownSessionId,
                    tempLocalStream,
                    tempIsMCUPublisher,
                    hasMCU,
                    type,
                    signalingMessageReceiver,
                    signalingMessageSender,
                    callViewModel.isCallEndToEndEncryptionEnabled,
                    senderKeyRing,
                    receiverKeyRing
                )
            } catch (e: IllegalStateException) {
                Log.e(TAG, "Not creating a connection to $sessionId", e)
                onEncryptionFailed()
                null
            }
        }

        if (wrapper != null) {
            synchronized(remoteAudioPlayoutLock) {
                peerConnectionWrapperList.add(wrapper)
                wrapper.setRemoteAudioPlayoutEnabled(remoteAudioPlayoutEnabled)
            }
            onCreated(wrapper)
        }
        return wrapper
    }

    fun removePeerConnection(sessionId: String?, type: String) {
        val wrapper = synchronized(remoteAudioPlayoutLock) {
            peerConnectionWrapperList
                .firstOrNull { it.sessionId == sessionId && it.videoStreamType == type }
                ?.also { peerConnectionWrapperList.remove(it) }
        } ?: return
        engineExecutor.execute { wrapper.removePeerConnection() }
    }

    fun toggleMicrophone(saveAsDefault: Boolean = true) {
        if (!callViewModel.canPublishAudioStream) {
            setMicrophoneOn(false)
            return
        }
        if (!callViewModel.isPushToTalkActive.value) {
            phoneCallMediaPause.onMicrophoneChangedByUser()
            val newState = !callViewModel.microphoneOn.value
            setMicrophoneOn(newState)
            if (saveAsDefault && ::appPreferences.isInitialized) {
                appPreferences.callMicrophoneMuted = !newState
            }
        } else {
            applyMicrophoneEnabled(true)
        }
    }

    fun setMicrophoneOn(on: Boolean) {
        callViewModel.microphoneOn.value = on
        applyMicrophoneEnabled(on)
    }

    fun startPushToTalk() {
        if (!callViewModel.canPublishAudioStream || callViewModel.microphoneOn.value) {
            return
        }
        callViewModel.isPushToTalkActive.value = true
        applyMicrophoneEnabled(true)
    }

    fun stopPushToTalk() {
        if (!callViewModel.isPushToTalkActive.value) {
            return
        }
        callViewModel.isPushToTalkActive.value = false
        applyMicrophoneEnabled(false)
        pendingTelecomMute?.let { muted ->
            pendingTelecomMute = null
            applyTelecomMute(muted)
        }
    }

    fun toggleCamera() {
        if (!callViewModel.canPublishVideoStream) {
            setCameraOn(false)
            return
        }
        phoneCallMediaPause.onCameraChangedByUser()
        setCameraOn(!callViewModel.videoOn.value)
    }

    fun setCameraOn(on: Boolean) {
        val turnOffBlur = !on && callViewModel.isBackgroundBlurEnabled.value
        val effectiveVideo = on && !isProximityNear
        callViewModel.videoOn.value = on
        callViewModel.isLocalVideoEnabled.value = effectiveVideo
        if (!on) {
            callViewModel.isBackgroundBlurEnabled.value = false
        }
        applyLocalVideoEnabled(effectiveVideo, clearBlur = turnOffBlur)
    }

    fun switchCamera(onSwitched: (isFrontCamera: Boolean) -> Unit = {}) {
        val wasFrontCamera = callViewModel.isFrontCamera.value
        val capturer = videoCapturer as? CameraVideoCapturer
        if (capturer == null) {
            onSwitched(wasFrontCamera)
            return
        }
        capturer.switchCamera(object : CameraSwitchHandler {
            override fun onCameraSwitchDone(currentCameraIsFront: Boolean) {
                callViewModel.isFrontCamera.value = currentCameraIsFront
                onSwitched(currentCameraIsFront)
            }

            override fun onCameraSwitchError(error: String) {
                Log.e(TAG, "Error while switching camera: $error")
                onSwitched(wasFrontCamera)
            }
        })
    }

    fun onProximityChanged(isNear: Boolean) {
        isProximityNear = isNear
        if (!callViewModel.isVoiceOnlyCall &&
            callViewModel.isConnectingOrEstablished &&
            callViewModel.videoOn.value
        ) {
            val enableVideo = !isNear
            if (enableVideo != callViewModel.isLocalVideoEnabled.value) {
                callViewModel.isLocalVideoEnabled.value = enableVideo
                applyLocalVideoEnabled(enableVideo, clearBlur = false)
            }
        }
    }

    fun toggleBackgroundBlur() {
        if (!imageSegmenterAvailable()) {
            return
        }
        val enabled = !callViewModel.isBackgroundBlurEnabled.value
        callViewModel.isBackgroundBlurEnabled.value = enabled
        engineExecutor.execute {
            val helper = surfaceTextureHelper
            val processor = if (enabled && helper != null) {
                BackgroundBlurFrameProcessor(applicationContext, helper)
            } else {
                null
            }
            videoSource?.setVideoProcessor(processor)
        }
    }

    fun updateScreenSharePermission(fromSignaling: Boolean? = signalingScreenSharePermission) {
        signalingScreenSharePermission = fromSignaling
        val isAllowed = signalingScreenSharePermission ?: callViewModel.canPublishScreenFromConversation
        if (isAllowed == callViewModel.isScreenSharingAllowed.value) {
            return
        }
        callViewModel.isScreenSharingAllowed.value = isAllowed
        if (!isAllowed && localScreenShareController.isSharing) {
            engineExecutor.execute { localScreenShareController.stop() }
            callViewModel.uiEffects.tryEmit(CallUiEffect.ShowErrorSnackbar(R.string.nc_screen_sharing_not_allowed))
        }
    }

    fun requestStartScreenSharing(): Boolean {
        val blockedMessageRes = when {
            localScreenShareController.isSharing || localScreenShareController.isPending -> return false
            !callViewModel.isScreenSharingAllowed.value -> R.string.nc_screen_sharing_not_allowed
            !callViewModel.isConnectionEstablished -> R.string.nc_screen_sharing_not_connected
            !callViewModel.isForegroundServiceActive -> R.string.nc_screen_sharing_permissions_missing
            else -> null
        }
        return if (blockedMessageRes != null) {
            callViewModel.uiEffects.tryEmit(CallUiEffect.ShowErrorSnackbar(blockedMessageRes))
            false
        } else {
            localScreenShareController.requestStart()
        }
    }

    fun onScreenSharingPermissionResult(granted: Boolean, data: Intent?) {
        if (!granted || data == null) {
            Log.d(TAG, "Screen sharing permission was not granted")
            localScreenShareController.cancelPending()
            return
        }
        localScreenShareController.onPermissionGranted(data)
    }

    fun stopScreenSharing() {
        if (localScreenShareController.isSharing || localScreenShareController.isPending) {
            engineExecutor.execute { localScreenShareController.stop() }
        }
    }

    fun endUnattachedCall(roomToken: String?) {
        if (!callViewModel.isSessionAttached && ::telecomManager.isInitialized) {
            telecomManager.endCurrentCall(roomToken)
        }
    }

    fun promoteToForeground(callIntentExtras: Bundle?) {
        currentCallExtras = callIntentExtras?.let { Bundle(it) } ?: currentCallExtras
        callViewModel.isForegroundServiceActive = true
        val serviceIntent = Intent(applicationContext, CallForegroundService::class.java).apply {
            action = ACTION_START_FOREGROUND
            currentCallExtras?.let { putExtra(EXTRA_CALL_INTENT_EXTRAS, Bundle(it)) }
        }
        ContextCompat.startForegroundService(applicationContext, serviceIntent)
    }

    fun onNewIntent(intent: Intent): NewIntentDecision {
        val newRoomToken = intent.getStringExtra(KEY_ROOM_TOKEN)
        val newUserId = intent.getLongExtra(KEY_INTERNAL_USER_ID, callViewModel.userId)
        val decision = when {
            callViewModel.isLeaving -> NewIntentDecision.IGNORE_LEAVING
            newRoomToken.isNullOrEmpty() -> NewIntentDecision.KEEP_CURRENT
            newRoomToken == callViewModel.roomToken && newUserId == callViewModel.userId ->
                NewIntentDecision.UPDATE_CURRENT_INTENT

            else -> NewIntentDecision.SWITCH_ROOM
        }
        Log.d(TAG, "onNewIntent: newRoomToken=$newRoomToken roomToken=${callViewModel.roomToken} newUserId=$newUserId")

        if (decision == NewIntentDecision.SWITCH_ROOM) {
            Log.d(TAG, "onNewIntent: call requested for another room, ending current call first")
            pendingCallIntent = Intent(intent)
            hangup(shutDownView = true, endCallForAll = false)
        }
        return decision
    }

    fun checkRecordingConsentAndInitiate() {
        val user = callViewModel.conversationUser ?: return
        val spreedCap = user.capabilities?.spreedCapability ?: run {
            callViewModel.uiEffects.tryEmit(CallUiEffect.InitiateCallEngine)
            return
        }
        when (CapabilitiesUtil.getRecordingConsentType(spreedCap)) {
            CapabilitiesUtil.RECORDING_CONSENT_NOT_REQUIRED ->
                callViewModel.uiEffects.tryEmit(CallUiEffect.InitiateCallEngine)

            CapabilitiesUtil.RECORDING_CONSENT_REQUIRED ->
                callViewModel.showRecordingConsentDialog.value = true

            CapabilitiesUtil.RECORDING_CONSENT_DEPEND_ON_CONVERSATION -> {
                val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, 1))
                recordingConsentDisposable?.dispose()
                ncApi.getRoom(
                    callViewModel.credentials,
                    ApiUtils.getUrlForRoom(apiVersion, callViewModel.baseUrl, callViewModel.roomToken)
                )
                    .retry(API_RETRIES)
                    .subscribeOn(Schedulers.io())
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(object : Observer<RoomOverall> {
                        override fun onSubscribe(d: Disposable) {
                            recordingConsentDisposable = d
                        }

                        override fun onNext(roomOverall: RoomOverall) {
                            val conversation = roomOverall.ocs?.data
                            callViewModel.currentConversation.value = conversation
                            callViewModel.showRecordingConsentDialog.value =
                                conversation?.recordingConsentRequired == 1
                            updateScreenSharePermission()
                            if (conversation?.recordingConsentRequired != 1) {
                                callViewModel.uiEffects.tryEmit(CallUiEffect.InitiateCallEngine)
                            }
                        }

                        override fun onError(e: Throwable) {
                            Log.e(TAG, "Failed to get room for recording consent", e)
                            callViewModel.uiEffects.tryEmit(
                                CallUiEffect.ShowErrorSnackbar(R.string.nc_common_error_sorry)
                            )
                        }

                        override fun onComplete() {
                            // unused
                        }
                    })
            }
        }
    }

    fun onRecordingConsentDecision(accepted: Boolean) {
        callViewModel.recordingConsentGiven = accepted
        callViewModel.showRecordingConsentDialog.value = false
        if (accepted) {
            callViewModel.uiEffects.tryEmit(CallUiEffect.InitiateCallEngine)
        } else {
            hangup(shutDownView = true, endCallForAll = false)
        }
    }

    fun onConversationUpdated(conversation: ConversationDto) {
        callViewModel.currentConversation.value = conversation
        if (conversation.sessionId.isNotEmpty()) {
            callViewModel.callSession = conversation.sessionId
        }
        callViewModel.recordingState = conversation.callRecording
        updateScreenSharePermission()
        val holder = ApplicationWideCurrentRoomHolder.getInstance()
        holder.userInRoom = callViewModel.conversationUser
        holder.session = conversation.sessionId
        holder.currentRoomToken = conversation.token
        holder.callStartTime = conversation.callStartTime
    }

    fun onRoomJoinFailed(): Boolean {
        if (!callViewModel.canRefreshRoomSession) {
            return false
        }
        val nextAttempt = callViewModel.roomJoinRefreshes + 1
        Log.d(
            TAG,
            "Refreshing the room session and retrying the join ($nextAttempt/${CallViewModel.MAX_ROOM_JOIN_REFRESHES})"
        )
        callViewModel.roomJoinRefreshes = nextAttempt
        callViewModel.callSession = ""
        ApplicationWideCurrentRoomHolder.getInstance().session = ""
        return true
    }

    fun transitionCallStatus(newStatus: CallStatus) {
        if (!callViewModel.transitionTo(newStatus)) {
            return
        }
        syncRemoteAudioPlayout()
        when (newStatus) {
            CallStatus.CONNECTING -> {
                isCallingSoundRequested = true
                maybeStartCallingSound()
            }

            CallStatus.JOINED,
            CallStatus.IN_CONVERSATION -> {
                val roomToken = callViewModel.roomToken
                val isVoiceOnlyCall = callViewModel.isVoiceOnlyCall
                val onDisconnect: () -> Unit = {
                    handler.post {
                        if (!callViewModel.isLeaving) {
                            hangup(
                                shutDownView = true,
                                endCallForAll = callViewModel.resolveEndCallForAll(HangupTrigger.TELECOM)
                            )
                        }
                    }
                }
                if (!telecomManager.hasActiveCall(roomToken)) {
                    telecomManager.addOutgoingCall(
                        displayName = callViewModel.conversationName.value
                            .ifBlank { getString(R.string.nc_app_product_name) },
                        roomToken = roomToken,
                        isVideo = !isVoiceOnlyCall,
                        onDisconnectCall = onDisconnect
                    )
                } else {
                    telecomManager.setCallActive(
                        roomToken,
                        isVideo = !isVoiceOnlyCall,
                        onDisconnectCall = onDisconnect
                    )
                }
                if (newStatus == CallStatus.IN_CONVERSATION) {
                    isCallingSoundRequested = false
                    releaseCallingSound()
                }
            }

            CallStatus.RECONNECTING,
            CallStatus.PUBLISHER_FAILED,
            CallStatus.OFFLINE,
            CallStatus.LEAVING -> {
                isCallingSoundRequested = false
                releaseCallingSound()
            }

            CallStatus.CALLING_TIMEOUT -> {
                hangup(shutDownView = false, endCallForAll = false)
                telecomManager.endCurrentCall(callViewModel.roomToken)
            }
        }
    }

    @SuppressLint("CheckResult")
    fun hangup(shutDownView: Boolean = true, endCallForAll: Boolean = false, switchToRoomToken: String = "") {
        Log.d(TAG, "hangup! shutDownView=$shutDownView, endCallForAll=$endCallForAll")
        if (shutDownView && callViewModel.isLeaving) return
        recordingConsentDisposable?.dispose()
        recordingConsentDisposable = null
        if (shutDownView) callViewModel.transitionTo(CallStatus.LEAVING)
        callViewModel.joinRoomInitiated = false
        isCallingSoundRequested = false
        releaseCallingSound()

        val user = callViewModel.conversationUser
        val roomToken = callViewModel.roomToken
        val finishEffect: CallUiEffect? = when {
            user == null || roomToken.isEmpty() ->
                if (shutDownView) CallUiEffect.FinishAndRemoveTask() else null

            pendingCallIntent != null ->
                CallUiEffect.FinishAndRemoveTask(pendingCallIntent.also { pendingCallIntent = null })

            callViewModel.currentConversation.value?.let { ConversationModel.mapToConversationModel(it, user) }
                ?.checkIfVoiceRoom() == true -> CallUiEffect.OpenConversationListAndFinish(callViewModel.userId)

            switchToRoomToken.isNotEmpty() ->
                CallUiEffect.SwitchToBreakoutChatAndFinish(
                    callViewModel.userId,
                    switchToRoomToken,
                    callViewModel.isVoiceOnlyCall
                )

            shutDownView -> CallUiEffect.FinishAndRemoveTask()
            else -> null
        }
        val willFinish = shutDownView || finishEffect != null

        callViewModel.uiEffects.tryEmit(CallUiEffect.TeardownCallEngine(willFinish))

        val wrappersToDispose = synchronized(remoteAudioPlayoutLock) {
            peerConnectionWrapperList.toList().also { peerConnectionWrapperList.clear() }
        }

        if (willFinish) {
            stopCallAudio()
        }
        ApplicationWideCurrentRoomHolder.getInstance().apply {
            isInCall = false
            isDialing = false
            callStartTime = null
        }

        if (willFinish) {
            handler.removeCallbacksAndMessages(null)
            setOrientationListenerEnabled(false)
            orientationEventListener = null
            isCallStarted = false
            isScreenSharing = false
            webRtcEngineStarted = false
            webRtcInitLatch = null
            signalingScreenSharePermission = null
            callViewModel.isForegroundServiceActive = false
            callViewModel.isWebRtcReady.value = false
            callViewModel.isLocalVideoEnabled.value = false
            callViewModel.isPushToTalkActive.value = false
            callViewModel.isBackgroundBlurEnabled.value = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            telecomManager.endCurrentCall(roomToken)
        }

        if (user == null || roomToken.isEmpty()) {
            Log.w(TAG, "hangup: session not initialized, skipping network calls")
        } else {
            val apiVersion = ApiUtils.getCallApiVersion(user, intArrayOf(ApiUtils.API_V4, 1))
            val endCall: Boolean? = if (endCallForAll) true else null
            ncApi.leaveCall(
                callViewModel.credentials,
                ApiUtils.getUrlForCall(apiVersion, callViewModel.baseUrl, roomToken),
                endCall
            )
                .subscribeOn(Schedulers.io())
                .subscribe({}, { e -> Log.w(TAG, "Something went wrong when leaving the call", e) })
        }

        if (finishEffect != null) {
            callViewModel.uiEffects.tryEmit(finishEffect)
        } else if (callViewModel.isReconnecting) {
            callViewModel.uiEffects.tryEmit(CallUiEffect.InitiateCallEngine)
        }

        if (willFinish) {
            val teardownGeneration = ++engineGeneration
            engineExecutor.execute {
                disposeWebRtcOnEngineThread(
                    wrappersToDispose = wrappersToDispose,
                    fullShutdown = true,
                    isReconnecting = false
                )
                handler.post {
                    if (engineGeneration == teardownGeneration) {
                        stopSelf()
                    }
                }
            }
        } else {
            val isReconnecting = callViewModel.isReconnecting
            engineExecutor.execute {
                disposeWebRtcOnEngineThread(
                    wrappersToDispose = wrappersToDispose,
                    fullShutdown = false,
                    isReconnecting = isReconnecting
                )
            }
        }
    }

    @SuppressLint("ForegroundServiceType")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand called")
        return when (intent?.action) {
            ACTION_END_CALL -> {
                hangup(
                    shutDownView = true,
                    endCallForAll = callViewModel.resolveEndCallForAll(HangupTrigger.NOTIFICATION)
                )
                START_NOT_STICKY
            }

            ACTION_END_UNATTACHED_CALL -> {
                endUnattachedCall(intent.getStringExtra(KEY_ROOM_TOKEN))
                if (!isCallStarted) {
                    stopSelf(startId)
                }
                START_NOT_STICKY
            }

            else -> {
                isCallStarted = true
                callViewModel.isForegroundServiceActive = true
                handler.removeCallbacksAndMessages(null)
                val callExtras = intent?.getBundleExtra(EXTRA_CALL_INTENT_EXTRAS) ?: currentCallExtras
                currentCallExtras = callExtras
                conversationAvatarBitmap = null
                startForegroundNotification(callViewModel.conversationName.value, callExtras)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val roomToken = callViewModel.roomToken
                    if (roomToken.isNotBlank()) {
                        val baseUrl = callViewModel.baseUrl
                        val credentials = callViewModel.credentials
                        val isOneToOne = callViewModel.isOneToOneConversation
                        ioScope.launch {
                            val bitmap = NotificationUtils.loadConversationAvatarBitmapSync(
                                baseUrl,
                                roomToken,
                                credentials,
                                applicationContext,
                                isOneToOne
                            )
                            if (bitmap != null) {
                                conversationAvatarBitmap = bitmap
                                withContext(Dispatchers.Main) {
                                    if (isCallStarted && isCallStyleAllowed) {
                                        notifyOngoingCall(callViewModel.conversationName.value)
                                    }
                                }
                            }
                        }
                    }
                    handler.postDelayed(
                        object : Runnable {
                            override fun run() {
                                if (!isCallStarted) return
                                val startTime = ApplicationWideCurrentRoomHolder.getInstance().callStartTime
                                if (startTime != null && startTime > 0) {
                                    if (isCallStyleAllowed) notifyOngoingCall(callViewModel.conversationName.value)
                                    return
                                }
                                handler.postDelayed(this, CALL_DURATION_UPDATE_INTERVAL)
                            }
                        },
                        CALL_DURATION_UPDATE_INTERVAL
                    )
                }
                START_STICKY
            }
        }
    }

    @SuppressLint("ForegroundServiceType")
    private fun startForegroundNotification(conversationName: String?, callExtras: Bundle?) {
        val notification = buildNotification(conversationName, callExtras)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            var serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            }
            val isVoiceOnly = callExtras?.getBoolean(KEY_CALL_VOICE_ONLY, false) ?: callViewModel.isVoiceOnlyCall
            val canPublishVideo = callExtras?.getBoolean(
                KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO,
                false
            ) ?: callViewModel.canPublishVideoStream
            val hasCameraPerm = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            if (!isVoiceOnly && canPublishVideo && hasCameraPerm) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            if (isScreenSharing) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            startForeground(NOTIFICATION_ID, notification, serviceType)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        notifyOngoingCall(conversationName)
    }

    @SuppressLint("ForegroundServiceType")
    private fun updateScreenSharingForegroundType(enabled: Boolean): Boolean {
        val result = when {
            !isCallStarted -> {
                Log.w(TAG, "Ignoring screen sharing update without an ongoing call")
                false
            }

            !enabled && !isScreenSharing -> true
            else -> {
                isScreenSharing = enabled
                val onFailure: (Exception) -> Boolean = { e ->
                    Log.e(TAG, "Failed to update foreground service type for screen sharing", e)
                    isScreenSharing = false
                    notifyOngoingCall(callViewModel.conversationName.value)
                    false
                }
                try {
                    startForegroundNotification(callViewModel.conversationName.value, currentCallExtras)
                    true
                } catch (e: SecurityException) {
                    onFailure(e)
                } catch (e: IllegalStateException) {
                    // Reconfiguring the foreground service while in background may not be allowed, which throws a
                    // ForegroundServiceStartNotAllowedException (an IllegalStateException), not a SecurityException.
                    onFailure(e)
                }
            }
        }
        return result
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy called")
        recordingConsentDisposable?.dispose()
        recordingConsentDisposable = null
        handler.removeCallbacksAndMessages(null)
        setOrientationListenerEnabled(false)
        orientationEventListener = null
        telecomObserverJob?.cancel()
        telecomObserverJob = null
        pendingTelecomMute = null
        screenShareSignalingHost = null
        stopCallAudio()

        val remainingWrappers = synchronized(remoteAudioPlayoutLock) {
            peerConnectionWrapperList.toList().also { peerConnectionWrapperList.clear() }
        }
        val hasActiveMedia = localScreenShareController.isSharing ||
            localScreenShareController.isPending ||
            localStream != null ||
            videoCapturer != null ||
            audioSource != null
        if (webRtcEngineStarted || remainingWrappers.isNotEmpty() || hasActiveMedia) {
            webRtcEngineStarted = false
            webRtcInitLatch = null
            engineExecutor.execute {
                disposeWebRtcOnEngineThread(
                    wrappersToDispose = remainingWrappers,
                    fullShutdown = true,
                    isReconnecting = false
                )
            }
        }
        (engineExecutor as? ExecutorService)?.shutdown()

        callViewModel.onCleared()
        serviceScope.cancel()
        ioScope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun applyTelecomMute(muted: Boolean) {
        // microphoneOn == muted means the microphone state differs from Telecom's
        if (callViewModel.canPublishAudioStream && hasMicPermission() && callViewModel.microphoneOn.value == muted) {
            Log.d(TAG, "Applying mute state from Telecom: muted=$muted")
            // not saved as default for later calls: the user didn't mute in the app
            toggleMicrophone(saveAsDefault = false)
        }
    }

    private fun applyMicrophoneEnabled(enable: Boolean) {
        if (enable && ::telecomManager.isInitialized && telecomManager.isMuted.value == true) {
            telecomMuteSync.onSystemMicrophoneUnmutedByApp(clockMillis())
            audioManager?.unmuteSystemMicrophone()
        }
        engineExecutor.execute {
            localAudioTrack?.setEnabled(enable)
            localCallParticipantModel.isAudioEnabled = enable
        }
    }

    private fun applyLocalVideoEnabled(enable: Boolean, clearBlur: Boolean) {
        handler.post { setOrientationListenerEnabled(enable) }
        engineExecutor.execute {
            if (clearBlur) {
                videoSource?.setVideoProcessor(null)
            }
            if (enable) {
                startVideoCaptureOnEngineThread(isPortrait = true)
            } else {
                videoCapturer?.let { capturer ->
                    try {
                        capturer.stopCapture()
                    } catch (e: InterruptedException) {
                        Log.d(TAG, "Failed to stop capturing video while sensor is near the ear", e)
                    }
                }
            }
            localVideoTrack?.setEnabled(enable)
            localCallParticipantModel.isVideoEnabled = enable
        }
    }

    private fun startVideoCaptureOnEngineThread(isPortrait: Boolean) {
        val capturer = videoCapturer ?: return
        val (width, height) = if (isPortrait) {
            WIDTH_4_TO_3_RATIO to HEIGHT_4_TO_3_RATIO
        } else {
            WIDTH_16_TO_9_RATIO to HEIGHT_16_TO_9_RATIO
        }
        try {
            capturer.stopCapture()
        } catch (e: InterruptedException) {
            Log.d(TAG, "Failed to stop capturing before restarting video capture", e)
        }
        capturer.startCapture(width, height, FRAME_RATE)
    }

    private fun setOrientationListenerEnabled(enabled: Boolean) {
        if (!enabled) {
            orientationEventListener?.disable()
            lastAspectRatio = ""
            return
        }
        val listener = orientationEventListener ?: object : OrientationEventListener(applicationContext) {
            override fun onOrientationChanged(orientation: Int) {
                if (!callViewModel.isLocalVideoEnabled.value) {
                    return
                }
                when (orientation) {
                    in ANGLE_0..ANGLE_PORTRAIT_RIGHT_THRESHOLD,
                    in ANGLE_PORTRAIT_LEFT_THRESHOLD..ANGLE_FULL -> {
                        if (lastAspectRatio != RATIO_4_TO_3) {
                            lastAspectRatio = RATIO_4_TO_3
                            engineExecutor.execute {
                                if (callViewModel.isLocalVideoEnabled.value) {
                                    startVideoCaptureOnEngineThread(isPortrait = true)
                                }
                            }
                        }
                    }

                    in ANGLE_LANDSCAPE_RIGHT_THRESHOLD_MIN..ANGLE_LANDSCAPE_RIGHT_THRESHOLD_MAX,
                    in ANGLE_LANDSCAPE_LEFT_THRESHOLD_MIN..ANGLE_LANDSCAPE_LEFT_THRESHOLD_MAX -> {
                        if (lastAspectRatio != RATIO_16_TO_9) {
                            lastAspectRatio = RATIO_16_TO_9
                            engineExecutor.execute {
                                if (callViewModel.isLocalVideoEnabled.value) {
                                    startVideoCaptureOnEngineThread(isPortrait = false)
                                }
                            }
                        }
                    }
                }
            }
        }.also { orientationEventListener = it }
        listener.enable()
    }

    private fun disposeWebRtcOnEngineThread(
        wrappersToDispose: List<PeerConnectionWrapper>,
        fullShutdown: Boolean,
        isReconnecting: Boolean
    ) {
        if (fullShutdown || !isReconnecting) {
            if (localScreenShareController.isSharing || localScreenShareController.isPending) {
                localScreenShareController.stop()
            }
        } else if (localScreenShareController.isSharing) {
            localScreenShareController.suspend()
        }

        if (!fullShutdown) {
            wrappersToDispose.forEach { it.removePeerConnection() }
            return
        }

        isMicInputAudioThreadRunning = false
        micInputAudioRecordThread?.interrupt()
        micInputAudioRecordThread = null
        micInputAudioRecorder?.let { recorder ->
            try {
                if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                    recorder.stop()
                }
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Failed to stop mic input AudioRecord", e)
            }
            recorder.release()
            micInputAudioRecorder = null
        }

        wrappersToDispose.forEach { it.removePeerConnection() }

        videoSource?.setVideoProcessor(null)
        videoCapturer?.let { capturer ->
            try {
                capturer.stopCapture()
            } catch (e: InterruptedException) {
                Log.e(TAG, "Failed to stop capturing while hanging up", e)
            }
            capturer.dispose()
            videoCapturer = null
        }

        audioSource?.dispose()
        audioSource = null
        localStream?.let { stream ->
            stream.dispose()
            localStream = null
            Log.d(TAG, "Disposed localStream")
        }
        videoSource = null
        surfaceTextureHelper = null
        peerConnectionFactory = null
        screenSharePeerConnectionFactory = null
        localAudioTrack = null
        localVideoTrack = null
        rootEglBase = null
        cameraEnumerator = null
        iceServers.clear()
    }

    private fun keyRingsFor(
        callEncryption: CallEncryption?,
        isMCUPublisher: Boolean,
        hasMCU: Boolean,
        sessionId: String?
    ): Pair<FrameKeyRing?, FrameKeyRing?> {
        val encryption = callEncryption ?: return null to null
        return when {
            isMCUPublisher -> encryption.ownKeyRing to null
            hasMCU && sessionId != null -> null to encryption.keyRing(sessionId)
            else -> null to null
        }
    }

    private fun syncRemoteAudioPlayout() {
        val enabled = callViewModel.isRemoteAudioPlayoutAllowed
        synchronized(remoteAudioPlayoutLock) {
            remoteAudioPlayoutEnabled = enabled
            peerConnectionWrapperList.forEach { it.setRemoteAudioPlayoutEnabled(enabled) }
        }
    }

    private fun publishAudioState(
        currentDevice: AudioDevice = audioManager?.currentAudioDevice ?: AudioDevice.NONE,
        availableDevices: Set<AudioDevice> = audioManager?.audioDevices ?: emptySet()
    ) {
        val deviceForUi = audioManager?.audioDeviceForUi ?: currentDevice
        callViewModel.audio.value = CallAudioUiState(
            currentDevice = currentDevice,
            deviceForUi = deviceForUi,
            availableDevices = availableDevices,
            isAudioRouteReady = audioRouteReady,
            isAudioRouteReadyTimedOut = audioRouteReadyTimedOut
        )
        syncRemoteAudioPlayout()
    }

    private fun cancelAudioRouteReadyTimeout() {
        handler.removeCallbacks(audioRouteReadyTimeoutRunnable)
        audioRouteReadyTimeoutScheduled = false
        audioRouteReadyTimedOut = false
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun maybeStartCallingSound() {
        if (!isCallingSoundRequested || mediaPlayer != null || audioManager?.isAudioRouteReady != true) {
            return
        }
        val ringtoneUri: Uri? = if (callViewModel.isIncomingCallFromNotification) {
            if (::appPreferences.isInitialized) getCallRingtoneUri(applicationContext, appPreferences) else null
        } else {
            ("android.resource://" + applicationContext.packageName + "/raw/tr110_1_kap8_3_freiton1").toUri()
        }
        if (ringtoneUri != null) {
            val player = MediaPlayer()
            mediaPlayer = player
            try {
                player.setDataSource(applicationContext, ringtoneUri)
                val audioAttributes = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .build()
                player.setAudioAttributes(audioAttributes)
                player.setOnPreparedListener { preparedPlayer ->
                    if (mediaPlayer === preparedPlayer &&
                        isCallingSoundRequested &&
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

    private fun releaseCallingSound() {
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

    /**
     * Posts the ongoing call notification, preferring CallStyle on API 31+.
     *
     * startForeground() always uses the standard notification built by [buildNotification], and CallStyle is
     * applied afterwards with notify() so a device rejection throws synchronously instead of crashing asynchronously.
     */
    private fun notifyOngoingCall(conversationName: String?) {
        val notificationManager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isCallStyleAllowed) {
            try {
                val title = ongoingCallTitle(conversationName)
                val callerIcon = conversationAvatarBitmap?.let { Icon.createWithBitmap(it) }
                    ?: Icon.createWithResource(this, R.drawable.ic_call_white_24dp)
                val caller = Person.Builder().setName(title).setIcon(callerIcon).setImportant(true).build()
                val hangupPendingIntent = PendingIntent.getBroadcast(
                    this,
                    0,
                    Intent(this, EndCallReceiver::class.java).setAction(END_CALL_ACTION),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val callStyle = Notification.CallStyle.forOngoingCall(caller, hangupPendingIntent)
                val channelId = NotificationUtils.NotificationChannels.NOTIFICATION_CHANNEL_CALLS_ONGOING_V1.name
                val callStartTime = ApplicationWideCurrentRoomHolder.getInstance().callStartTime
                val notification = Notification.Builder(this, channelId)
                    .setStyle(callStyle)
                    .setSmallIcon(ongoingCallSmallIcon)
                    .setContentIntent(createContentIntent(currentCallExtras))
                    .setOngoing(true)
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                    .setShowWhen(false)
                    .setOnlyAlertOnce(true)
                    .also { builder ->
                        if (callStartTime != null && callStartTime > 0) {
                            builder.setWhen(callStartTime)
                            builder.setShowWhen(true)
                        }
                        if (isScreenSharing) {
                            builder.setContentText(getString(R.string.nc_call_ongoing_notification_screen_sharing))
                        }
                    }
                    .build()
                notificationManager.notify(NOTIFICATION_ID, notification)
                return
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "CallStyle notification was rejected, using standard notification instead", e)
                isCallStyleAllowed = false
            }
        }
        notificationManager.notify(NOTIFICATION_ID, buildNotification(conversationName, currentCallExtras))
    }

    private fun buildNotification(conversationName: String?, callExtras: Bundle?): Notification {
        val channelId = NotificationUtils.NotificationChannels.NOTIFICATION_CHANNEL_CALLS_ONGOING_V1.name
        NextcloudTalkApplication.sharedApplication?.let {
            NotificationUtils.registerNotificationChannels(applicationContext, it.appPreferences)
        }

        val pendingIntent = createContentIntent(callExtras)
        val endCallPendingIntent = PendingIntent.getBroadcast(
            this,
            1,
            Intent(this, EndCallReceiver::class.java).apply {
                action = END_CALL_ACTION
                callExtras?.let { putExtras(Bundle(it)) }
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val returnToCallAction = NotificationCompat.Action.Builder(
            R.drawable.ic_call_white_24dp,
            getString(R.string.nc_call_ongoing_notification_return_action),
            pendingIntent
        ).build()

        val endCallAction = NotificationCompat.Action.Builder(
            R.drawable.ic_baseline_close_24,
            getString(R.string.nc_call_ongoing_notification_end_action),
            endCallPendingIntent
        ).build()

        return NotificationCompat.Builder(this, channelId)
            .setContentTitle(ongoingCallTitle(conversationName))
            .setContentText(
                if (isScreenSharing) {
                    getString(R.string.nc_call_ongoing_notification_screen_sharing)
                } else {
                    getString(R.string.nc_call_ongoing_notification_content)
                }
            )
            .setSmallIcon(ongoingCallSmallIcon)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .addAction(returnToCallAction)
            .addAction(endCallAction)
            .setAutoCancel(false)
            .build()
    }

    private val ongoingCallSmallIcon: Int
        get() = if (isScreenSharing) R.drawable.ic_screen_share_white_24dp else R.drawable.ic_call_white_24dp

    private fun createContentIntent(callExtras: Bundle?): PendingIntent {
        val intent = Intent(this, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            callExtras?.let { putExtras(Bundle(it)) }
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private val TAG = CallForegroundService::class.java.simpleName
        private const val NOTIFICATION_ID = 47001
        private const val API_RETRIES = 3L
        private const val EXTRA_CALL_INTENT_EXTRAS = "extra_call_intent_extras"
        private const val CALL_DURATION_UPDATE_INTERVAL = 1000L
        private const val ACTION_START_FOREGROUND = "action_start_foreground"
        private const val WEBRTC_INIT_TIMEOUT_SECONDS = 5L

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
        const val AUDIO_ROUTE_READY_TIMEOUT_MS: Long = 10_000L

        internal const val ACTION_END_CALL = "action_end_call"
        internal const val ACTION_END_UNATTACHED_CALL = "action_end_unattached_call"
    }
}
