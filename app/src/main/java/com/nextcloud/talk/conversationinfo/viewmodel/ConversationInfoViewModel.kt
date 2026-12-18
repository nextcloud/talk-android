/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2023 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.conversationinfo.viewmodel
import android.util.Log
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.talk.R
import com.nextcloud.talk.api.NcApi
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.chat.data.network.ChatNetworkDataSource
import com.nextcloud.talk.conversationcreation.CreateConversationParams
import com.nextcloud.talk.conversationinfo.ConversationInfoUiEvent
import com.nextcloud.talk.conversationinfo.ConversationInfoUiState
import com.nextcloud.talk.conversationinfo.CreateRoomRequestDto
import com.nextcloud.talk.conversationinfo.ParticipantsDto
import com.nextcloud.talk.conversationinfo.model.ParticipantModel
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.logger.Logger
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.domain.converters.DomainEnumNotificationLevelConverter
import com.nextcloud.talk.models.json.converters.EnumActorTypeConverter
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.models.json.generic.GenericOverall
import com.nextcloud.talk.models.json.generic.isAccepted
import com.nextcloud.talk.models.json.participants.ParticipantDto
import com.nextcloud.talk.models.json.participants.ParticipantDto.ActorType.CIRCLES
import com.nextcloud.talk.models.json.participants.ParticipantDto.ActorType.EMAILS
import com.nextcloud.talk.models.json.participants.ParticipantDto.ActorType.FEDERATED
import com.nextcloud.talk.models.json.participants.ParticipantDto.ActorType.GROUPS
import com.nextcloud.talk.models.json.participants.ParticipantDto.ActorType.USERS
import com.nextcloud.talk.models.json.participants.ParticipantsOverall
import com.nextcloud.talk.models.json.participants.TalkBanDto
import com.nextcloud.talk.models.json.profile.ProfileDto
import com.nextcloud.talk.passwordpolicy.PasswordPolicyValidator
import com.nextcloud.talk.repositories.conversations.ConversationsRepository
import com.nextcloud.talk.repositories.conversations.ConversationsRepository.ResendInvitationsResult
import com.nextcloud.talk.repositories.passwordpolicy.PasswordPolicyRepository
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.ApiUtils.getUrlForRooms
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.CapabilitiesUtil.hasSpreedFeatureCapability
import com.nextcloud.talk.utils.ConversationUtils
import com.nextcloud.talk.utils.DateConstants
import com.nextcloud.talk.utils.DisplayUtils
import com.nextcloud.talk.utils.ParticipantRoleUtils
import com.nextcloud.talk.utils.SpreedFeatures
import com.nextcloud.talk.utils.Undo
import com.nextcloud.talk.utils.optimisticAction
import com.nextcloud.talk.utils.preferences.preferencestorage.DatabaseStorageModule
import io.reactivex.Observer
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.net.HttpURLConnection
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale
import javax.inject.Inject
@Suppress("TooManyFunctions", "LargeClass")
class ConversationInfoViewModel @Inject constructor(
    private val chatNetworkDataSource: ChatNetworkDataSource,
    private val conversationsRepository: ConversationsRepository,
    private val ncApi: NcApi,
    private val passwordPolicyRepository: PasswordPolicyRepository,
    private val logger: Logger
) : ViewModel() {
    object LifeCycleObserver : DefaultLifecycleObserver {
        enum class LifeCycleFlag {
            PAUSED,
            RESUMED
        }
        lateinit var currentLifeCycleFlag: LifeCycleFlag
        val disposableSet = mutableSetOf<Disposable>()
        override fun onResume(owner: LifecycleOwner) {
            super.onResume(owner)
            currentLifeCycleFlag = LifeCycleFlag.RESUMED
        }
        override fun onPause(owner: LifecycleOwner) {
            super.onPause(owner)
            currentLifeCycleFlag = LifeCycleFlag.PAUSED
            disposableSet.forEach { disposable -> disposable.dispose() }
            disposableSet.clear()
        }
    }
    sealed interface ViewState
    class ListBansSuccessState(val talkBans: List<TalkBanDto>) : ViewState
    object ListBansErrorState : ViewState
    private val _getTalkBanState: MutableLiveData<ViewState> = MutableLiveData()
    val getTalkBanState: LiveData<ViewState>
        get() = _getTalkBanState
    object UnBanActorSuccessState : ViewState
    object UnBanActorErrorState : ViewState
    private val _getUnBanActorState: MutableLiveData<ViewState> = MutableLiveData()
    val getUnBanActorState: LiveData<ViewState>
        get() = _getUnBanActorState
    private var currentUser: User? = null
    private var currentToken: String = ""

    @VisibleForTesting
    internal var databaseStorageModule: DatabaseStorageModule? = null

    val passwordValidation = PasswordPolicyValidator(passwordPolicyRepository, viewModelScope) { currentUser }
    private val _uiState = MutableStateFlow(ConversationInfoUiState())
    val uiState: StateFlow<ConversationInfoUiState> = _uiState.asStateFlow()
    private val _uiEvent = MutableSharedFlow<ConversationInfoUiEvent>(extraBufferCapacity = 1)
    val uiEvent: SharedFlow<ConversationInfoUiEvent> = _uiEvent.asSharedFlow()
    fun loadParticipants(user: User, token: String) {
        val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, 1))
        val credentials = ApiUtils.getCredentials(user.username, user.token)!!
        val fieldMap = HashMap<String, Boolean>()
        fieldMap["includeStatus"] = true
        ncApi.getPeersForCall(
            credentials,
            ApiUtils.getUrlForParticipants(apiVersion, user.baseUrl!!, token),
            fieldMap
        )
            ?.subscribeOn(Schedulers.io())
            ?.observeOn(AndroidSchedulers.mainThread())
            ?.subscribe(object : Observer<ParticipantsOverall> {
                override fun onSubscribe(d: Disposable) {
                    LifeCycleObserver.disposableSet.add(d)
                }

                @Suppress("Detekt.TooGenericExceptionCaught")
                override fun onNext(participantsOverall: ParticipantsOverall) {
                    val participants = processParticipants(participantsOverall.ocs!!.data!!, user.userId)
                    _uiState.update { it.copy(participants = participants, showParticipants = true) }
                }
                override fun onError(e: Throwable) {
                    Log.e(TAG, "Error loading participants", e)
                }
                override fun onComplete() {
                    // unused atm
                }
            })
    }

    @Suppress("DEPRECATION")
    private fun processParticipants(participants: List<ParticipantDto>, userId: String?): List<ParticipantModel> {
        val conversationType = _uiState.value.conversationType
        val uiItems: MutableList<ParticipantModel> = ArrayList()
        var ownUiItem: ParticipantModel? = null
        for (participant in participants) {
            val isOnline = if (participant.sessionId != null) {
                !participant.sessionId.equals("0")
            } else {
                participant.sessionIds.isNotEmpty()
            }
            val role = ParticipantRoleUtils.roleOf(participant, conversationType)
            if (participant.calculatedActorType == USERS && participant.calculatedActorId == userId) {
                participant.sessionId = "-1"
                ownUiItem = ParticipantModel(participant, true, role, isSelf = true)
            } else {
                uiItems.add(ParticipantModel(participant, isOnline, role))
            }
        }
        uiItems.sortWith(PARTICIPANT_COMPARATOR)
        if (ownUiItem != null) {
            uiItems.add(0, ownUiItem)
        }
        return uiItems
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun getRoom(user: User, token: String) {
        currentUser = user
        currentToken = token
        if (databaseStorageModule == null) {
            databaseStorageModule = DatabaseStorageModule(user, token)
        }
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            try {
                val conversationModel = chatNetworkDataSource.getRoom(user, token)
                _uiState.update { it.copy(conversation = conversationModel) }
                getCapabilities(user, token, conversationModel)
                if (conversationModel.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL) {
                    getProfileData(user, conversationModel.name)
                }
            } catch (e: Exception) {
                logger.e(TAG, "Error when fetching room", e)
                _uiState.update { it.copy(isLoading = false) }
                _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_common_error_sorry))
            }
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun createRoomFromOneToOne(
        user: User,
        userItems: List<ParticipantDto>,
        autocompleteUsers: List<AutocompleteUserDto>,
        roomToken: String
    ) {
        val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, 1))
        val url = getUrlForRooms(apiVersion, user.baseUrl!!)
        val credentials = ApiUtils.getCredentials(user.username, user.token)!!
        val participantsBody = convertAutocompleteUserToParticipant(autocompleteUsers)
        val body = CreateRoomRequestDto(
            roomName = createConversationNameByParticipants(
                userItems.map { it.displayName },
                autocompleteUsers.map { it.label }
            ),
            roomType = GROUP_CONVERSATION_TYPE,
            readOnly = 0,
            listable = 1,
            lobbyTimer = 0,
            sipEnabled = 0,
            permissions = 0,
            recordingConsent = 0,
            mentionPermissions = 0,
            participants = participantsBody,
            objectType = EXTENDED_CONVERSATION,
            objectId = roomToken
        )
        viewModelScope.launch {
            try {
                val roomOverall = conversationsRepository.createRoom(credentials, url, body)
                val token = roomOverall.ocs?.data?.token
                if (token != null) {
                    _uiEvent.emit(ConversationInfoUiEvent.NavigateToChat(token))
                } else {
                    logger.e(TAG, "Failed to create room, response did not contain a token")
                    _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_common_error_sorry))
                }
            } catch (e: Exception) {
                logger.e(TAG, "Failed to create room", e)
                _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_common_error_sorry))
            }
        }
    }

    private fun convertAutocompleteUserToParticipant(autocompleteUsers: List<AutocompleteUserDto>): ParticipantsDto {
        val participants = ParticipantsDto()
        autocompleteUsers.forEach { autocompleteUser ->
            when (autocompleteUser.source) {
                GROUPS.name.lowercase() -> participants.groups.add(autocompleteUser.id!!)
                EMAILS.name.lowercase() -> participants.emails.add(autocompleteUser.id!!)
                CIRCLES.name.lowercase() -> participants.teams.add(autocompleteUser.id!!)
                FEDERATED.name.lowercase() -> participants.federatedUsers.add(autocompleteUser.id!!)
                "phones".lowercase() -> participants.phones.add(autocompleteUser.id!!)
                else -> participants.users.add(autocompleteUser.id!!)
            }
        }
        return participants
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun getCapabilities(user: User, token: String, conversationModel: ConversationModel) {
        if (conversationModel.remoteServer.isNullOrEmpty()) {
            handleCapabilitiesSuccess(user.capabilities!!.spreedCapability!!, conversationModel)
        } else {
            viewModelScope.launch {
                val spreedCapabilities = try {
                    chatNetworkDataSource.getCapabilities(user, token)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Error when fetching spreed capabilities", e)
                    _uiState.update { it.copy(isLoading = false) }
                    return@launch
                }
                handleCapabilitiesSuccess(spreedCapabilities, conversationModel)
            }
        }
    }

    @Suppress("LongMethod", "ComplexMethod")
    private fun handleCapabilitiesSuccess(
        spreedCapabilities: SpreedCapabilityDto,
        conversationModel: ConversationModel
    ) {
        val res = NextcloudTalkApplication.sharedApplication!!.resources
        val user = currentUser ?: return
        val token = currentToken
        val dbModule = databaseStorageModule ?: DatabaseStorageModule(user, token).also { databaseStorageModule = it }

        val isOne2One = conversationModel.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL
        val isNoteToSelf = ConversationUtils.isNoteToSelfConversation(conversationModel)
        val isPublic = conversationModel.type == ConversationEnums.ConversationType.ROOM_PUBLIC_CALL
        val isGroup = conversationModel.type == ConversationEnums.ConversationType.ROOM_GROUP_CALL
        val isSystem = conversationModel.type == ConversationEnums.ConversationType.ROOM_SYSTEM
        val canModerate = ConversationUtils.canModerate(conversationModel, spreedCapabilities)
        val isModerator = ConversationUtils.isParticipantOwnerOrModerator(conversationModel)

        val notifLevel = conversationModel.notificationLevel
        val notificationLevelStr = when {
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.NOTIFICATION_LEVELS) &&
                notifLevel != ConversationEnums.NotificationLevel.DEFAULT -> {
                when (DomainEnumNotificationLevelConverter().convertToInt(notifLevel)) {
                    NOTIFICATION_LEVEL_ALWAYS -> res.getString(R.string.nc_notify_me_always)
                    NOTIFICATION_LEVEL_MENTION -> res.getString(R.string.nc_notify_me_mention)
                    NOTIFICATION_LEVEL_NEVER -> res.getString(R.string.nc_notify_me_never)
                    else -> res.getString(R.string.nc_notify_me_mention)
                }
            }
            else -> {
                if (isOne2One && hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.MENTION_FLAG)) {
                    res.getString(R.string.nc_notify_me_always)
                } else {
                    res.getString(R.string.nc_notify_me_mention)
                }
            }
        }

        dbModule.setMessageExpiration(conversationModel.messageExpiration)
        val expirationValue = dbModule.getString("conversation_settings_dropdown", "") ?: ""
        val expirationValues = res.getStringArray(R.array.message_expiring_values)
        val expirationDescriptions = res.getStringArray(R.array.message_expiring_descriptions)
        val expirationPos = expirationValues.indexOf(expirationValue).coerceAtLeast(0)
        val messageExpirationLabel =
            if (expirationPos < expirationDescriptions.size) expirationDescriptions[expirationPos] else ""

        val isLobbyEnabled =
            conversationModel.lobbyState == ConversationEnums.LobbyState.LOBBY_STATE_MODERATORS_ONLY
        val lobbyTimerMs = (conversationModel.lobbyTimer ?: 0L) * DateConstants.SECOND_DIVIDER
        val lobbyTimerLabel = if (conversationModel.lobbyTimer != null &&
            conversationModel.lobbyTimer != 0L &&
            conversationModel.lobbyTimer != Long.MIN_VALUE
        ) {
            DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.SHORT).format(Date(lobbyTimerMs))
        } else {
            ""
        }

        val isClassified = ConversationUtils.isClassified(conversationModel, spreedCapabilities)
        val recordingConsentType = CapabilitiesUtil.getRecordingConsentType(spreedCapabilities)
        val showRecordingConsent = isModerator &&
            !isNoteToSelf &&
            recordingConsentType != CapabilitiesUtil.RECORDING_CONSENT_NOT_REQUIRED &&
            !isClassified
        val showRecordingConsentSwitch =
            showRecordingConsent && recordingConsentType == CapabilitiesUtil.RECORDING_CONSENT_DEPEND_ON_CONVERSATION
        val showRecordingConsentAll =
            showRecordingConsent && recordingConsentType == CapabilitiesUtil.RECORDING_CONSENT_REQUIRED
        val recordingConsentForConversation =
            conversationModel.recordingConsentRequired == RECORDING_CONSENT_REQUIRED_FOR_CONVERSATION
        val recordingConsentEnabled = !conversationModel.hasCall && !isClassified

        val showCallNotifications = !isSystem &&
            conversationModel.notificationCalls != null &&
            conversationModel.remoteServer.isNullOrEmpty()
        val callNotificationsEnabled = dbModule.getBoolean("call_notifications_switch", true)

        val showLockConversation = ConversationUtils.isConversationReadOnlyAvailable(
            conversationModel,
            spreedCapabilities
        )
        val isConversationLocked = dbModule.getBoolean("lock_switch", false)

        val canLeave = conversationModel.canLeaveConversation
        val canDelete = conversationModel.canDeleteConversation

        val showGuestAccess = canModerate && !isClassified
        val guestsAllowed = isPublic && !isClassified
        val hasPassword = guestsAllowed && conversationModel.hasPassword
        val showPasswordProtection = guestsAllowed
        val showResendInvitations = guestsAllowed &&
            user.capabilities?.spreedCapability?.features?.contains("sip-support") == true &&
            !isClassified

        val showSharedItems = hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.RICH_OBJECT_LIST_MEDIA) &&
            conversationModel.remoteServer.isNullOrEmpty()
        val showThreadsButton = hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.THREADS)

        val isWebinarRoom = isGroup || isPublic
        val showWebinarSettings = hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.WEBINARY_LOBBY) &&
            isWebinarRoom &&
            canModerate &&
            !isClassified

        val showSipToggle = showWebinarSettings && conversationModel.canEnableSIP
        val showSipWithoutPinToggle =
            showSipToggle && hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.SIP_SUPPORT_NOPIN)
        val showSipDialInInfo = !isClassified &&
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.SIP_SUPPORT)
        val showListable = isWebinarRoom &&
            canModerate &&
            !isClassified &&
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.LISTABLE_ROOMS)
        val showMentionPermissions = isWebinarRoom &&
            canModerate &&
            !isClassified &&
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.MENTION_PERMISSIONS)
        val mentionAllAllowed =
            conversationModel.mentionPermissions == CreateConversationParams.MENTION_PERMISSIONS_EVERYONE
        confirmedSetting[SIP] = conversationModel.sipEnabled
        confirmedSetting[LISTABLE] = conversationModel.listable
        confirmedSetting[MENTION_PERMISSIONS] = mentionAllAllowed

        val showImportantConversation =
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.IMPORTANT_CONVERSATIONS)
        val importantConversation = conversationModel.hasImportant
        val showSensitiveConversation =
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.SENSITIVE_CONVERSATIONS)
        val sensitiveConversation = conversationModel.hasSensitive
        confirmedSetting[IMPORTANT] = importantConversation
        confirmedSetting[SENSITIVE] = sensitiveConversation
        confirmedSetting[CALL_NOTIFICATIONS] = callNotificationsEnabled
        confirmedSetting[NOTIFICATION_LEVEL] = notificationLevelStr
        confirmedSetting[MESSAGE_EXPIRATION] = messageExpirationLabel
        confirmedSetting[LOCKED] = isConversationLocked

        val showArchiveConversation =
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.ARCHIVE_CONVERSATIONS)
        val isArchived = conversationModel.hasArchived

        val showAddParticipants: Boolean
        val showStartGroupChat: Boolean
        val showClearHistory: Boolean
        if (isOne2One && hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.CONVERSATION_CREATION_ALL)) {
            showStartGroupChat = true
            showAddParticipants = false
            showClearHistory = canDelete && hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.CLEAR_HISTORY)
        } else if (canModerate) {
            showAddParticipants = true
            showStartGroupChat = false
            showClearHistory = canDelete && hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.CLEAR_HISTORY)
        } else {
            showAddParticipants = false
            showStartGroupChat = false
            showClearHistory = false
        }

        val showEditButton = canModerate && hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.AVATAR)
        val showShareConversationButton = !isNoteToSelf && !isClassified
        val showListBans = canModerate && !isOne2One
        val showMessageExpiration = isModerator &&
            hasSpreedFeatureCapability(spreedCapabilities, SpreedFeatures.MESSAGE_EXPIRATION)

        val isChannel = ConversationUtils.isChannel(conversationModel, spreedCapabilities)
        val showParticipants = if (isChannel) isModerator else true

        val credentials = ApiUtils.getCredentials(user.username, user.token) ?: ""

        _uiState.update { state ->
            state.copy(
                isLoading = false,
                spreedCapabilities = spreedCapabilities,
                capabilitiesVersion = state.capabilitiesVersion + 1,
                displayName = conversationModel.displayName,
                description = conversationModel.description,
                conversationUser = user,
                conversationType = conversationModel.type,
                serverBaseUrl = user.baseUrl ?: "",
                credentials = credentials,
                conversationToken = token,
                notificationLevel = notificationLevelStr,
                callNotificationsEnabled = callNotificationsEnabled,
                showCallNotifications = showCallNotifications,
                importantConversation = importantConversation,
                showImportantConversation = showImportantConversation,
                sensitiveConversation = sensitiveConversation,
                showSensitiveConversation = showSensitiveConversation,
                isClassified = isClassified,
                lobbyEnabled = isLobbyEnabled,
                showWebinarSettings = showWebinarSettings,
                lobbyTimerLabel = lobbyTimerLabel,
                showLobbyTimer = isLobbyEnabled,
                sipState = conversationModel.sipEnabled,
                showSipToggle = showSipToggle,
                showSipWithoutPinToggle = showSipWithoutPinToggle,
                showSipDialInInfo = showSipDialInInfo,
                attendeePin = conversationModel.attendeePin.orEmpty(),
                listableScope = conversationModel.listable,
                showListable = showListable,
                mentionAllAllowed = mentionAllAllowed,
                showMentionPermissions = showMentionPermissions,
                guestsAllowed = guestsAllowed,
                showGuestAccess = showGuestAccess,
                hasPassword = hasPassword,
                showPasswordProtection = showPasswordProtection,
                showResendInvitations = showResendInvitations,
                showSharedItems = showSharedItems,
                showThreadsButton = showThreadsButton,
                showRecordingConsent = showRecordingConsent,
                recordingConsentForConversation = recordingConsentForConversation,
                showRecordingConsentSwitch = showRecordingConsentSwitch,
                showRecordingConsentAll = showRecordingConsentAll,
                recordingConsentEnabled = recordingConsentEnabled,
                messageExpirationLabel = messageExpirationLabel,
                showMessageExpiration = showMessageExpiration,
                showShareConversationButton = showShareConversationButton,
                isConversationLocked = isConversationLocked,
                showLockConversation = showLockConversation,
                showAddParticipants = showAddParticipants,
                showStartGroupChat = showStartGroupChat,
                showListBans = showListBans,
                showArchiveConversation = showArchiveConversation,
                isArchived = isArchived,
                canLeave = canLeave,
                canDelete = canDelete,
                showParticipants = showParticipants,
                showClearHistory = showClearHistory,
                showEditButton = showEditButton
            )
        }

        if (showParticipants) {
            loadParticipants(user, token)
        }
        if (showSipDialInInfo && conversationModel.sipEnabled != CreateConversationParams.SIP_DISABLED) {
            loadSipDialInInfo(user, token)
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun loadSipDialInInfo(user: User, token: String) {
        viewModelScope.launch {
            try {
                val apiVersion = ApiUtils.getSignalingApiVersion(user, intArrayOf(ApiUtils.API_V3, 2, 1))
                val url = ApiUtils.getUrlForSignalingSettings(apiVersion, user.baseUrl, token)
                val info = conversationsRepository.getSipDialInInfo(user, url).orEmpty()
                _uiState.update { it.copy(sipDialInInfo = info) }
            } catch (e: Exception) {
                logger.e(TAG, "Failed to load the SIP dial-in info", e)
            }
        }
    }

    fun setSipState(user: User, token: String, state: Int) {
        val url = ApiUtils.getUrlForRoomSip(conversationApiVersion(user), user.baseUrl, token)
        changeRoomSetting(
            setting = SIP,
            newValue = state,
            displayed = _uiState.value.sipState,
            show = { ui, value -> ui.copy(sipState = value) },
            failureMessage = R.string.nc_sip_state_failed,
            request = { conversationsRepository.setSipState(user, url, state) },
            onAccepted = {
                if (state != CreateConversationParams.SIP_DISABLED && _uiState.value.attendeePin.isEmpty()) {
                    loadAttendeePin(user, token)
                }
            }
        )
        if (state != CreateConversationParams.SIP_DISABLED && _uiState.value.sipDialInInfo.isEmpty()) {
            loadSipDialInInfo(user, token)
        }
    }

    /**
     * The server only hands out the attendee's PIN while SIP is enabled, so a conversation that had
     * SIP off when the screen was built has none yet: fetch the room again to pick it up.
     */
    @Suppress("Detekt.TooGenericExceptionCaught")
    private suspend fun loadAttendeePin(user: User, token: String) {
        try {
            val pin = chatNetworkDataSource.getRoom(user, token).attendeePin.orEmpty()
            _uiState.update { it.copy(attendeePin = pin) }
        } catch (e: Exception) {
            logger.e(TAG, "Failed to load the attendee PIN", e)
        }
    }

    fun setListableScope(user: User, token: String, scope: Int) {
        val url = ApiUtils.getUrlForOpeningConversations(conversationApiVersion(user), user.baseUrl, token)
        changeRoomSetting(
            setting = LISTABLE,
            newValue = scope,
            displayed = _uiState.value.listableScope,
            show = { ui, value -> ui.copy(listableScope = value) },
            failureMessage = R.string.nc_listable_scope_failed,
            request = { conversationsRepository.setListableScope(user, url, scope) }
        )
    }

    fun toggleMentionPermissions(user: User, token: String) {
        val allowAll = !_uiState.value.mentionAllAllowed
        val url = ApiUtils.getUrlForMentionPermissions(conversationApiVersion(user), user.baseUrl, token)
        val permissions = if (allowAll) {
            CreateConversationParams.MENTION_PERMISSIONS_EVERYONE
        } else {
            CreateConversationParams.MENTION_PERMISSIONS_MODERATORS
        }
        changeRoomSetting(
            setting = MENTION_PERMISSIONS,
            newValue = allowAll,
            displayed = _uiState.value.mentionAllAllowed,
            show = { ui, value -> ui.copy(mentionAllAllowed = value) },
            failureMessage = R.string.nc_mention_permissions_failed,
            request = { conversationsRepository.setMentionPermissions(user, url, permissions) }
        )
    }

    private fun conversationApiVersion(user: User) =
        ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, ApiUtils.API_V1))

    /**
     * Shows [newValue] for [setting] at once and sends it to the server, going back to the value the
     * server last confirmed when the request fails or is refused. [onAccepted] runs once the server
     * has accepted the change.
     */
    @Suppress("Detekt.LongParameterList")
    private inline fun <reified T : Any> changeRoomSetting(
        setting: String,
        newValue: T,
        displayed: T,
        crossinline show: (ConversationInfoUiState, T) -> ConversationInfoUiState,
        @StringRes failureMessage: Int,
        noinline request: suspend () -> GenericOverall,
        noinline onAccepted: suspend () -> Unit = {}
    ) {
        val confirmedValue = confirmedValueOf(setting, displayed)
        val change = startSettingChange(setting)
        viewModelScope.launch {
            val outcome = optimisticAction(
                apply = {
                    _uiState.update { show(it, newValue) }
                    undoIfNewest(setting, change) { show(it, confirmedValueOf(setting, confirmedValue)) }
                },
                isConfirmed = GenericOverall::isAccepted,
                request = request
            )
            reportSettingOutcome(outcome, setting, change, newValue, setting, failureMessage)
            if (outcome.getOrNull()?.isAccepted() == true) {
                onAccepted()
            }
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun listBans(user: User, token: String) {
        val url = ApiUtils.getUrlForBans(user.baseUrl!!, token)
        viewModelScope.launch {
            try {
                val listBans = conversationsRepository.listBans(user.getCredentials(), url)
                _getTalkBanState.value = ListBansSuccessState(listBans)
            } catch (exception: Exception) {
                _getTalkBanState.value = ListBansErrorState
                Log.e(TAG, "Error while getting list of banned participants", exception)
            }
        }
    }

    /**
     * Rings the participant for the running call of the conversation and reports the result in a snackbar.
     */
    @Suppress("Detekt.TooGenericExceptionCaught")
    fun sendCallNotification(user: User, token: String, attendeeId: Long) {
        viewModelScope.launch {
            val messageRes = try {
                conversationsRepository.sendCallNotification(
                    user.getCredentials(),
                    ApiUtils.getUrlForCallNotification(ApiUtils.API_V4, user.baseUrl, token, attendeeId)
                )
                R.string.nc_call_notification_sent
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Log.e(TAG, "Error sending a call notification", exception)
                R.string.nc_call_notification_failed
            }
            _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(messageRes))
        }
    }

    /**
     * Bans the participant, then removes them from the conversation and reloads the participants. The removal
     * waits for the ban to be stored, so that it does not race with the server's own removal of the banned
     * participant.
     */
    @Suppress("Detekt.TooGenericExceptionCaught")
    fun banParticipant(user: User, token: String, participant: ParticipantDto, internalNote: String) {
        val credentials = user.getCredentials()
        val actorType = EnumActorTypeConverter().convertToString(participant.actorType!!)
        viewModelScope.launch {
            try {
                conversationsRepository.banActor(
                    credentials,
                    ApiUtils.getUrlForBans(user.baseUrl!!, token),
                    actorType,
                    participant.actorId!!,
                    internalNote
                )
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbarText("Error banning actor"))
                Log.e(TAG, "Error banning a participant", exception)
                return@launch
            }
            participant.attendeeId?.let { removeBannedAttendee(credentials, user, token, it) }
            loadParticipants(user, token)
        }
    }

    /**
     * Servers that remove the banned participant themselves answer the removal with 404, which is not an error
     * then. Bans need API v4, so the attendees endpoint is always there.
     */
    @Suppress("Detekt.TooGenericExceptionCaught")
    private suspend fun removeBannedAttendee(credentials: String, user: User, token: String, attendeeId: Long) {
        try {
            conversationsRepository.removeAttendeeFromConversation(
                credentials,
                ApiUtils.getUrlForAttendees(ApiUtils.API_V4, user.baseUrl!!, token),
                attendeeId
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if ((exception as? HttpException)?.code() != HttpURLConnection.HTTP_NOT_FOUND) {
                Log.e(TAG, "Error removing the banned participant", exception)
                _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_common_error_sorry))
            }
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun unbanActor(user: User, token: String, banId: Int) {
        val url = ApiUtils.getUrlForUnban(user.baseUrl!!, token, banId)
        viewModelScope.launch {
            try {
                conversationsRepository.unbanActor(user.getCredentials(), url)
                _getUnBanActorState.value = UnBanActorSuccessState
            } catch (exception: Exception) {
                _getUnBanActorState.value = UnBanActorErrorState
                Log.e(TAG, "Error while unbanning a participant", exception)
            }
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun getProfileData(user: User, userId: String) {
        val url = ApiUtils.getUrlForProfile(user.baseUrl!!, userId)
        viewModelScope.launch {
            try {
                val profile = conversationsRepository.getProfile(user.getCredentials(), url)
                if (profile != null) {
                    processProfileData(profile)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to get profile data (if not supported there wil be http405)", e)
            }
        }
    }
    private fun processProfileData(profile: ProfileDto) {
        val pronouns = profile.pronouns ?: ""
        val concat1 = if (profile.role != null && profile.company != null) " @ " else ""
        val professionCompany = "${profile.role ?: ""}$concat1${profile.company ?: ""}"
        val secondsToAdd = profile.timezoneOffset?.toLong() ?: 0
        val localTime = ZonedDateTime.ofInstant(Instant.now().plusSeconds(secondsToAdd), ZoneOffset.ofTotalSeconds(0))
        val localTimeString =
            localTime.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()))
        val concat2 = if (profile.address != null) " · " else ""
        val localTimeLocation = "$localTimeString$concat2${profile.address ?: ""}"
        _uiState.update {
            it.copy(
                pronouns = pronouns,
                professionCompany = professionCompany,
                localTimeLocation = localTimeLocation,
                profileDataAvailable = true
            )
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun allowGuests(user: User, token: String, allow: Boolean, password: String = "") {
        val previous = _uiState.value.guestsAllowed
        val previousHasPassword = _uiState.value.hasPassword
        val previousShowPasswordProtection = _uiState.value.showPasswordProtection
        val hasPassword = allow && (_uiState.value.hasPassword || password.isNotEmpty())
        _uiState.update { it.copy(guestsAllowed = allow, hasPassword = hasPassword, showPasswordProtection = allow) }
        viewModelScope.launch {
            try {
                val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, ApiUtils.API_V1))
                val url = ApiUtils.getUrlForRoomPublic(apiVersion, user.baseUrl!!, token)
                conversationsRepository.allowGuests(
                    user = user,
                    url = url,
                    token = token,
                    allow = allow,
                    password = password
                )
            } catch (exception: Exception) {
                _uiState.update {
                    it.copy(
                        guestsAllowed = previous,
                        hasPassword = previousHasPassword,
                        showPasswordProtection = previousShowPasswordProtection
                    )
                }
                _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_guest_access_allow_failed))
                Log.e(TAG, "Error allowing guests", exception)
            }
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun setPassword(user: User, url: String, password: String) {
        val previousHasPassword = _uiState.value.hasPassword
        val newHasPassword = password.isNotEmpty()
        _uiState.update { it.copy(hasPassword = newHasPassword) }
        viewModelScope.launch {
            try {
                conversationsRepository.setPassword(user, url, password)
            } catch (exception: Exception) {
                _uiState.update { it.copy(hasPassword = previousHasPassword) }
                _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_guest_access_password_failed))
                Log.e(TAG, "Error setting password", exception)
            }
        }
    }

    fun resendInvitations(user: User, token: String) {
        val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4))
        val url = ApiUtils.getUrlForParticipantsResendInvitations(apiVersion, user.baseUrl!!, token)
        conversationsRepository.resendInvitations(user = user, url = url)
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe(object : Observer<ResendInvitationsResult> {
                override fun onSubscribe(d: Disposable) {
                    LifeCycleObserver.disposableSet.add(d)
                }

                override fun onNext(result: ResendInvitationsResult) {
                    if (result.successful) {
                        viewModelScope.launch {
                            _uiEvent.emit(
                                ConversationInfoUiEvent.ShowSnackbar(
                                    R.string.nc_guest_access_resend_invitations_successful
                                )
                            )
                        }
                    }
                }

                override fun onError(e: Throwable) {
                    Log.e(TAG, "Error resending invitations", e)
                    viewModelScope.launch {
                        _uiEvent.emit(
                            ConversationInfoUiEvent.ShowSnackbar(
                                R.string.nc_guest_access_resend_invitations_failed
                            )
                        )
                    }
                }

                override fun onComplete() {
                    // unused atm
                }
            })
    }

    suspend fun archiveConversation(user: User, token: String) {
        val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, ApiUtils.API_V1))
        val url = ApiUtils.getUrlForArchive(apiVersion, user.baseUrl, token)
        conversationsRepository.archiveConversation(user.getCredentials(), url)
    }
    suspend fun unarchiveConversation(user: User, token: String) {
        val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, ApiUtils.API_V1))
        val url = ApiUtils.getUrlForArchive(apiVersion, user.baseUrl, token)
        conversationsRepository.unarchiveConversation(user.getCredentials(), url)
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun toggleArchive(user: User, token: String) {
        viewModelScope.launch {
            try {
                val isArchived = _uiState.value.isArchived
                if (isArchived) {
                    unarchiveConversation(user, token)
                } else {
                    archiveConversation(user, token)
                }
                getRoom(user, token)
            } catch (e: Exception) {
                logger.e(TAG, "Failed to toggle archive state", e)
                _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_common_error_sorry))
            }
        }
    }

    fun toggleLobby(user: User, token: String) {
        val previousLobbyEnabled = _uiState.value.lobbyEnabled
        val previousShowLobbyTimer = _uiState.value.showLobbyTimer
        val previousLobbyTimerLabel = _uiState.value.lobbyTimerLabel
        val newLobbyEnabled = !previousLobbyEnabled
        val newLobbyState = if (newLobbyEnabled) 1 else 0
        val lobbyTimer = if (newLobbyEnabled) (_uiState.value.conversation?.lobbyTimer ?: 0L) else 0L
        _uiState.update {
            it.copy(
                lobbyEnabled = newLobbyEnabled,
                showLobbyTimer = newLobbyEnabled,
                lobbyTimerLabel = if (!newLobbyEnabled) "" else it.lobbyTimerLabel
            )
        }
        val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, 1))
        ncApi.setLobbyForConversation(
            ApiUtils.getCredentials(user.username, user.token),
            ApiUtils.getUrlForRoomWebinaryLobby(apiVersion, user.baseUrl!!, token),
            newLobbyState,
            lobbyTimer
        )?.subscribeOn(Schedulers.io())
            ?.observeOn(AndroidSchedulers.mainThread())
            ?.subscribe(object : Observer<GenericOverall> {
                override fun onSubscribe(d: Disposable) {
                    LifeCycleObserver.disposableSet.add(d)
                }
                override fun onNext(t: GenericOverall) { /* unused */ }
                override fun onError(e: Throwable) {
                    logger.e(TAG, "Failed to set lobby state", e)
                    _uiState.update {
                        it.copy(
                            lobbyEnabled = previousLobbyEnabled,
                            showLobbyTimer = previousShowLobbyTimer,
                            lobbyTimerLabel = previousLobbyTimerLabel
                        )
                    }
                    viewModelScope.launch {
                        _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_common_error_sorry))
                    }
                }
                override fun onComplete() { /* unused */ }
            })
    }

    fun setLobbyTimerAndSubmit(user: User, token: String, timestampSeconds: Long) {
        val label = if (timestampSeconds != 0L) {
            DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.SHORT)
                .format(Date(timestampSeconds * DateConstants.SECOND_DIVIDER))
        } else {
            ""
        }
        _uiState.update {
            it.copy(
                lobbyTimerLabel = label,
                conversation = it.conversation?.copy(lobbyTimer = timestampSeconds)
            )
        }
        val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, 1))
        ncApi.setLobbyForConversation(
            ApiUtils.getCredentials(user.username, user.token),
            ApiUtils.getUrlForRoomWebinaryLobby(apiVersion, user.baseUrl!!, token),
            1,
            timestampSeconds
        )?.subscribeOn(Schedulers.io())
            ?.observeOn(AndroidSchedulers.mainThread())
            ?.subscribe(object : Observer<GenericOverall> {
                override fun onSubscribe(d: Disposable) {
                    LifeCycleObserver.disposableSet.add(d)
                }
                override fun onNext(t: GenericOverall) { /* unused */ }
                override fun onError(e: Throwable) {
                    logger.e(TAG, "Failed to set lobby timer", e)
                    viewModelScope.launch {
                        _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_common_error_sorry))
                    }
                }
                override fun onComplete() { /* unused */ }
            })
    }

    fun toggleRecordingConsent(user: User, token: String) {
        val previousConsent = _uiState.value.recordingConsentForConversation
        val newConsent = !previousConsent
        _uiState.update { it.copy(recordingConsentForConversation = newConsent) }
        val state = if (newConsent) RECORDING_CONSENT_REQUIRED_FOR_CONVERSATION else 0
        val apiVersion = ApiUtils.getConversationApiVersion(user, intArrayOf(ApiUtils.API_V4, 1))
        ncApi.setRecordingConsent(
            ApiUtils.getCredentials(user.username, user.token),
            ApiUtils.getUrlForRecordingConsent(apiVersion, user.baseUrl!!, token),
            state
        )?.subscribeOn(Schedulers.io())
            ?.observeOn(AndroidSchedulers.mainThread())
            ?.subscribe(object : Observer<GenericOverall> {
                override fun onSubscribe(d: Disposable) {
                    LifeCycleObserver.disposableSet.add(d)
                }
                override fun onNext(t: GenericOverall) { /* unused */ }
                override fun onError(e: Throwable) {
                    logger.e(TAG, "Error setting recording consent", e)
                    _uiState.update { it.copy(recordingConsentForConversation = previousConsent) }
                    viewModelScope.launch {
                        _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_common_error_sorry))
                    }
                }
                override fun onComplete() { /* unused */ }
            })
    }

    fun toggleLock(user: User, token: String) {
        val newLocked = !_uiState.value.isConversationLocked
        val confirmedLocked = confirmedValueOf(LOCKED, _uiState.value.isConversationLocked)
        val change = startSettingChange(LOCKED)

        viewModelScope.launch {
            val outcome = optimisticAction(
                apply = {
                    showLocked(newLocked)
                    undoLockIfNewest(change, confirmedLocked)
                },
                isConfirmed = GenericOverall::isAccepted,
                request = {
                    val apiVersion = ApiUtils.getConversationApiVersion(
                        user,
                        intArrayOf(ApiUtils.API_V4, ApiUtils.API_V1)
                    )
                    val url = ApiUtils.getUrlForConversationReadOnly(apiVersion, user.baseUrl!!, token)
                    conversationsRepository.setConversationReadOnly(
                        user = user,
                        url = url,
                        state = if (newLocked) 1 else 0
                    )
                }
            )
            reportSettingOutcome(
                outcome = outcome,
                setting = LOCKED,
                change = change,
                newValue = newLocked,
                description = "read-only lock",
                failureMessage = R.string.conversation_read_only_failed
            )
        }
    }

    /** The lock state is shown from local storage as well, so both have to change together. */
    private suspend fun showLocked(locked: Boolean) {
        _uiState.update { it.copy(isConversationLocked = locked) }
        databaseStorageModule?.saveBoolean("lock_switch", locked)
    }

    private fun undoLockIfNewest(change: Long, confirmedLocked: Boolean): Undo =
        {
            if (isNewestChange(LOCKED, change)) {
                showLocked(confirmedValueOf(LOCKED, confirmedLocked))
            }
        }

    fun toggleCallNotifications() {
        val newEnabled = !_uiState.value.callNotificationsEnabled
        val confirmedEnabled = confirmedValueOf(CALL_NOTIFICATIONS, _uiState.value.callNotificationsEnabled)
        val change = startSettingChange(CALL_NOTIFICATIONS)

        viewModelScope.launch {
            optimisticAction(
                apply = {
                    _uiState.update { it.copy(callNotificationsEnabled = newEnabled) }
                    undoIfNewest(CALL_NOTIFICATIONS, change) {
                        it.copy(callNotificationsEnabled = confirmedValueOf(CALL_NOTIFICATIONS, confirmedEnabled))
                    }
                },
                request = { databaseStorageModule?.saveBoolean("call_notifications_switch", newEnabled) }
            )
                .onSuccess { recordAccepted(CALL_NOTIFICATIONS, change, newEnabled) }
                .onFailure { throwable -> reportSettingFailure("call notifications", throwable) }
        }
    }

    fun saveNotificationLevel(position: Int) {
        val res = NextcloudTalkApplication.sharedApplication!!.resources
        val values = res.getStringArray(R.array.message_notification_levels_entry_values)
        val descriptions = res.getStringArray(R.array.message_notification_levels)
        if (position !in values.indices || position !in descriptions.indices) return

        val confirmedLevel = confirmedValueOf(NOTIFICATION_LEVEL, _uiState.value.notificationLevel)
        val change = startSettingChange(NOTIFICATION_LEVEL)
        viewModelScope.launch {
            optimisticAction(
                apply = {
                    _uiState.update { it.copy(notificationLevel = descriptions[position]) }
                    undoIfNewest(NOTIFICATION_LEVEL, change) {
                        it.copy(notificationLevel = confirmedValueOf(NOTIFICATION_LEVEL, confirmedLevel))
                    }
                },
                request = {
                    databaseStorageModule?.saveString(
                        "conversation_info_message_notifications_dropdown",
                        values[position]
                    )
                }
            )
                .onSuccess { recordAccepted(NOTIFICATION_LEVEL, change, descriptions[position]) }
                .onFailure { throwable -> reportSettingFailure("the notification level", throwable) }
        }
    }

    fun saveMessageExpiration(position: Int) {
        val res = NextcloudTalkApplication.sharedApplication!!.resources
        val values = res.getStringArray(R.array.message_expiring_values)
        val descriptions = res.getStringArray(R.array.message_expiring_descriptions)
        if (position !in values.indices || position !in descriptions.indices) return

        val confirmedLabel = confirmedValueOf(MESSAGE_EXPIRATION, _uiState.value.messageExpirationLabel)
        val change = startSettingChange(MESSAGE_EXPIRATION)
        viewModelScope.launch {
            optimisticAction(
                apply = {
                    _uiState.update { it.copy(messageExpirationLabel = descriptions[position]) }
                    undoIfNewest(MESSAGE_EXPIRATION, change) {
                        it.copy(messageExpirationLabel = confirmedValueOf(MESSAGE_EXPIRATION, confirmedLabel))
                    }
                },
                request = { databaseStorageModule?.saveString("conversation_settings_dropdown", values[position]) }
            )
                .onSuccess { recordAccepted(MESSAGE_EXPIRATION, change, descriptions[position]) }
                .onFailure { throwable -> reportSettingFailure("the message expiration", throwable) }
        }
    }

    private suspend fun reportSettingFailure(setting: String, throwable: Throwable) {
        _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_common_error_sorry))
        logger.e(TAG, "failed to save $setting", throwable)
    }

    fun setUpcomingEvent(summary: String?, time: String?) {
        _uiState.update { it.copy(upcomingEventSummary = summary, upcomingEventTime = time) }
    }

    fun setParticipantForOps(model: ParticipantModel?) {
        _uiState.update { it.copy(participantForOps = model) }
    }

    suspend fun emitSnackbar(@androidx.annotation.StringRes resId: Int) {
        _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(resId))
    }

    suspend fun emitSnackbar(text: String) {
        _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbarText(text))
    }

    private var settingChanges = 0L

    /** The newest change started for each setting, so an older one cannot undo it. */
    private val newestSettingChange = mutableMapOf<String, Long>()

    /** The order of the newest change the server has accepted for each setting. */
    private val lastAcceptedChange = mutableMapOf<String, Long>()

    /**
     * The value the server last confirmed for each setting. An undo restores this rather than
     * whatever was on screen when its own change started: two changes that both fail would
     * otherwise leave the newer undo restoring the optimistic value of the older one.
     */
    private val confirmedSetting = mutableMapOf<String, Any>()

    /**
     * The value the server last confirmed for [setting]. The first change of a session is made from
     * [displayed], the value the screen was built with and so the one the server last gave us.
     */
    private inline fun <reified T : Any> confirmedValueOf(setting: String, displayed: T): T =
        confirmedSetting.getOrPut(setting) { displayed } as? T ?: displayed

    /**
     * Makes [value] the baseline for [setting] once the server accepted [change].
     *
     * The baseline follows the newest change the server has *accepted*, not the newest the user has
     * started. Two requests for one setting can be in flight at once and be accepted out of order, so
     * an older acceptance arriving last must not overwrite a newer one - but while the newer one is
     * still in flight, the older acceptance is the last thing the server agreed to, and dropping it
     * would leave a later failure restoring a value the server no longer holds.
     */
    private fun recordAccepted(setting: String, change: Long, value: Any) {
        if (change > (lastAcceptedChange[setting] ?: 0)) {
            lastAcceptedChange[setting] = change
            confirmedSetting[setting] = value
        }
    }

    /**
     * Stamps a new change to [setting] and returns its order, so everything that happens afterwards
     * can tell whether it is still the newest change the user made to that setting.
     */
    @VisibleForTesting
    internal fun startSettingChange(setting: String): Long {
        val change = ++settingChanges
        newestSettingChange[setting] = change
        return change
    }

    /**
     * The undo for [change], which only runs while no later change to [setting] has been started.
     * Comparing the displayed value is not enough: a user who picks A, B, A, B leaves the first B
     * holding a value that matches the screen again, and its failure would put A back over the B the
     * server has since accepted.
     */
    @VisibleForTesting
    internal fun undoIfNewest(
        setting: String,
        change: Long,
        undo: (ConversationInfoUiState) -> ConversationInfoUiState
    ): Undo = { if (isNewestChange(setting, change)) _uiState.update(undo) }

    private fun isNewestChange(setting: String, change: Long) = newestSettingChange[setting] == change

    fun toggleImportantConversation(credentials: String, baseUrl: String, roomToken: String) {
        val displayedValue = _uiState.value.importantConversation
        val newValue = !displayedValue
        val confirmedValue = confirmedValueOf(IMPORTANT, displayedValue)
        val change = startSettingChange(IMPORTANT)

        viewModelScope.launch {
            val outcome = optimisticAction(
                apply = {
                    _uiState.update { it.copy(importantConversation = newValue) }
                    undoIfNewest(IMPORTANT, change) {
                        it.copy(importantConversation = confirmedValueOf(IMPORTANT, confirmedValue))
                    }
                },
                isConfirmed = GenericOverall::isAccepted,
                request = {
                    if (newValue) {
                        conversationsRepository.markConversationAsImportant(credentials, baseUrl, roomToken)
                    } else {
                        conversationsRepository.markConversationAsUnImportant(credentials, baseUrl, roomToken)
                    }
                }
            )
            reportSettingOutcome(outcome, IMPORTANT, change, newValue, "important")
        }
    }

    fun toggleSensitiveConversation(credentials: String, baseUrl: String, roomToken: String) {
        val displayedValue = _uiState.value.sensitiveConversation
        val newValue = !displayedValue
        val confirmedValue = confirmedValueOf(SENSITIVE, displayedValue)
        val change = startSettingChange(SENSITIVE)

        viewModelScope.launch {
            val outcome = optimisticAction(
                apply = {
                    _uiState.update { it.copy(sensitiveConversation = newValue) }
                    undoIfNewest(SENSITIVE, change) {
                        it.copy(sensitiveConversation = confirmedValueOf(SENSITIVE, confirmedValue))
                    }
                },
                isConfirmed = GenericOverall::isAccepted,
                request = {
                    if (newValue) {
                        conversationsRepository.markConversationAsSensitive(credentials, baseUrl, roomToken)
                    } else {
                        conversationsRepository.markConversationAsInsensitive(credentials, baseUrl, roomToken)
                    }
                }
            )
            reportSettingOutcome(outcome, SENSITIVE, change, newValue, "sensitive")
        }
    }

    /**
     * Records [newValue] as confirmed for [setting] when the server accepted it, and tells the user
     * when it did not. A refusal the server reports in the payload leaves [optimisticAction]
     * returning a success it has already taken back, so it needs reporting here as much as a
     * request that threw.
     */
    @Suppress("Detekt.LongParameterList")
    private suspend fun reportSettingOutcome(
        outcome: Result<GenericOverall>,
        setting: String,
        change: Long,
        newValue: Any,
        description: String,
        @StringRes failureMessage: Int = R.string.nc_common_error_sorry
    ) {
        val response = outcome.getOrNull()
        if (response != null && response.isAccepted()) {
            recordAccepted(setting, change, newValue)
            return
        }
        _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(failureMessage))
        val cause = outcome.exceptionOrNull()
        if (cause != null) {
            logger.e(TAG, "failed to toggle $description conversation state", cause)
        } else {
            logger.e(TAG, "server refused to toggle $description conversation state")
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    fun clearChatHistory(user: User, url: String) {
        viewModelScope.launch {
            try {
                conversationsRepository.clearChatHistory(user, url)
                _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_clear_history_success))
            } catch (exception: Exception) {
                logger.e(TAG, "failed to clear chat history", exception)
                _uiEvent.emit(ConversationInfoUiEvent.ShowSnackbar(R.string.nc_common_error_sorry))
            }
        }
    }

    companion object {
        private val TAG = ConversationInfoViewModel::class.java.simpleName
        private const val NEW_CONVERSATION_PARTICIPANTS_SEPARATOR = ", "
        private const val EXTENDED_CONVERSATION = "extended_conversation"
        private const val IMPORTANT = "important"
        private const val SENSITIVE = "sensitive"
        private const val CALL_NOTIFICATIONS = "call notifications"
        private const val NOTIFICATION_LEVEL = "notification level"
        private const val MESSAGE_EXPIRATION = "message expiration"
        private const val LOCKED = "locked"
        private const val SIP = "SIP"
        private const val LISTABLE = "listable"
        private const val MENTION_PERMISSIONS = "mention permissions"
        private const val GROUP_CONVERSATION_TYPE = "2"
        private const val MAX_ROOM_NAME_LENGTH = 255
        private const val NOTIFICATION_LEVEL_ALWAYS: Int = 1
        private const val NOTIFICATION_LEVEL_MENTION: Int = 2
        private const val NOTIFICATION_LEVEL_NEVER: Int = 3
        private const val RECORDING_CONSENT_REQUIRED_FOR_CONVERSATION: Int = 1
        private val MODERATOR_PARTICIPANT_TYPES = setOf(
            ParticipantDto.ParticipantType.OWNER,
            ParticipantDto.ParticipantType.MODERATOR,
            ParticipantDto.ParticipantType.GUEST_MODERATOR
        )

        /**
         * Participants list order: groups and teams last, offline last, then owners before
         * moderators before everyone else, and display name as the tie breaker. The own
         * participant is pinned to the top separately and does not go through this.
         */
        val PARTICIPANT_COMPARATOR: Comparator<ParticipantModel> = compareBy(
            { it.participant.actorType == GROUPS || it.participant.actorType == CIRCLES },
            { !it.isOnline },
            { it.participant.type != ParticipantDto.ParticipantType.OWNER },
            { it.participant.type !in MODERATOR_PARTICIPANT_TYPES },
            { it.participant.displayName!!.lowercase(Locale.ROOT) }
        )
        fun createConversationNameByParticipants(
            originalParticipants: List<String?>,
            allParticipants: List<String?>
        ): String {
            fun List<String?>.sortedJoined() =
                sortedBy { it?.lowercase() }
                    .joinToString(NEW_CONVERSATION_PARTICIPANTS_SEPARATOR)
            val addedParticipants = allParticipants - originalParticipants.toSet()
            val conversationName = originalParticipants.mapNotNull { it }.sortedJoined() +
                NEW_CONVERSATION_PARTICIPANTS_SEPARATOR +
                addedParticipants.mapNotNull { it }.sortedJoined()
            return DisplayUtils.ellipsize(conversationName, MAX_ROOM_NAME_LENGTH)
        }
    }
}
