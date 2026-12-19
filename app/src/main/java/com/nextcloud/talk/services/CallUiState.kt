/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.services

import android.content.Intent
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.nextcloud.talk.R
import com.nextcloud.talk.activities.CallStatus
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.conversations.ConversationDto
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.ConversationUtils
import com.nextcloud.talk.utils.ParticipantPermissions
import com.nextcloud.talk.utils.SpreedFeatures
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CALL_SILENT_FOR
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CALL_VOICE_ONLY
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CALL_WITHOUT_NOTIFICATION
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CONVERSATION_NAME
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CONVERSATION_PASSWORD
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_FROM_NOTIFICATION_START_CALL
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_IS_BREAKOUT_ROOM
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_IS_MODERATOR
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_MODIFIED_BASE_URL
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_NOTIFICATION_TIMESTAMP
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_RECORDING_STATE
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_ONE_TO_ONE
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

enum class HangupTrigger {
    PRIMARY_BUTTON,
    SECONDARY_POPUP,
    NOTIFICATION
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

data class CallUiState(
    val status: CallStatus? = null,
    val roomToken: String = "",
    val conversationPassword: String = "",
    val conversationName: String = "",
    val baseUrl: String = "",
    val credentials: String = "",
    val userId: Long = -1L,
    val conversationUser: User? = null,
    val callSession: String = "",
    val joinRoomInitiated: Boolean = false,
    val roomJoinRefreshes: Int = 0,
    val isVoiceOnlyCall: Boolean = false,
    val isCallWithoutNotification: Boolean = false,
    val callSilentFor: List<String> = emptyList(),
    val canPublishAudioStream: Boolean = false,
    val canPublishVideoStream: Boolean = false,
    val isModerator: Boolean = false,
    val isOneToOneConversation: Boolean = false,
    val isIncomingCallFromNotification: Boolean = false,
    val notificationId: Int = 0,
    val isBreakoutRoom: Boolean = false,
    val recordingState: Int = 0,
    val recordingConsentGiven: Boolean = false,
    val showRecordingConsentDialog: Boolean = false,
    val isForegroundServiceActive: Boolean = false,
    val currentConversation: ConversationDto? = null
) {
    val isSessionAttached: Boolean
        get() = status != null

    val isLeaving: Boolean
        get() = status == CallStatus.LEAVING

    val isConnectionEstablished: Boolean
        get() = status == CallStatus.JOINED || status == CallStatus.IN_CONVERSATION

    val isConnectingOrEstablished: Boolean
        get() = status == CallStatus.CONNECTING || isConnectionEstablished

    val isReconnecting: Boolean
        get() = status == CallStatus.RECONNECTING || status == CallStatus.PUBLISHER_FAILED

    val canRefreshRoomSession: Boolean
        get() = status != CallStatus.IN_CONVERSATION && roomJoinRefreshes < MAX_ROOM_JOIN_REFRESHES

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
            val isClassified = currentConversation?.let {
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

    /** Whether the one-to-one call can be moved into a new group conversation with more participants. */
    val isAllowedToAddParticipants: Boolean
        get() =
            currentConversation?.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL &&
                CapabilitiesUtil.hasSpreedFeatureCapability(
                    conversationUser?.capabilities?.spreedCapability,
                    SpreedFeatures.CONVERSATION_CREATION_ALL
                )

    val canPublishScreenFromConversation: Boolean
        get() {
            val user = conversationUser ?: return false
            val conversation = currentConversation ?: return false
            return ParticipantPermissions(
                user.capabilities?.spreedCapability,
                ConversationModel.mapToConversationModel(conversation, user)
            ).canPublishScreen()
        }

    val overlay: CallOverlayUiState
        get() = when (status) {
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

    fun resolveNewIntent(newRoomToken: String?, newUserId: Long): NewIntentDecision =
        when {
            isLeaving -> NewIntentDecision.IGNORE_LEAVING
            newRoomToken.isNullOrEmpty() -> NewIntentDecision.KEEP_CURRENT
            newRoomToken == roomToken && newUserId == userId -> NewIntentDecision.UPDATE_CURRENT_INTENT
            else -> NewIntentDecision.SWITCH_ROOM
        }

    fun resolveEndCallForAll(trigger: HangupTrigger): Boolean =
        when (trigger) {
            HangupTrigger.PRIMARY_BUTTON,
            HangupTrigger.NOTIFICATION -> isOneToOneConversation

            HangupTrigger.SECONDARY_POPUP -> !isOneToOneConversation && isModerator
        }

    companion object {
        const val MAX_ROOM_JOIN_REFRESHES: Int = 2

        fun fromExtras(extras: Bundle, user: User, credentials: String): CallUiState {
            val modifiedBaseUrl = extras.getString(KEY_MODIFIED_BASE_URL, "")
            val hasNotificationKey = extras.containsKey(KEY_FROM_NOTIFICATION_START_CALL)
            return CallUiState(
                status = CallStatus.CONNECTING,
                roomToken = extras.getString(KEY_ROOM_TOKEN, ""),
                conversationPassword = extras.getString(KEY_CONVERSATION_PASSWORD, ""),
                conversationName = extras.getString(KEY_CONVERSATION_NAME, ""),
                baseUrl = modifiedBaseUrl.ifEmpty { user.baseUrl ?: "" },
                credentials = credentials,
                userId = user.id ?: -1L,
                conversationUser = user,
                isVoiceOnlyCall = extras.getBoolean(KEY_CALL_VOICE_ONLY, false),
                isCallWithoutNotification = extras.getBoolean(KEY_CALL_WITHOUT_NOTIFICATION, false),
                callSilentFor = extras.getStringArrayList(KEY_CALL_SILENT_FOR).orEmpty(),
                canPublishAudioStream = extras.getBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO),
                canPublishVideoStream = extras.getBoolean(KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO),
                isModerator = extras.getBoolean(KEY_IS_MODERATOR, false),
                isOneToOneConversation = extras.getBoolean(KEY_ROOM_ONE_TO_ONE, false),
                isIncomingCallFromNotification = hasNotificationKey &&
                    extras.getBoolean(KEY_FROM_NOTIFICATION_START_CALL),
                notificationId = if (hasNotificationKey) extras.getInt(KEY_NOTIFICATION_TIMESTAMP, 0) else 0,
                isBreakoutRoom = extras.containsKey(KEY_IS_BREAKOUT_ROOM) &&
                    extras.getBoolean(KEY_IS_BREAKOUT_ROOM),
                recordingState = extras.getInt(KEY_RECORDING_STATE, 0)
            )
        }
    }
}

sealed interface CallUiEffect {
    data object InitiateCallEngine : CallUiEffect
    data class TeardownCallEngine(val shutDownView: Boolean) : CallUiEffect
    data object RequestCallingSound : CallUiEffect
    data object StopCallingSound : CallUiEffect
    data class FinishAndRemoveTask(val pendingCallIntent: Intent? = null) : CallUiEffect
    data class OpenConversationListAndFinish(val userId: Long) : CallUiEffect
    data class SwitchToBreakoutChatAndFinish(val userId: Long, val roomToken: String, val isVoiceOnly: Boolean) :
        CallUiEffect

    data class ShowErrorSnackbar(@StringRes val messageRes: Int) : CallUiEffect
}

/**
 * Holds the call session state of [CallForegroundService] and schedules the calling timeout.
 */
internal class CallSessionStateHolder(
    private val scope: CoroutineScope,
    private val callingTimeoutMs: Long = DEFAULT_CALLING_TIMEOUT_MS,
    private val onTimeoutReached: () -> Unit = {}
) {
    private val lock = Any()
    private var callingTimeoutJob: Job? = null

    private val _uiState = MutableStateFlow(CallUiState())
    val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

    fun attachSession(initialState: CallUiState) {
        synchronized(lock) {
            cancelCallingTimeout()
            _uiState.value = initialState.copy(status = CallStatus.CONNECTING)
        }
    }

    fun update(transform: (CallUiState) -> CallUiState) {
        _uiState.update(transform)
    }

    fun transitionTo(newStatus: CallStatus): Boolean {
        synchronized(lock) {
            if (_uiState.value.status == newStatus) {
                return false
            }
            _uiState.update { it.copy(status = newStatus) }
            cancelCallingTimeout()
            if (newStatus == CallStatus.JOINED) {
                callingTimeoutJob = scope.launch {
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
        synchronized(lock) {
            callingTimeoutJob?.cancel()
            callingTimeoutJob = null
        }
    }

    fun clear() {
        synchronized(lock) {
            cancelCallingTimeout()
            _uiState.value = CallUiState()
        }
    }

    companion object {
        const val DEFAULT_CALLING_TIMEOUT_MS: Long = 45_000L
    }
}
