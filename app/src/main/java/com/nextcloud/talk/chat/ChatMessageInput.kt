/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat

import android.os.SystemClock
import android.util.Log
import android.view.ViewConfiguration
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nextcloud.talk.R
import com.nextcloud.talk.chat.data.io.AudioFocusRequestManager
import com.nextcloud.talk.chat.ui.HoldRecordingUi
import com.nextcloud.talk.chat.ui.InputMention
import com.nextcloud.talk.chat.ui.MIC_INPUT_CLOUD_DEFAULT_RADIUS
import com.nextcloud.talk.chat.ui.MentionAvatarSource
import com.nextcloud.talk.chat.ui.MentionQuery
import com.nextcloud.talk.chat.ui.MessageInputBar
import com.nextcloud.talk.chat.ui.MessageInputBarCallbacks
import com.nextcloud.talk.chat.ui.MessageInputBarState
import com.nextcloud.talk.chat.ui.MessageInputText
import com.nextcloud.talk.chat.ui.QuotedMessageUi
import com.nextcloud.talk.chat.ui.RecordGesture
import com.nextcloud.talk.chat.ui.SendOption
import com.nextcloud.talk.chat.ui.VOICE_PREVIEW_MAX_PROGRESS
import com.nextcloud.talk.chat.ui.VoiceRecordingBar
import com.nextcloud.talk.chat.ui.VoiceRecordingBarCallbacks
import com.nextcloud.talk.chat.ui.VoiceRecordingBarState
import com.nextcloud.talk.chat.ui.displayLabel
import com.nextcloud.talk.chat.ui.toChipModel
import com.nextcloud.talk.chat.viewmodels.ChatViewModel
import com.nextcloud.talk.chat.viewmodels.MessageInputViewModel
import com.nextcloud.talk.conversationlist.DirectShareHelper
import com.nextcloud.talk.jobs.UploadAndShareFilesWorker
import com.nextcloud.talk.models.MessageDraftMention
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.chat.ChatUtils
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.models.json.mention.MentionDto
import com.nextcloud.talk.models.json.signaling.NCSignalingMessageDto
import com.nextcloud.talk.ui.dialog.AttachmentDialog
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.components.IncognitoKeyboard
import com.nextcloud.talk.utils.ConversationUtils
import com.nextcloud.talk.utils.DisplayUtils
import com.nextcloud.talk.utils.SpreedFeatures
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import retrofit2.HttpException

/**
 * The message input of [ChatActivity]: the text with mentions, replies, edits and the start of threads, and the voice
 * messages recorded while the record button is held or after it was locked.
 */
@Suppress("TooManyFunctions", "LargeClass")
class ChatMessageInput(private val chatActivity: ChatActivity, private val hasSharedText: Boolean) {

    private val chatViewModel: ChatViewModel
        get() = chatActivity.chatViewModel
    private val messageInputViewModel: MessageInputViewModel
        get() = chatActivity.messageInputViewModel

    val inputText = MessageInputText()
    private val threadTitle = TextFieldState()

    private var spreedCapabilities by mutableStateOf<SpreedCapabilityDto?>(null)
    private var isReactionOnly by mutableStateOf(false)
    private var isEmojiPickerVisible by mutableStateOf(false)
    private var hasScheduledMessages by mutableStateOf(false)
    private var holdRecording by mutableStateOf<HoldRecordingUi?>(null)
    private var mentionQuery by mutableStateOf<MentionQuery?>(null)
    private var mentionSuggestions by mutableStateOf<List<MentionDto>>(emptyList())

    private var isRecordingLocked by mutableStateOf(false)
    private var voiceRecording by mutableStateOf(VoiceRecordingBarState())
    private var cloudRotationSpeed by mutableFloatStateOf(0f)
    private var cloudRadius by mutableFloatStateOf(MIC_INPUT_CLOUD_DEFAULT_RADIUS)
    private var isSeeking = false
    private var micInputPausedByStop = false

    // held here, as a LifecycleRegistry only keeps a weak reference to its owner
    private var voiceRecordingLifecycleOwner: VoiceRecordingLifecycleOwner? = null
    private val voiceRecordingLifecycle: LifecycleRegistry?
        get() = voiceRecordingLifecycleOwner?.lifecycle

    private val recordGesture = RecordButtonGesture(VOICE_RECORD_CANCEL_SLIDER_X.toFloat())
    private var isRecordingGesture = false

    /** [SystemClock.elapsedRealtime] when the running recording actually started, after the hold threshold. */
    private var recordingStartedAt = 0L
    private var pendingRecordStart: Job? = null

    /** Whether the record button records a video message instead of a voice message. */
    private var isVideoMode by mutableStateOf(false)
    private var previousX = 0f
    private var lockProgress = 0f

    private var typingJob: Job? = null
    private var typedWhileTyping = false

    private var lastViewModelText: String? = null

    // the draft of the chat is only replaced once it was loaded into the input, so it isn't lost before
    private var isInputStateInitialized = false

    private var lastViewModelThreadTitle: String? = null

    private val activityLifecycleObserver = LifecycleEventObserver { _, event ->
        voiceRecordingLifecycle?.handleLifecycleEvent(event)
        when (event) {
            Lifecycle.Event.ON_START -> onLockedRecordingStart()
            Lifecycle.Event.ON_RESUME -> if (isRecordingLocked) showInterruptionIfPending()
            Lifecycle.Event.ON_STOP -> {
                cancelPendingRecordStart()
                micInputPausedByStop = isRecordingLocked && isRecordingShown()
            }
            Lifecycle.Event.ON_DESTROY -> {
                cancelPendingRecordStart()
                saveDraft()
                // the timer that would end the typing status ends with the activity, e.g. on a rotation
                if (typingJob != null) sendStopTypingMessage()
            }

            else -> {}
        }
    }

    /** Starts to follow the chat. Called once the view models of [chatActivity] are set up. */
    fun start() {
        chatActivity.lifecycle.addObserver(activityLifecycleObserver)
        isVideoMode = chatViewModel.recordInputMode == RecordInputMode.VIDEO
        if (hasSharedText) messageInputViewModel.initFromDraft(chatViewModel.messageDraft)
        observeInputState()
        observeInputText()
        observeChat()
        observeVoiceRecording()
    }

    @Composable
    fun Content(modifier: Modifier = Modifier) {
        if (isRecordingLocked) {
            VoiceRecordingBar(
                state = voiceRecording.copy(cloudRotationSpeed = cloudRotationSpeed, cloudRadius = cloudRadius),
                callbacks = voiceRecordingCallbacks,
                modifier = modifier
            )
        } else {
            val hasCall by chatViewModel.hasCall.collectAsStateWithLifecycle(false)
            val isOnline by chatActivity.networkMonitor.isOnline.collectAsStateWithLifecycle()
            val inputState by messageInputViewModel.inputState.collectAsStateWithLifecycle()
            IncognitoKeyboard(enabled = chatActivity.appPreferences.isKeyboardIncognito) {
                MessageInputBar(
                    state = barState(hasCall, isOnline, inputState),
                    inputText = inputText,
                    threadTitle = threadTitle,
                    callbacks = inputCallbacks,
                    modifier = modifier
                )
            }
        }
    }

    private fun barState(
        hasCall: Boolean,
        isOnline: Boolean,
        inputState: MessageInputViewModel.MessageInputState
    ): MessageInputBarState {
        val capabilities = spreedCapabilities
        return MessageInputBarState(
            isReactionOnly = isReactionOnly,
            isOnline = isOnline,
            hasCall = hasCall,
            isVideoRecording = isVideoMode,
            quotedMessage = inputState.quotedJsonId?.let {
                QuotedMessageUi(
                    author = inputState.quotedDisplayName ?: chatActivity.getString(R.string.nc_nick_guest),
                    text = inputState.quotedMessageText,
                    imageUrl = inputState.quotedImageUrl
                )
            },
            editedMessageText = inputState.editMessage?.let {
                ChatUtils.getParsedMessage(it.message, it.messageParameters)
            },
            isThreadCreation = inputState.isThreadCreationInProgress,
            hasScheduledMessages = hasScheduledMessages,
            isEmojiPickerVisible = isEmojiPickerVisible,
            holdRecording = holdRecording,
            mentionSearchTerm = mentionQuery?.searchTerm.orEmpty(),
            mentionSuggestions = if (mentionQuery != null) mentionSuggestions else emptyList(),
            mentionAvatarSource = chatActivity.credentials?.let { credentials ->
                MentionAvatarSource(
                    chatActivity.conversationUser.baseUrl.orEmpty(),
                    credentials,
                    chatActivity.roomToken
                )
            },
            canScheduleMessages = capabilities != null &&
                CapabilitiesUtil.hasSpreedFeatureCapability(capabilities, SpreedFeatures.SCHEDULED_MESSAGES),
            canScheduleSilently = capabilities != null &&
                CapabilitiesUtil.hasSpreedFeatureCapability(capabilities, SpreedFeatures.SILENT_SEND) &&
                CapabilitiesUtil.hasSpreedFeatureCapability(capabilities, SpreedFeatures.SCHEDULED_MESSAGES),
            imageAuthorization = chatActivity.credentials
        )
    }

    private val inputCallbacks = MessageInputBarCallbacks(
        onAttachmentClick = {
            // the capabilities are needed for the attachment options
            if (spreedCapabilities != null) {
                AttachmentDialog(chatActivity, chatActivity).show()
            }
        },
        onAttachmentLongClick = { chatActivity.showGalleryPicker() },
        onToggleEmojiPicker = { isEmojiPickerVisible = !isEmojiPickerVisible },
        onHideEmojiPicker = { isEmojiPickerVisible = false },
        onEmojiPicked = { inputText.insertAtSelection(it) },
        onSend = { submitMessage(sendWithoutNotification = false) },
        onSendOption = { option ->
            if (spreedCapabilities != null) {
                when (option) {
                    SendOption.WITHOUT_NOTIFICATION -> submitMessage(sendWithoutNotification = true)
                    SendOption.LATER -> scheduleMessage(sendWithoutNotification = false)
                    SendOption.LATER_WITHOUT_NOTIFICATION -> scheduleMessage(sendWithoutNotification = true)
                }
            }
        },
        onSubmitEdit = { submitEdit() },
        onCancelEdit = { clearEdit() },
        onCancelReply = { messageInputViewModel.cancelReply() },
        onCancelThread = { messageInputViewModel.cancelCreateThread() },
        onSubmitThread = { submitMessage(sendWithoutNotification = false) },
        onScheduledMessagesClick = { chatActivity.showScheduledMessagesFromInput() },
        onMentionClick = { insertMention(it) },
        onRecordGesture = { onRecordGesture(it) },
        onRecordClick = { toggleRecordInputMode() },
        onImageReceived = { uri ->
            chatViewModel.uploadFile(
                fileUri = uri.toString(),
                isVoiceMessage = false,
                caption = "",
                roomToken = chatActivity.roomToken,
                replyToMessageId = chatActivity.getReplyToMessageId(),
                displayName = chatActivity.currentConversation?.displayName.orEmpty()
            )
        },
        onJoinVideoCall = { chatActivity.joinVideoCall() },
        onJoinAudioCall = { chatActivity.joinAudioCall() }
    )

    private val voiceRecordingCallbacks = VoiceRecordingBarCallbacks(
        onDelete = {
            chatActivity.stopAndDiscardRecording()
            clearLockedRecording()
        },
        onSend = {
            chatActivity.stopAndSendRecording()
            clearLockedRecording()
        },
        onToggleRecording = { togglePreview() },
        onPlayPause = { togglePlayback() },
        onSeek = { progress ->
            isSeeking = true
            voiceRecording = voiceRecording.copy(progress = progress)
            messageInputViewModel.seekMediaPlayerTo(progress.toInt())
        },
        onSeekFinished = { isSeeking = false }
    )

    private fun saveDraft() {
        if (isInputStateInitialized && inputText.text.isNotEmpty()) {
            chatViewModel.messageDraft = messageInputViewModel.toDraft()
            chatViewModel.saveMessageDraft()
        }
    }

    /** Hides the emoji picker if it is shown. Returns true if it was hidden. */
    fun consumeBack(): Boolean {
        if (!isEmojiPickerVisible) return false
        isEmojiPickerVisible = false
        return true
    }

    fun updateScheduledMessagesAvailability(hasMessages: Boolean) {
        hasScheduledMessages = hasMessages
    }

    fun onScheduledMessageSent() {
        clearText()
        messageInputViewModel.cancelReply()
        messageInputViewModel.cancelCreateThread()
    }

    /** Keeps the text of [inputText] and the view model in step, in both directions. */
    private fun observeInputState() {
        chatActivity.lifecycleScope.launch {
            chatActivity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                messageInputViewModel.inputState.collect { state ->
                    // only text set by the view model, e.g. a draft or a message to edit, replaces the input
                    if (state.messageText != lastViewModelText) {
                        lastViewModelText = state.messageText
                        if (state.messageText != inputText.text) {
                            inputText.setText(
                                state.messageText,
                                state.messageCursor,
                                state.mentions.map { it.toInputMention() }
                            )
                        }
                    }
                    val title = state.threadTitle.orEmpty()
                    if (title != lastViewModelThreadTitle) {
                        lastViewModelThreadTitle = title
                        if (title != threadTitle.text.toString()) {
                            threadTitle.setTextAndPlaceCursorAtEnd(title)
                        }
                    }
                    if (isInputStateInitialized) chatViewModel.messageDraft = messageInputViewModel.toDraft()
                }
            }
        }
    }

    /**
     * Passes edits of the user to the view model. The empty text the input starts with is skipped, so it doesn't
     * replace the text the view model kept, e.g. across a configuration change, or a draft or shared text.
     */
    private fun observeInputText() {
        chatActivity.lifecycleScope.launch {
            snapshotFlow { Triple(inputText.text, inputText.state.selection.start, inputText.mentions) }
                .distinctUntilChanged()
                .drop(1)
                .collect { (text, cursor, mentions) ->
                    if (text != messageInputViewModel.inputState.value.messageText) {
                        updateOwnTypingStatus(text)
                    }
                    syncTextToViewModel(text, cursor, mentions)
                }
        }
        chatActivity.lifecycleScope.launch {
            snapshotFlow { threadTitle.text.toString() }
                .distinctUntilChanged()
                .drop(1)
                .collect { title ->
                    lastViewModelThreadTitle = title
                    messageInputViewModel.updateThreadTitle(title)
                }
        }
        chatActivity.lifecycleScope.launch {
            snapshotFlow { inputText.mentionQuery() }
                .distinctUntilChanged()
                .collectLatest { query ->
                    mentionQuery = query
                    // the suggestions of the last query stay until those of the new one are loaded
                    mentionSuggestions = if (query == null) {
                        emptyList()
                    } else {
                        fetchMentionSuggestions(query.searchTerm)
                    }
                }
        }
    }

    private fun syncTextToViewModel(text: String, cursor: Int, mentions: List<InputMention>) {
        lastViewModelText = text
        messageInputViewModel.updateMessageText(text)
        messageInputViewModel.updateMessageCursor(cursor)
        messageInputViewModel.updateMentions(mentions.map { it.toDraftMention() })
    }

    private fun InputMention.toDraftMention() =
        MessageDraftMention(start, end, text, id, suggestion?.id, suggestion?.source)

    private fun MessageDraftMention.toInputMention(): InputMention {
        val label = text.removePrefix("@")
        val suggestion = MentionDto(id, rawId, label, source, null, null, null, null)
        return InputMention(start, end, id, text, chipFor(suggestion, label), suggestion)
    }

    @Suppress("LongMethod")
    private fun observeChat() {
        chatViewModel.getCapabilitiesViewState.observe(chatActivity) { state ->
            when (state) {
                is ChatViewModel.GetCapabilitiesUpdateState -> initCapabilities(state.spreedCapabilities)
                is ChatViewModel.GetCapabilitiesInitialLoadState -> {
                    initCapabilities(state.spreedCapabilities)
                    initInputState()
                }
                else -> {}
            }
        }

        chatActivity.lifecycleScope.launch {
            chatActivity.participantPermissionsFlow.collect {
                spreedCapabilities?.let { capabilities -> isReactionOnly = isReactionOnlyMode(capabilities) }
            }
        }

        chatViewModel.scheduledMessagesCount.observe(chatActivity) { count ->
            val threadId = chatActivity.conversationThreadId
            hasScheduledMessages = if (threadId != null && threadId > 0) {
                val scheduledState = chatViewModel.scheduledMessagesViewState.value
                scheduledState is ChatViewModel.ScheduledMessagesSuccessState &&
                    scheduledState.messages.any { it.threadId == threadId }
            } else {
                count > 0
            }
        }

        chatViewModel.leaveRoomViewState.observe(chatActivity) { state ->
            if (state is ChatViewModel.LeaveRoomSuccessState) sendStopTypingMessage()
        }

        chatActivity.lifecycleScope.launch {
            var wasOnline: Boolean? = null
            chatActivity.networkMonitor.isOnline.collect { isOnline ->
                val connectionGained = wasOnline == false && isOnline
                wasOnline = isOnline
                if (connectionGained) {
                    messageInputViewModel.sendUnsentMessages(
                        userId = chatActivity.conversationUser.id!!,
                        roomToken = chatActivity.roomToken
                    )
                }
            }
        }
    }

    private fun initCapabilities(capabilities: SpreedCapabilityDto) {
        if (!chatActivity.active) return
        spreedCapabilities = capabilities
        inputText.maxLength = CapabilitiesUtil.getMessageMaxLength(capabilities)
        isReactionOnly = isReactionOnlyMode(capabilities)
    }

    private fun initInputState() {
        chatActivity.lifecycleScope.launch {
            if (!hasSharedText) {
                chatViewModel.updateMessageDraft()
            }
            val state = messageInputViewModel.inputState.value
            if (state.messageText.isEmpty() && state.quotedJsonId == null && state.editMessage == null) {
                messageInputViewModel.initFromDraft(chatViewModel.messageDraft)
            }
            isInputStateInitialized = true
            chatViewModel.messageDraft = messageInputViewModel.toDraft()
        }
    }

    private fun isReactionOnlyMode(capabilities: SpreedCapabilityDto): Boolean {
        val permissions = chatActivity.participantPermissionsFlow.value
        val isChannel = ConversationUtils.isChannel(chatActivity.currentConversation, capabilities)
        return isChannel && permissions?.hasChatPermission() == false && permissions.hasReactPermission()
    }

    private suspend fun fetchMentionSuggestions(searchTerm: String): List<MentionDto> {
        val credentials = chatActivity.credentials ?: return emptyList()
        val url = ApiUtils.getUrlForMentionSuggestions(
            chatActivity.chatApiVersion,
            chatActivity.conversationUser.baseUrl,
            chatActivity.roomToken
        )
        var suggestions: List<MentionDto>? = null
        var attempt = 0
        while (suggestions == null) {
            attempt++
            try {
                suggestions = chatActivity.ncApiCoroutines.getMentionAutocompleteSuggestions(
                    credentials,
                    url,
                    searchTerm,
                    MENTION_SUGGESTION_LIMIT,
                    includeStatus = true
                ).ocs?.data.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                if (!isTransientError(e) || attempt == MENTION_REQUEST_ATTEMPTS) {
                    Log.e(TAG, "failed to get mention suggestions", e)
                    suggestions = emptyList()
                } else {
                    delay(MENTION_RETRY_DELAY_MS * attempt)
                }
            }
        }
        return suggestions
    }

    /** Network failures and server errors may go away on retry, client errors like 401 or 404 don't. */
    private fun isTransientError(e: Exception): Boolean =
        e is IOException || (e is HttpException && e.code() >= HTTP_SERVER_ERROR)

    private fun insertMention(mention: MentionDto) {
        val query = mentionQuery ?: return
        val id = mention.mentionId ?: mention.id ?: return
        val label = mention.displayLabel(chatActivity.getString(R.string.nc_guest))
        if (!inputText.insertMention(query, id, label, chipFor(mention, label), mention)) {
            mentionQuery = null
            chatActivity.showSnackbar(
                chatActivity.getString(R.string.nc_limit_hit, inputText.maxLength.toString()),
                SnackbarDuration.Short
            )
        }
    }

    private fun chipFor(mention: MentionDto, label: String) =
        chatActivity.credentials?.let { credentials ->
            mention.toChipModel(
                label = label,
                avatarSource = MentionAvatarSource(
                    chatActivity.conversationUser.baseUrl.orEmpty(),
                    credentials,
                    chatActivity.roomToken
                ),
                activeUserId = chatActivity.conversationUser.userId,
                darkTheme = DisplayUtils.isDarkModeOn(chatActivity)
            )
        }

    private fun submitMessage(sendWithoutNotification: Boolean) {
        val message = inputText.messageText()
        clearText()
        sendStopTypingMessage()
        reportOutgoingDirectShare()
        chatViewModel.onMessageSent()
        messageInputViewModel.sendChatMessage(
            userId = chatActivity.conversationUser.id!!,
            roomToken = chatActivity.roomToken,
            message = message,
            displayName = chatActivity.conversationUser.displayName.orEmpty(),
            replyTo = chatActivity.getReplyToMessageId(),
            sendWithoutNotification = sendWithoutNotification,
            threadTitle = currentThreadTitle()
        )
        messageInputViewModel.cancelReply()
        messageInputViewModel.cancelCreateThread()
        chatActivity.requestScrollToNewestMessage()
    }

    private fun scheduleMessage(sendWithoutNotification: Boolean) {
        val message = inputText.messageText()
        if (message.isBlank()) return
        chatActivity.showScheduleMessageDialog(
            message = message,
            sendWithoutNotification = sendWithoutNotification,
            replyToMessageId = chatActivity.getReplyToMessageId(),
            threadTitle = currentThreadTitle()
        )
    }

    /** The title of the thread to create with the message, or null if no thread is created. */
    private fun currentThreadTitle(): String? =
        threadTitle.text.toString().takeIf { messageInputViewModel.inputState.value.isThreadCreationInProgress }

    private fun reportOutgoingDirectShare() {
        val user = chatActivity.conversationUser
        val isOneToOne = chatActivity.currentConversation?.type ==
            ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL
        val displayName = chatActivity.currentConversation?.displayName ?: chatActivity.roomToken
        chatActivity.lifecycleScope.launch {
            DirectShareHelper.reportOutgoingMessage(chatActivity, user, chatActivity.roomToken, displayName, isOneToOne)
        }
    }

    private fun submitEdit() {
        val editedText = inputText.messageText()
        val message = messageInputViewModel.getEditChatMessage.value ?: return
        val capabilities = spreedCapabilities ?: return
        if (message.message!!.trim() != editedText.trim()) {
            val text = message.messageParameters?.let { parameters ->
                chatActivity.messageUtils.processEditMessageParameters(parameters, message, editedText).toString()
            } ?: editedText
            // FIXME Fix API checking with guests?
            val apiVersion = ApiUtils.getChatApiVersion(capabilities, intArrayOf(1))
            if (message.isTemporary) {
                messageInputViewModel.editTempChatMessage(message, text)
            } else {
                messageInputViewModel.editChatMessage(
                    chatActivity.credentials!!,
                    ApiUtils.getUrlForChatMessage(
                        version = apiVersion,
                        baseUrl = chatActivity.conversationUser.baseUrl!!,
                        token = chatActivity.roomToken,
                        messageId = message.jsonMessageId.toString()
                    ),
                    message.jsonMessageId.toLong(),
                    text
                )
            }
        }
        clearEdit()
    }

    private fun clearEdit() {
        // the input was filled with the message to edit, so it must not keep that text afterwards
        clearText()
        messageInputViewModel.cancelEdit()
    }

    private fun clearText() {
        inputText.clear()
        syncTextToViewModel("", 0, emptyList())
    }

    private fun updateOwnTypingStatus(typedText: String) {
        if (!isTypingStatusEnabled()) return
        when {
            typedText.isEmpty() -> sendStopTypingMessage()
            typingJob == null -> {
                sendTypingSignalingMessage(TYPING_STARTED_SIGNALING_MESSAGE_TYPE)
                typingJob = chatActivity.lifecycleScope.launch {
                    while (true) {
                        delay(TYPING_DURATION_TO_SEND_NEXT_TYPING_MESSAGE)
                        if (typedWhileTyping) {
                            typedWhileTyping = false
                            sendTypingSignalingMessage(TYPING_STARTED_SIGNALING_MESSAGE_TYPE)
                        } else {
                            sendStopTypingMessage()
                        }
                    }
                }
            }
            else -> typedWhileTyping = true
        }
    }

    private fun sendStopTypingMessage() {
        if (!isTypingStatusEnabled()) return
        val job = typingJob
        typingJob = null
        typedWhileTyping = false
        sendTypingSignalingMessage(TYPING_STOPPED_SIGNALING_MESSAGE_TYPE)
        job?.cancel()
    }

    private fun sendTypingSignalingMessage(type: String) {
        chatActivity.webSocketInstance?.getRoomSessionIds()?.forEach { sessionId ->
            val message = NCSignalingMessageDto()
            message.to = sessionId
            message.type = type
            chatActivity.signalingMessageSender?.send(message)
        }
    }

    private fun isTypingStatusEnabled(): Boolean =
        !CapabilitiesUtil.isTypingStatusPrivate(chatActivity.conversationUser)

    @Suppress("CyclomaticComplexMethod", "LongMethod", "ReturnCount")
    private fun onRecordGesture(gesture: RecordGesture) {
        val recordingInProgress = chatViewModel.getVoiceRecordingInProgress.value == true
        when (gesture) {
            is RecordGesture.Down -> {
                isRecordingGesture = false
                // A tap only switches the mode, the recording starts only after the hold threshold.
                previousX = gesture.x
                recordGesture.down()
                scheduleRecordStart()
            }

            RecordGesture.Cancel -> {
                recordGesture.cancel()
                if (cancelPendingRecordStart() ||
                    !recordingInProgress ||
                    !isActiveRecordingPermissionGranted()
                ) {
                    return
                }
                endRecordGesture()
                if (chatViewModel.getVoiceRecordingLocked.value != true) { // can also be null
                    chatActivity.stopAndDiscardRecording()
                }
            }

            RecordGesture.Up -> {
                val release = recordGesture.up()
                // a tap without a recording switches the mode instead of recording
                if (cancelPendingRecordStart() && release == RecordButtonGesture.Release.TOGGLE_MODE) {
                    toggleRecordInputMode()
                    return
                }
                if (!isRecordingGesture) return
                endRecordGesture()
                if (!recordingInProgress ||
                    chatViewModel.getVoiceRecordingLocked.value == true ||
                    !isActiveRecordingPermissionGranted()
                ) {
                    return
                }
                if (chatViewModel.activeRecordingMode == RecordInputMode.VIDEO) {
                    chatActivity.stopAndSendRecording()
                } else if (isVoiceRecordTooShort()) {
                    chatActivity.showSnackbar(R.string.nc_voice_message_hold_to_record_info, SnackbarDuration.Short)
                    chatActivity.stopAndDiscardRecording()
                    return
                } else {
                    chatActivity.stopAndSendRecording()
                }
                resetSlider()
            }

            is RecordGesture.Move -> {
                if (recordGesture.isPending) {
                    if (recordGesture.move(gesture.x)) cancelPendingRecordStart()
                    return
                }
                if (!isRecordingGesture || !recordingInProgress || !isActiveRecordingPermissionGranted()) {
                    return
                }
                if (gesture.x < VOICE_RECORD_CANCEL_SLIDER_X) {
                    chatActivity.stopAndDiscardRecording()
                    endRecordGesture()
                    return
                }
                val dx = gesture.x - previousX
                previousX = gesture.x
                holdRecording = holdRecording?.let { it.copy(slideOffsetPx = it.slideOffsetPx + dx) }

                if (gesture.y < 0f) {
                    lockProgress += INCREMENT
                    chatViewModel.setVoiceRecordingLockOffset(lockProgress)
                }
                if (lockProgress >= VOICE_RECORD_LOCK_THRESHOLD) {
                    endRecordGesture()
                    chatViewModel.setVoiceRecordingLocked(true)
                }
            }
        }
    }

    private fun isVoiceRecordTooShort(): Boolean =
        RecordButtonGesture.isTooShort(recordingStartedAt, SystemClock.elapsedRealtime(), MINIMUM_VOICE_RECORD_DURATION)

    /** Starts the recording of the active mode and shows the held recording panel. */
    private fun beginRecording(isVideo: Boolean) {
        val base = SystemClock.elapsedRealtime()
        if (isVideo) {
            if (!chatActivity.startVideoRecording()) return
        } else {
            chatViewModel.startAudioRecording(chatActivity, chatActivity.currentConversation!!)
        }
        // the minimum duration counts from the start of the recording, not from the touch which preceded the hold
        recordingStartedAt = SystemClock.elapsedRealtime()
        messageInputViewModel.setRecordingTime(base)
        isEmojiPickerVisible = false
        holdRecording = HoldRecordingUi(startedAt = base, slideOffsetPx = 0f)
        isRecordingGesture = true
    }

    /**
     * Neither the microphone nor the camera is opened before the hold threshold has passed, so that a tap on the
     * record button can switch the mode without flashing the recording UI. After the threshold the permissions are
     * checked: without them they are requested and nothing is recorded.
     */
    private fun scheduleRecordStart() {
        cancelPendingRecordStart()
        pendingRecordStart = chatActivity.lifecycleScope.launch {
            delay(RecordButtonGesture.holdThresholdMs(ViewConfiguration.getLongPressTimeout()))
            pendingRecordStart = null
            if (!recordGesture.holdElapsed()) return@launch
            val isVideo = chatViewModel.recordInputMode == RecordInputMode.VIDEO
            when (
                resolveRecordStart(
                    isVideo = isVideo,
                    videoRecorderActive = chatViewModel.activeVideoMessageRecorder?.isActive == true,
                    videoPermissionGranted = chatActivity.isVideoRecordPermissionGranted(),
                    audioPermissionGranted = chatActivity.isRecordAudioPermissionGranted(),
                    filesPermissionGranted = chatActivity.permissionUtil.isFilesPermissionGranted()
                )
            ) {
                RecordStartStep.BUSY -> Unit
                RecordStartStep.REQUEST_VIDEO_PERMISSIONS -> chatActivity.requestVideoRecordPermissions()
                RecordStartStep.REQUEST_AUDIO_PERMISSION -> chatActivity.requestRecordAudioPermissions()
                RecordStartStep.REQUEST_FILES_PERMISSION ->
                    UploadAndShareFilesWorker.requestStoragePermission(chatActivity)
                RecordStartStep.START -> beginRecording(isVideo)
            }
        }
    }

    private fun cancelPendingRecordStart(): Boolean {
        val job = pendingRecordStart ?: return false
        pendingRecordStart = null
        job.cancel()
        return true
    }

    private fun isActiveRecordingPermissionGranted(): Boolean =
        if (chatViewModel.activeRecordingMode == RecordInputMode.VIDEO) {
            chatActivity.isVideoRecordPermissionGranted()
        } else {
            chatActivity.isRecordAudioPermissionGranted()
        }

    private fun toggleRecordInputMode() {
        val newMode = chatViewModel.toggleRecordInputMode()
        isVideoMode = newMode == RecordInputMode.VIDEO
        chatActivity.showSnackbar(
            if (newMode == RecordInputMode.VIDEO) {
                R.string.nc_video_message_hold_to_record_info_switch_to_voice
            } else {
                R.string.nc_voice_message_hold_to_record_info_switch_to_video
            },
            SnackbarDuration.Short
        )
    }

    /** Hides the held recording and resets its slider, also if the recording didn't start, e.g. without audio focus. */
    private fun endRecordGesture() {
        isRecordingGesture = false
        holdRecording = null
        resetSlider()
    }

    private fun resetSlider() {
        holdRecording = holdRecording?.copy(slideOffsetPx = 0f)
        lockProgress = 0f
        chatViewModel.setVoiceRecordingLockOffset(lockProgress)
    }

    private fun observeVoiceRecording() {
        // a held recording can also end without a touch, e.g. when the app goes to the background
        chatViewModel.getVoiceRecordingInProgress.observe(chatActivity) { inProgress ->
            if (!inProgress && holdRecording != null) {
                holdRecording = null
                resetSlider()
            }
        }

        chatViewModel.getVoiceRecordingLocked.observe(chatActivity) { isLocked ->
            if (isLocked == isRecordingLocked) return@observe
            if (isLocked) showLockedRecording() else hideLockedRecording()
        }

        observeLockedRecording()
    }

    private fun observeLockedRecording() {
        messageInputViewModel.micInputAudioObserver.observe(chatActivity) { (speed, radius) ->
            if (isRecordingLocked) {
                cloudRotationSpeed = speed
                cloudRadius = radius
            }
        }

        messageInputViewModel.isVoicePreviewPlaying.observe(chatActivity) { isPlaying ->
            voiceRecording = voiceRecording.copy(isPlaying = isPlaying)
        }

        chatActivity.lifecycleScope.launch {
            messageInputViewModel.mediaPlayerSeekbarObserver.collect { progress ->
                if (!isRecordingLocked) return@collect
                if (progress >= SEEK_LIMIT) {
                    togglePlayback()
                    voiceRecording = voiceRecording.copy(progress = 0f)
                } else if (!isSeeking && messageInputViewModel.isVoicePreviewPlaying.value == true) {
                    voiceRecording = voiceRecording.copy(progress = progress.toFloat())
                }
            }
        }

        messageInputViewModel.getAudioFocusChange.observe(chatActivity) { state ->
            if (!isRecordingLocked || messageInputViewModel.isVoicePreviewPlaying.value != true) return@observe
            when (state) {
                AudioFocusRequestManager.ManagerState.AUDIO_FOCUS_CHANGE_LOSS -> messageInputViewModel.stopMediaPlayer()
                AudioFocusRequestManager.ManagerState.AUDIO_FOCUS_CHANGE_LOSS_TRANSIENT,
                AudioFocusRequestManager.ManagerState.BROADCAST_RECEIVED -> messageInputViewModel.pauseMediaPlayer()
            }
        }

        // an interruption can come while another screen already covers the chat: it is shown once the chat is back
        chatViewModel.voiceRecordingInterrupted.observe(chatActivity) {
            if (isRecordingLocked && chatActivity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                showInterruptionIfPending()
            }
        }
    }

    private fun showLockedRecording() {
        isRecordingLocked = true
        isSeeking = false
        val isVideo = chatViewModel.activeRecordingMode == RecordInputMode.VIDEO
        voiceRecording = VoiceRecordingBarState(
            isVideo = isVideo,
            recordingStartedAt = messageInputViewModel.getRecordingTime.value ?: 0L,
            isPlaying = messageInputViewModel.isVoicePreviewPlaying.value == true
        )
        voiceRecordingLifecycleOwner = VoiceRecordingLifecycleOwner().also {
            it.lifecycle.currentState = chatActivity.lifecycle.currentState
            it.lifecycle.addObserver(messageInputViewModel)
        }
        // a video recording shows no microphone cloud, so it does not listen to the microphone
        if (!isVideo) {
            messageInputViewModel.startMicInput(chatActivity)
        }
        if (chatActivity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            showInterruptionIfPending()
        }
    }

    private fun hideLockedRecording() {
        isRecordingLocked = false
        messageInputViewModel.stopMediaPlayer()
        voiceRecordingLifecycle?.let {
            it.currentState = Lifecycle.State.DESTROYED
            it.removeObserver(messageInputViewModel)
        }
        voiceRecordingLifecycleOwner = null
        micInputPausedByStop = false
    }

    private fun onLockedRecordingStart() {
        // the mic input is stopped with the lifecycle, e.g. under the media viewer
        if (micInputPausedByStop && isRecordingLocked && isRecordingShown()) {
            messageInputViewModel.resumeMicInput(chatActivity)
        }
        micInputPausedByStop = false
    }

    private fun isRecordingShown() =
        chatViewModel.getVoiceRecordingInProgress.value == true &&
            !voiceRecording.isPreview &&
            !voiceRecording.isVideo

    private fun clearLockedRecording() {
        val isVideo = chatViewModel.activeRecordingMode == RecordInputMode.VIDEO
        val recorderActive = chatViewModel.activeVideoMessageRecorder?.isActive == true
        messageInputViewModel.stopMicInput()
        // A video recording is finished by CameraX later: ChatActivity.onVideoRecordingFinished releases the lock
        // and the in-progress state then, also when the recording failed or was cancelled.
        if (!clearsRecordingStateOnFinalize(isVideo, recorderActive)) {
            chatViewModel.setVoiceRecordingLocked(false)
            if (isVideo) {
                if (chatViewModel.getVoiceRecordingInProgress.value == true) {
                    chatViewModel.onVideoRecordingEnded()
                }
            } else {
                chatViewModel.stopAudioRecording()
            }
        }
        messageInputViewModel.stopMediaPlayer()
    }

    /**
     * The recording was stopped without the user, e.g. by leaving the app: shows what was recorded like after
     * stopping it by hand, so it can be played, sent or deleted.
     */
    private fun showInterruptionIfPending() {
        if (chatViewModel.voiceRecordingInterrupted.value != true) return
        chatViewModel.onVoiceRecordingInterruptionShown()
        showPreview()
        chatActivity.showSnackbar(R.string.nc_voice_message_recording_interrupted)
    }

    /** Shows the preview of a stopped recording instead of the running one. */
    private fun showPreview() {
        isSeeking = false
        messageInputViewModel.stopMicInput()
        voiceRecording = voiceRecording.copy(isPreview = true, progress = 0f)
    }

    private fun togglePreview() {
        if (!voiceRecording.isPreview) {
            chatViewModel.stopAudioRecording()
            showPreview()
        } else {
            messageInputViewModel.stopMediaPlayer()
            isSeeking = true
            messageInputViewModel.startMicInput(chatActivity)
            chatViewModel.startAudioRecording(chatActivity, chatActivity.currentConversation!!)
            voiceRecording = voiceRecording.copy(
                isPreview = false,
                isPlaying = false,
                recordingStartedAt = SystemClock.elapsedRealtime()
            )
        }
    }

    private fun togglePlayback() {
        if (messageInputViewModel.isVoicePreviewPlaying.value == true) {
            messageInputViewModel.stopMediaPlayer()
        } else {
            messageInputViewModel.startMediaPlayer(chatViewModel.getCurrentVoiceRecordFile())
        }
    }

    /** The lifecycle of a locked recording, which follows the chat while the recording is shown. */
    private class VoiceRecordingLifecycleOwner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    companion object {
        private val TAG = ChatMessageInput::class.java.simpleName
        private const val TYPING_DURATION_TO_SEND_NEXT_TYPING_MESSAGE = 10000L
        private const val TYPING_STARTED_SIGNALING_MESSAGE_TYPE = "startedTyping"
        private const val TYPING_STOPPED_SIGNALING_MESSAGE_TYPE = "stoppedTyping"
        private const val MENTION_SUGGESTION_LIMIT = 5
        private const val MENTION_REQUEST_ATTEMPTS = 4
        private const val MENTION_RETRY_DELAY_MS = 300L
        private const val HTTP_SERVER_ERROR = 500
        private const val MINIMUM_VOICE_RECORD_DURATION = 1000
        private const val VOICE_RECORD_CANCEL_SLIDER_X = -300
        private const val VOICE_RECORD_LOCK_THRESHOLD = 100f
        private const val INCREMENT = 8f
        private const val SEEK_LIMIT = VOICE_PREVIEW_MAX_PROGRESS - 2
    }
}
