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
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ResultReceiver
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import autodagger.AutoInjector
import com.nextcloud.talk.R
import com.nextcloud.talk.activities.CallActivity
import com.nextcloud.talk.activities.CallStatus
import com.nextcloud.talk.api.NcApi
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.call.TelecomManager
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.conversations.ConversationDto
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.models.json.conversations.RoomOverall
import com.nextcloud.talk.receivers.EndCallReceiver
import com.nextcloud.talk.receivers.EndCallReceiver.Companion.END_CALL_ACTION
import com.nextcloud.talk.users.UserManager
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.ConversationUtils
import com.nextcloud.talk.utils.ConversationUtils.checkIfVoiceRoom
import com.nextcloud.talk.utils.NotificationUtils
import com.nextcloud.talk.utils.ParticipantPermissions
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CALL_VOICE_ONLY
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_INTERNAL_USER_ID
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import com.nextcloud.talk.utils.singletons.ApplicationWideCurrentRoomHolder
import io.reactivex.Observer
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private fun Context.ongoingCallTitle(conversationName: String?): String =
    conversationName?.takeIf { it.isNotBlank() } ?: getString(R.string.nc_call_ongoing_notification_default_title)

@AutoInjector(NextcloudTalkApplication::class)
class CallForegroundService : Service() {

    @Inject
    lateinit var ncApi: NcApi

    @Inject
    lateinit var userManager: UserManager

    @Inject
    lateinit var telecomManager: TelecomManager

    inner class LocalBinder : Binder() {
        fun getService(): CallForegroundService = this@CallForegroundService
    }

    private val localBinder = LocalBinder()
    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal val session = CallSessionStateHolder(
        scope = serviceScope,
        onTimeoutReached = {
            hangup(shutDownView = false, endCallForAll = false)
            // Nobody answered: the call is over for Telecom while the timeout screen stays open.
            telecomManager.endCurrentCall(uiState.value.roomToken)
        }
    )

    private val _uiEffects = MutableSharedFlow<CallUiEffect>(extraBufferCapacity = EFFECTS_BUFFER_CAPACITY)
    val uiEffects: SharedFlow<CallUiEffect> = _uiEffects.asSharedFlow()
    val uiState: StateFlow<CallUiState> = session.uiState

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
        currentCallExtras = Bundle(extras)
        pendingCallIntent = null

        val credentials = ApiUtils.getCredentials(user.username, user.token) ?: ""
        val initialState = CallUiState.fromExtras(extras = extras, user = user, credentials = credentials)
        session.attachSession(initialState)

        if (initialState.isIncomingCallFromNotification) {
            // before cancelling the notification below, which would otherwise read as the ring being withdrawn
            telecomManager.markIncomingCallAnswered(initialState.roomToken)
        }
        if (initialState.notificationId != 0) {
            NotificationUtils.markCallNotificationHandledByUser(initialState.notificationId)
            NotificationManagerCompat.from(this).cancel(initialState.notificationId)
        }

        if (!user.current) {
            ioScope.launch { userManager.setUserAsActive(user) }
        }

        _uiEffects.tryEmit(CallUiEffect.RequestCallingSound)
    }

    fun promoteToForeground(callIntentExtras: Bundle?) {
        currentCallExtras = callIntentExtras?.let { Bundle(it) } ?: currentCallExtras
        session.update { it.copy(isForegroundServiceActive = true) }
        val serviceIntent = Intent(applicationContext, CallForegroundService::class.java).apply {
            action = ACTION_START_FOREGROUND
            currentCallExtras?.let { putExtra(EXTRA_CALL_INTENT_EXTRAS, Bundle(it)) }
        }
        ContextCompat.startForegroundService(applicationContext, serviceIntent)
    }

    fun onNewIntent(intent: Intent): NewIntentDecision {
        val state = uiState.value
        val newRoomToken = intent.getStringExtra(KEY_ROOM_TOKEN)
        val newUserId = intent.getLongExtra(KEY_INTERNAL_USER_ID, state.userId)
        val decision = state.resolveNewIntent(newRoomToken, newUserId)
        Log.d(TAG, "onNewIntent: newRoomToken=$newRoomToken roomToken=${state.roomToken} newUserId=$newUserId")

        if (decision == NewIntentDecision.SWITCH_ROOM) {
            Log.d(TAG, "onNewIntent: call requested for another room, ending current call first")
            pendingCallIntent = Intent(intent)
            hangup(shutDownView = true, endCallForAll = false)
        }
        return decision
    }

    fun checkRecordingConsentAndInitiate() {
        val state = uiState.value
        val user = state.conversationUser ?: return
        val spreedCap = user.capabilities?.spreedCapability ?: run {
            _uiEffects.tryEmit(CallUiEffect.InitiateCallEngine)
            return
        }
        when (CapabilitiesUtil.getRecordingConsentType(spreedCap)) {
            CapabilitiesUtil.RECORDING_CONSENT_NOT_REQUIRED ->
                _uiEffects.tryEmit(CallUiEffect.InitiateCallEngine)

            CapabilitiesUtil.RECORDING_CONSENT_REQUIRED ->
                session.update { it.copy(showRecordingConsentDialog = true) }

            CapabilitiesUtil.RECORDING_CONSENT_DEPEND_ON_CONVERSATION -> {
                val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, 1))
                recordingConsentDisposable?.dispose()
                ncApi.getRoom(state.credentials, ApiUtils.getUrlForRoom(apiVersion, state.baseUrl, state.roomToken))
                    .retry(API_RETRIES)
                    .subscribeOn(Schedulers.io())
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(object : Observer<RoomOverall> {
                        override fun onSubscribe(d: Disposable) {
                            recordingConsentDisposable = d
                        }

                        override fun onNext(roomOverall: RoomOverall) {
                            val conversation = roomOverall.ocs?.data
                            session.update {
                                it.copy(
                                    currentConversation = conversation,
                                    showRecordingConsentDialog = conversation?.recordingConsentRequired == 1
                                )
                            }
                            if (conversation?.recordingConsentRequired != 1) {
                                _uiEffects.tryEmit(CallUiEffect.InitiateCallEngine)
                            }
                        }

                        override fun onError(e: Throwable) {
                            Log.e(TAG, "Failed to get room for recording consent", e)
                            _uiEffects.tryEmit(CallUiEffect.ShowErrorSnackbar(R.string.nc_common_error_sorry))
                        }

                        override fun onComplete() {
                            // unused
                        }
                    })
            }
        }
    }

    fun onRecordingConsentDecision(accepted: Boolean) {
        session.update { it.copy(recordingConsentGiven = accepted, showRecordingConsentDialog = false) }
        if (accepted) {
            _uiEffects.tryEmit(CallUiEffect.InitiateCallEngine)
        } else {
            hangup(shutDownView = true, endCallForAll = false)
        }
    }

    fun onConversationUpdated(conversation: ConversationDto) {
        val isOneToOne = conversation.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL
        session.update {
            val user = it.conversationUser
            val model = user?.let { ConversationModel.mapToConversationModel(conversation, user) }
            val permissions = model?.let { ParticipantPermissions(user.capabilities?.spreedCapability, model) }
            it.copy(
                currentConversation = conversation,
                callSession = conversation.sessionId.ifEmpty { it.callSession },
                recordingState = conversation.callRecording,
                // a call answered before the server told the conversation started with guessed values
                isOneToOneConversation = isOneToOne,
                isModerator = model?.let(ConversationUtils::isParticipantOwnerOrModerator) ?: it.isModerator,
                canPublishAudioStream = permissions?.canPublishAudio() ?: it.canPublishAudioStream,
                canPublishVideoStream = permissions?.canPublishVideo() ?: it.canPublishVideoStream
            )
        }
        val holder = ApplicationWideCurrentRoomHolder.getInstance()
        holder.userInRoom = uiState.value.conversationUser
        holder.session = conversation.sessionId
        holder.currentRoomToken = conversation.token
        holder.callStartTime = conversation.callStartTime
    }

    fun onRoomJoinFailed(): Boolean {
        val state = uiState.value
        if (!state.canRefreshRoomSession) {
            return false
        }
        val nextAttempt = state.roomJoinRefreshes + 1
        Log.d(
            TAG,
            "Refreshing the room session and retrying the join ($nextAttempt/${CallUiState.MAX_ROOM_JOIN_REFRESHES})"
        )
        session.update { it.copy(roomJoinRefreshes = nextAttempt, callSession = "") }
        ApplicationWideCurrentRoomHolder.getInstance().session = ""
        return true
    }

    fun transitionCallStatus(newStatus: CallStatus) {
        if (!session.transitionTo(newStatus)) {
            return
        }
        when (newStatus) {
            CallStatus.CONNECTING -> _uiEffects.tryEmit(CallUiEffect.RequestCallingSound)

            CallStatus.JOINED,
            CallStatus.IN_CONVERSATION -> {
                val state = uiState.value
                val onDisconnect: () -> Unit = {
                    handler.post {
                        if (!uiState.value.isLeaving) {
                            hangup(shutDownView = true, endCallForAll = false)
                        }
                    }
                }
                if (!telecomManager.hasActiveCall(state.roomToken)) {
                    telecomManager.addOutgoingCall(
                        displayName = state.conversationName.ifBlank { getString(R.string.nc_app_product_name) },
                        roomToken = state.roomToken,
                        isVideo = !state.isVoiceOnlyCall,
                        onDisconnectCall = onDisconnect
                    )
                } else {
                    telecomManager.setCallActive(
                        state.roomToken,
                        isVideo = !state.isVoiceOnlyCall,
                        onDisconnectCall = onDisconnect
                    )
                }
                if (newStatus == CallStatus.IN_CONVERSATION) {
                    _uiEffects.tryEmit(CallUiEffect.StopCallingSound)
                }
            }

            CallStatus.RECONNECTING,
            CallStatus.PUBLISHER_FAILED,
            CallStatus.OFFLINE,
            CallStatus.LEAVING -> _uiEffects.tryEmit(CallUiEffect.StopCallingSound)

            CallStatus.CALLING_TIMEOUT -> {
                hangup(shutDownView = false, endCallForAll = false)
                telecomManager.endCurrentCall(uiState.value.roomToken)
            }
        }
    }

    @SuppressLint("CheckResult")
    fun hangup(shutDownView: Boolean = true, endCallForAll: Boolean = false, switchToRoomToken: String = "") {
        Log.d(TAG, "hangup! shutDownView=$shutDownView, endCallForAll=$endCallForAll")
        if (shutDownView && uiState.value.isLeaving) return
        recordingConsentDisposable?.dispose()
        recordingConsentDisposable = null
        if (shutDownView) session.transitionTo(CallStatus.LEAVING)
        session.update { it.copy(joinRoomInitiated = false) }
        _uiEffects.tryEmit(CallUiEffect.StopCallingSound)
        _uiEffects.tryEmit(CallUiEffect.TeardownCallEngine(shutDownView))
        ApplicationWideCurrentRoomHolder.getInstance().apply {
            isInCall = false
            isDialing = false
            callStartTime = null
        }

        val state = uiState.value
        if (shutDownView) {
            handler.removeCallbacksAndMessages(null)
            isCallStarted = false
            isScreenSharing = false
            session.update { it.copy(isForegroundServiceActive = false) }
            stopForeground(STOP_FOREGROUND_REMOVE)
            telecomManager.endCurrentCall(state.roomToken)
        }

        val user = state.conversationUser
        if (user == null || state.roomToken.isEmpty()) {
            Log.w(TAG, "hangup: session not initialized, skipping network calls")
            if (shutDownView) {
                _uiEffects.tryEmit(CallUiEffect.FinishAndRemoveTask())
                stopSelf()
            }
            return
        }

        val apiVersion = ApiUtils.getCallApiVersion(user, intArrayOf(ApiUtils.API_V4, 1))
        val endCall: Boolean? = if (endCallForAll) true else null
        ncApi.leaveCall(state.credentials, ApiUtils.getUrlForCall(apiVersion, state.baseUrl, state.roomToken), endCall)
            .subscribeOn(Schedulers.io())
            .subscribe({}, { e -> Log.w(TAG, "Something went wrong when leaving the call", e) })

        val finishEffect: CallUiEffect? = when {
            pendingCallIntent != null ->
                CallUiEffect.FinishAndRemoveTask(pendingCallIntent.also { pendingCallIntent = null })

            state.currentConversation?.let { ConversationModel.mapToConversationModel(it, user) }
                ?.checkIfVoiceRoom() == true -> CallUiEffect.OpenConversationListAndFinish(state.userId)

            switchToRoomToken.isNotEmpty() ->
                CallUiEffect.SwitchToBreakoutChatAndFinish(state.userId, switchToRoomToken, state.isVoiceOnlyCall)

            shutDownView -> CallUiEffect.FinishAndRemoveTask()
            else -> null
        }

        if (finishEffect != null) {
            if (!shutDownView) {
                // The call screen closes, so the call is over for Telecom and the ongoing call notification too
                stopForeground(STOP_FOREGROUND_REMOVE)
                telecomManager.endCurrentCall(state.roomToken)
            }
            _uiEffects.tryEmit(finishEffect)
            stopSelf()
        } else if (state.isReconnecting) {
            _uiEffects.tryEmit(CallUiEffect.InitiateCallEngine)
        }
    }

    @SuppressLint("ForegroundServiceType")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand called")
        return when (val action = intent?.action) {
            ACTION_END_CALL -> {
                hangup(
                    shutDownView = true,
                    endCallForAll = uiState.value.resolveEndCallForAll(HangupTrigger.NOTIFICATION)
                )
                START_NOT_STICKY
            }

            ACTION_START_SCREEN_SHARING,
            ACTION_STOP_SCREEN_SHARING -> setScreenSharing(
                enabled = action == ACTION_START_SCREEN_SHARING,
                resultReceiver = IntentCompat.getParcelableExtra(
                    intent,
                    EXTRA_RESULT_RECEIVER,
                    ResultReceiver::class.java
                ),
                startId = startId
            )

            else -> {
                isCallStarted = true
                session.update { it.copy(isForegroundServiceActive = true) }
                handler.removeCallbacksAndMessages(null)
                val callExtras = intent?.getBundleExtra(EXTRA_CALL_INTENT_EXTRAS) ?: currentCallExtras
                currentCallExtras = callExtras
                conversationAvatarBitmap = null
                startForegroundNotification(uiState.value.conversationName, callExtras)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val state = uiState.value
                    if (state.roomToken.isNotBlank()) {
                        ioScope.launch {
                            val bitmap = NotificationUtils.loadConversationAvatarBitmapSync(
                                state.baseUrl,
                                state.roomToken,
                                state.credentials,
                                applicationContext,
                                state.isOneToOneConversation
                            )
                            if (bitmap != null) {
                                conversationAvatarBitmap = bitmap
                                withContext(Dispatchers.Main) {
                                    if (isCallStarted && isCallStyleAllowed) {
                                        notifyOngoingCall(uiState.value.conversationName)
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
                                    if (isCallStyleAllowed) notifyOngoingCall(uiState.value.conversationName)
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
            val isVoiceOnly = callExtras?.getBoolean(KEY_CALL_VOICE_ONLY, false) ?: uiState.value.isVoiceOnlyCall
            val canPublishVideo = callExtras?.getBoolean(
                KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO,
                false
            ) ?: uiState.value.canPublishVideoStream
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
    private fun setScreenSharing(enabled: Boolean, resultReceiver: ResultReceiver?, startId: Int): Int {
        if (!isCallStarted) {
            Log.w(TAG, "Ignoring screen sharing action without an ongoing call")
            resultReceiver?.send(RESULT_SCREEN_SHARING_FAILED, null)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!enabled && !isScreenSharing) {
            return START_STICKY
        }
        isScreenSharing = enabled

        var resultCode = RESULT_SCREEN_SHARING_READY
        val onFailure: (Exception) -> Int = { e ->
            Log.e(TAG, "Failed to update foreground service type for screen sharing", e)
            isScreenSharing = false
            notifyOngoingCall(uiState.value.conversationName)
            RESULT_SCREEN_SHARING_FAILED
        }
        try {
            startForegroundNotification(uiState.value.conversationName, currentCallExtras)
        } catch (e: SecurityException) {
            resultCode = onFailure(e)
        } catch (e: IllegalStateException) {
            // Reconfiguring the foreground service while in background may not be allowed, which throws a
            // ForegroundServiceStartNotAllowedException (an IllegalStateException), not a SecurityException.
            resultCode = onFailure(e)
        }

        resultReceiver?.send(resultCode, null)
        return START_STICKY
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy called")
        recordingConsentDisposable?.dispose()
        recordingConsentDisposable = null
        handler.removeCallbacksAndMessages(null)
        session.clear()
        serviceScope.cancel()
        ioScope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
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
        private const val EFFECTS_BUFFER_CAPACITY = 16
        private const val EXTRA_CALL_INTENT_EXTRAS = "extra_call_intent_extras"
        private const val CALL_DURATION_UPDATE_INTERVAL = 1000L
        private const val ACTION_START_FOREGROUND = "action_start_foreground"

        internal const val ACTION_END_CALL = "action_end_call"
        internal const val ACTION_START_SCREEN_SHARING = "action_start_screen_sharing"
        internal const val ACTION_STOP_SCREEN_SHARING = "action_stop_screen_sharing"
        internal const val EXTRA_RESULT_RECEIVER = "extra_result_receiver"

        const val RESULT_SCREEN_SHARING_READY = 0
        const val RESULT_SCREEN_SHARING_FAILED = 1
    }
}
