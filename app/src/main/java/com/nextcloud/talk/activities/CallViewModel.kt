/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.activities

import android.content.Intent
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.talk.R
import com.nextcloud.talk.call.components.CallViewMode
import com.nextcloud.talk.call.components.initialSpeakerViewOrder
import com.nextcloud.talk.call.components.promoteSpeakers
import com.nextcloud.talk.call.components.sortParticipants
import com.nextcloud.talk.call.components.updateSpeakerViewOrder
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.conversations.ConversationDto
import com.nextcloud.talk.signaling.SignalingMessageReceiver
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.ConversationUtils
import com.nextcloud.talk.utils.ParticipantPermissions
import com.nextcloud.talk.utils.SpreedFeatures
import com.nextcloud.talk.webrtc.WebRtcAudioManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

enum class HangupTrigger {
    PRIMARY_BUTTON,
    SECONDARY_POPUP,
    NOTIFICATION,
    TELECOM
}

enum class NewIntentDecision {
    IGNORE_LEAVING,
    KEEP_CURRENT,
    UPDATE_CURRENT_INTENT,
    SWITCH_ROOM
}

data class CallOverlayUiState(
    @StringRes val statusTextRes: Int? = null,
    val showOverlay: Boolean = true,
    val showProgress: Boolean = true,
    val showParticipantGrid: Boolean = false,
    @DrawableRes val errorIconRes: Int? = null
)

data class CallAudioUiState(
    val currentDevice: WebRtcAudioManager.AudioDevice = WebRtcAudioManager.AudioDevice.NONE,
    val deviceForUi: WebRtcAudioManager.AudioDevice = WebRtcAudioManager.AudioDevice.NONE,
    val availableDevices: Set<WebRtcAudioManager.AudioDevice> = emptySet(),
    val isAudioRouteReady: Boolean = false,
    val isAudioRouteReadyTimedOut: Boolean = false
)

sealed interface CallUiEffect {
    data object InitiateCallEngine : CallUiEffect
    data class TeardownCallEngine(val shutDownView: Boolean) : CallUiEffect
    data class FinishAndRemoveTask(val pendingCallIntent: Intent? = null) : CallUiEffect
    data class OpenConversationListAndFinish(val userId: Long) : CallUiEffect
    data class SwitchToBreakoutChatAndFinish(val userId: Long, val roomToken: String, val isVoiceOnly: Boolean) :
        CallUiEffect

    data class ShowErrorSnackbar(@StringRes val messageRes: Int) : CallUiEffect
}

class CallViewModel(
    private val scope: CoroutineScope? = null,
    private val callingTimeoutMs: Long = DEFAULT_CALLING_TIMEOUT_MS,
    private val onTimeoutReached: () -> Unit = {}
) : ViewModel() {

    private val activeScope: CoroutineScope
        get() = scope ?: viewModelScope

    private val statusLock = Any()
    private var callingTimeoutJob: Job? = null

    private val _status = MutableStateFlow<CallStatus?>(null)
    val status: StateFlow<CallStatus?> = _status.asStateFlow()

    val uiEffects = MutableSharedFlow<CallUiEffect>(extraBufferCapacity = EFFECTS_BUFFER_CAPACITY)
    val conversationName = MutableStateFlow("")
    val currentConversation = MutableStateFlow<ConversationDto?>(null)
    val audio = MutableStateFlow(CallAudioUiState())
    val microphoneOn = MutableStateFlow(false)
    val videoOn = MutableStateFlow(false)
    val isFrontCamera = MutableStateFlow(true)
    val canSwitchCamera = MutableStateFlow(false)
    val hasCamera = MutableStateFlow(true)
    val isPushToTalkActive = MutableStateFlow(false)
    val isLocalVideoEnabled = MutableStateFlow(false)
    val isLocalScreenSharing = MutableStateFlow(false)
    val isScreenSharingPending = MutableStateFlow(false)
    val isScreenSharingAllowed = MutableStateFlow(false)
    val isBackgroundBlurEnabled = MutableStateFlow(false)
    val isWebRtcReady = MutableStateFlow(false)
    val showRecordingConsentDialog = MutableStateFlow(false)

    @Volatile
    var roomToken: String = ""

    @Volatile
    var conversationPassword: String = ""

    @Volatile
    var baseUrl: String = ""

    @Volatile
    var credentials: String = ""

    @Volatile
    var userId: Long = -1L

    @Volatile
    var conversationUser: User? = null

    @Volatile
    var callSession: String = ""

    @Volatile
    var joinRoomInitiated: Boolean = false

    @Volatile
    var roomJoinRefreshes: Int = 0

    @Volatile
    var isVoiceOnlyCall: Boolean = false

    @Volatile
    var isCallWithoutNotification: Boolean = false

    @Volatile
    var canPublishAudioStream: Boolean = false

    @Volatile
    var canPublishVideoStream: Boolean = false

    @Volatile
    var isModerator: Boolean = false

    @Volatile
    var isOneToOneConversation: Boolean = false

    @Volatile
    var isIncomingCallFromNotification: Boolean = false

    @Volatile
    var notificationId: Int = 0

    @Volatile
    var isBreakoutRoom: Boolean = false

    @Volatile
    var recordingState: Int = 0

    @Volatile
    var recordingConsentGiven: Boolean = false

    @Volatile
    var isForegroundServiceActive: Boolean = false

    private val participantHandlers: MutableMap<String, ParticipantHandler> = ConcurrentHashMap()

    private val _participants = MutableStateFlow<List<ParticipantUiState>>(emptyList())
    val participants: StateFlow<List<ParticipantUiState>> = _participants.asStateFlow()

    private val _activeScreenShareSession = MutableStateFlow<ParticipantUiState?>(null)
    val activeScreenShareSession: StateFlow<ParticipantUiState?> = _activeScreenShareSession.asStateFlow()

    private val _speakers = MutableStateFlow<List<String>>(emptyList())

    /** Session keys of participants promoted for having spoken while not visible, most recent first. */
    val speakers: StateFlow<List<String>> = _speakers.asStateFlow()

    private val _viewMode = MutableStateFlow(CallViewMode.GRID)
    val viewMode: StateFlow<CallViewMode> = _viewMode.asStateFlow()

    /** Whether a view mode was set, so the preferred one does not need to be restored again. */
    var hasViewMode = false
        private set

    private val _speakerViewOrder = MutableStateFlow<List<String>>(emptyList())

    /**
     * Session keys of the participants in the speaker view: the promoted participant first, followed by the
     * participants in the participant bar. Only updated while the speaker view is shown.
     */
    val speakerViewOrder: StateFlow<List<String>> = _speakerViewOrder.asStateFlow()

    private var participantSessionKeys = emptyList<String>()
    private var activeSpeakerSessionKeys = emptySet<String>()
    private var visibleSessionKeys = emptySet<String>()

    val isRemoteAudioPlayoutAllowed: Boolean
        get() = isConnectionEstablished && (audio.value.isAudioRouteReady || audio.value.isAudioRouteReadyTimedOut)

    val isSessionAttached: Boolean
        get() = _status.value != null

    val isLeaving: Boolean
        get() = _status.value == CallStatus.LEAVING

    val isConnectionEstablished: Boolean
        get() = _status.value == CallStatus.JOINED || _status.value == CallStatus.IN_CONVERSATION

    val isConnectingOrEstablished: Boolean
        get() = _status.value == CallStatus.CONNECTING || isConnectionEstablished

    val isReconnecting: Boolean
        get() = _status.value == CallStatus.RECONNECTING || _status.value == CallStatus.PUBLISHER_FAILED

    val canRefreshRoomSession: Boolean
        get() = _status.value != CallStatus.IN_CONVERSATION && roomJoinRefreshes < MAX_ROOM_JOIN_REFRESHES

    val isCallEndToEndEncryptionEnabled: Boolean
        get() = CapabilitiesUtil.isCallEndToEndEncryptionEnabled(conversationUser?.capabilities?.spreedCapability)

    @get:StringRes
    val hangupPopupTextRes: Int?
        get() = when {
            isOneToOneConversation -> R.string.leave_call
            isModerator -> R.string.end_call_for_everyone
            else -> null
        }

    val isAllowedToStartOrStopRecording: Boolean
        get() {
            val user = conversationUser ?: return false
            val spreedCap = user.capabilities?.spreedCapability ?: return false
            val isClassified = currentConversation.value?.let {
                ConversationUtils.isClassified(ConversationModel.mapToConversationModel(it, user), spreedCap)
            } ?: false
            return CapabilitiesUtil.isCallRecordingAvailable(spreedCap) && isModerator && !isClassified
        }

    val isAllowedToRaiseHand: Boolean
        get() {
            val spreedCap = conversationUser?.capabilities?.spreedCapability
            return (
                spreedCap != null &&
                    CapabilitiesUtil.hasSpreedFeatureCapability(spreedCap, SpreedFeatures.RAISE_HAND)
                ) ||
                isBreakoutRoom
        }

    val showMoreCallActions: Boolean
        get() = isAllowedToStartOrStopRecording || isAllowedToRaiseHand || isScreenSharingAllowed.value

    val canPublishScreenFromConversation: Boolean
        get() {
            val user = conversationUser ?: return false
            val conversation = currentConversation.value ?: return false
            return ParticipantPermissions(
                user.capabilities?.spreedCapability,
                ConversationModel.mapToConversationModel(conversation, user)
            ).canPublishScreen()
        }

    val overlay: CallOverlayUiState
        get() = when (_status.value) {
            null,
            CallStatus.CONNECTING,
            CallStatus.JOINED -> CallOverlayUiState(
                statusTextRes = if (isIncomingCallFromNotification) {
                    R.string.nc_call_incoming
                } else {
                    R.string.nc_call_ringing
                },
                showOverlay = true,
                showProgress = true,
                showParticipantGrid = false
            )

            CallStatus.IN_CONVERSATION -> CallOverlayUiState(
                statusTextRes = null,
                showOverlay = false,
                showProgress = false,
                showParticipantGrid = true
            )

            CallStatus.RECONNECTING,
            CallStatus.PUBLISHER_FAILED -> CallOverlayUiState(
                statusTextRes = R.string.nc_call_reconnecting,
                showOverlay = true,
                showProgress = true,
                showParticipantGrid = false
            )

            CallStatus.CALLING_TIMEOUT -> CallOverlayUiState(
                statusTextRes = R.string.nc_call_timeout,
                showOverlay = true,
                showProgress = false,
                showParticipantGrid = false,
                errorIconRes = R.drawable.ic_av_timer_timer_24dp
            )

            CallStatus.OFFLINE -> CallOverlayUiState(
                statusTextRes = R.string.nc_offline,
                showOverlay = true,
                showProgress = false,
                showParticipantGrid = false,
                errorIconRes = R.drawable.ic_signal_wifi_off_white_24dp
            )

            CallStatus.LEAVING -> CallOverlayUiState(
                statusTextRes = R.string.nc_leaving_call,
                showOverlay = true,
                showProgress = true,
                showParticipantGrid = false
            )
        }

    fun transitionTo(newStatus: CallStatus, force: Boolean = false): Boolean {
        synchronized(statusLock) {
            if (!force && _status.value == newStatus) {
                return false
            }
            _status.value = newStatus
            cancelCallingTimeout()
            if (newStatus == CallStatus.JOINED) {
                callingTimeoutJob = activeScope.launch {
                    delay(callingTimeoutMs.milliseconds)
                    if (transitionTo(CallStatus.CALLING_TIMEOUT)) {
                        onTimeoutReached()
                    }
                }
            }
            return true
        }
    }

    fun cancelCallingTimeout() {
        synchronized(statusLock) {
            callingTimeoutJob?.cancel()
            callingTimeoutJob = null
        }
    }

    fun resolveEndCallForAll(trigger: HangupTrigger): Boolean =
        when (trigger) {
            HangupTrigger.PRIMARY_BUTTON,
            HangupTrigger.NOTIFICATION,
            HangupTrigger.TELECOM -> isOneToOneConversation

            HangupTrigger.SECONDARY_POPUP -> !isOneToOneConversation && isModerator
        }

    fun getParticipant(sessionId: String?): ParticipantHandler? {
        if (sessionId == null) {
            Log.w(TAG, "Attempted to get participant with null sessionId.")
            return null
        }
        return participantHandlers[sessionId]
    }

    fun doesParticipantExist(sessionId: String?): Boolean = (participantHandlers.containsKey(sessionId))

    fun addParticipant(
        baseUrl: String,
        roomToken: String,
        sessionId: String,
        signalingMessageReceiver: SignalingMessageReceiver
    ) {
        if (participantHandlers.containsKey(sessionId)) return

        val participantHandler = ParticipantHandler(
            sessionId,
            baseUrl,
            roomToken,
            signalingMessageReceiver,
            onParticipantShareScreen = {
                onShareScreen(it)
            },
            onParticipantUnshareScreen = {
                onUnshareScreen(it)
            }
        )
        participantHandlers[sessionId] = participantHandler

        activeScope.launch {
            participantHandler.uiState.collect {
                updateParticipants()
            }
        }
    }

    fun onShareScreen(sessionId: String?) {
        setActiveScreenShareSession(sessionId)
    }

    fun onUnshareScreen(sessionId: String?) {
        if (_activeScreenShareSession.value?.sessionKey.equals(sessionId)) {
            setActiveScreenShareSession(null)
        }
    }

    fun removeParticipant(sessionId: String) {
        participantHandlers[sessionId]?.destroy()
        participantHandlers.remove(sessionId)
        // Participants are removed from the signaling thread, the participant state is only updated on the main thread
        activeScope.launch {
            updateParticipants()
        }
    }

    private fun updateParticipants() {
        val participants = participantHandlers.values.map { it.uiState.value }
        _participants.value = participants

        val sessionKeys = participants.mapNotNull { it.sessionKey }
        val activeSpeakers = participants.filter { it.isActiveSpeaker }.mapNotNull { it.sessionKey }.toSet()
        if (sessionKeys == participantSessionKeys && activeSpeakers == activeSpeakerSessionKeys) return

        val startedSpeaking = activeSpeakers - activeSpeakerSessionKeys
        val previousActiveSpeakers = activeSpeakerSessionKeys
        participantSessionKeys = sessionKeys
        activeSpeakerSessionKeys = activeSpeakers

        _speakers.value = promoteSpeakers(
            speakers = _speakers.value,
            startedSpeaking = startedSpeaking,
            visibleSessionKeys = visibleSessionKeys,
            participantSessionKeys = sessionKeys.toSet()
        )

        if (_viewMode.value.isSpeakerView) {
            _speakerViewOrder.value = updateSpeakerViewOrder(
                order = _speakerViewOrder.value,
                participantSessionKeys = sessionKeys,
                activeSpeakerSessionKeys = activeSpeakers,
                previousActiveSpeakerSessionKeys = previousActiveSpeakers,
                speakers = _speakers.value
            )
        }
    }

    /** Sets the participants currently shown, so participants that start speaking while not shown are promoted. */
    fun setVisibleSessionKeys(sessionKeys: Set<String>) {
        visibleSessionKeys = sessionKeys
    }

    /** Sets the view mode the user prefers, unless a view mode was already set for this call. */
    fun restoreViewMode(viewMode: CallViewMode) {
        if (!hasViewMode) setViewMode(viewMode)
    }

    fun setViewMode(viewMode: CallViewMode) {
        hasViewMode = true
        val wasSpeakerView = _viewMode.value.isSpeakerView
        _viewMode.value = viewMode
        if (!viewMode.isSpeakerView || wasSpeakerView) return

        val sortedSessionKeys = sortParticipants(_participants.value, _speakers.value).mapNotNull { it.sessionKey }
        _speakerViewOrder.value = initialSpeakerViewOrder(
            participantSessionKeys = sortedSessionKeys,
            activeSpeakerSessionKeys = activeSpeakerSessionKeys,
            previouslyPromotedSessionKey = _speakerViewOrder.value.firstOrNull(),
            speakers = _speakers.value
        )
    }

    fun setActiveScreenShareSession(session: String?) {
        _activeScreenShareSession.value = session?.let {
            participantHandlers[it]?.uiState?.value
        }
    }

    public override fun onCleared() {
        synchronized(statusLock) {
            cancelCallingTimeout()
            _status.value = null
            roomToken = ""
            conversationPassword = ""
            conversationName.value = ""
            baseUrl = ""
            credentials = ""
            userId = -1L
            conversationUser = null
            callSession = ""
            joinRoomInitiated = false
            roomJoinRefreshes = 0
            isVoiceOnlyCall = false
            isCallWithoutNotification = false
            canPublishAudioStream = false
            canPublishVideoStream = false
            isModerator = false
            isOneToOneConversation = false
            isIncomingCallFromNotification = false
            notificationId = 0
            isBreakoutRoom = false
            recordingState = 0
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
        }
        participantHandlers.values.forEach { it.destroy() }
        participantHandlers.clear()
        _participants.value = emptyList()
        _activeScreenShareSession.value = null
        _speakers.value = emptyList()
        _speakerViewOrder.value = emptyList()
        participantSessionKeys = emptyList()
        activeSpeakerSessionKeys = emptySet()
        visibleSessionKeys = emptySet()
        hasViewMode = false
        _viewMode.value = CallViewMode.GRID
    }

    companion object {
        private val TAG = CallViewModel::class.java.simpleName
        const val MAX_ROOM_JOIN_REFRESHES: Int = 2
        const val DEFAULT_CALLING_TIMEOUT_MS: Long = 45_000L
        private const val EFFECTS_BUFFER_CAPACITY: Int = 16
    }
}
