/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

@file:Suppress("TooManyFunctions")

package com.nextcloud.talk.chat.ui

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.text.format.DateUtils
import android.view.ViewTreeObserver
import androidx.appcompat.view.ContextThemeWrapper
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.edit
import androidx.core.util.Consumer
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.emoji2.emojipicker.RecentEmojiProvider
import com.nextcloud.talk.R
import com.nextcloud.talk.models.json.mention.MentionDto
import com.nextcloud.talk.ui.CallStartedBanner
import com.nextcloud.talk.ui.theme.LocalViewThemeUtils
import com.nextcloud.talk.ui.theme.protectEmojiPickerScrollGesture
import com.nextcloud.talk.ui.theme.themeEmojiPickerCategoryTabs
import kotlinx.coroutines.delay

/** The message the next message replies to. */
data class QuotedMessageUi(val author: String, val text: String?, val imageUrl: String?)

/** A voice message recorded while the record button is held. */
data class HoldRecordingUi(
    /** [SystemClock.elapsedRealtime] when the recording started. */
    val startedAt: Long,
    val slideOffsetPx: Float
)

data class MessageInputBarState(
    val isReactionOnly: Boolean = false,
    val isOnline: Boolean = true,
    val hasCall: Boolean = false,
    /** Whether the record button records a video message instead of a voice message. */
    val isVideoRecording: Boolean = false,
    val quotedMessage: QuotedMessageUi? = null,
    val editedMessageText: String? = null,
    val isThreadCreation: Boolean = false,
    val hasScheduledMessages: Boolean = false,
    val isEmojiPickerVisible: Boolean = false,
    val holdRecording: HoldRecordingUi? = null,
    val mentionSearchTerm: String = "",
    val mentionSuggestions: List<MentionDto> = emptyList(),
    val mentionAvatarSource: MentionAvatarSource? = null,
    val canScheduleMessages: Boolean = false,
    val canScheduleSilently: Boolean = false,
    val imageAuthorization: String? = null
)

/** Touch events of the record button, with positions relative to the button in pixels. */
sealed interface RecordGesture {
    data class Down(val x: Float) : RecordGesture
    data class Move(val x: Float, val y: Float) : RecordGesture
    data object Up : RecordGesture
    data object Cancel : RecordGesture
}

enum class SendOption {
    WITHOUT_NOTIFICATION,
    LATER,
    LATER_WITHOUT_NOTIFICATION
}

data class MessageInputBarCallbacks(
    val onAttachmentClick: () -> Unit = {},
    val onAttachmentLongClick: () -> Unit = {},
    val onToggleEmojiPicker: () -> Unit = {},
    val onHideEmojiPicker: () -> Unit = {},
    val onEmojiPicked: (String) -> Unit = {},
    val onSend: () -> Unit = {},
    val onSendOption: (SendOption) -> Unit = {},
    val onSubmitEdit: () -> Unit = {},
    val onCancelEdit: () -> Unit = {},
    val onCancelReply: () -> Unit = {},
    val onCancelThread: () -> Unit = {},
    val onSubmitThread: () -> Unit = {},
    val onScheduledMessagesClick: () -> Unit = {},
    val onMentionClick: (MentionDto) -> Unit = {},
    val onRecordGesture: (RecordGesture) -> Unit = {},
    val onRecordClick: () -> Unit = {},
    val onImageReceived: (Uri) -> Unit = {},
    val onJoinVideoCall: () -> Unit = {},
    val onJoinAudioCall: () -> Unit = {}
)

private enum class EndButton {
    SEND,
    RECORD,
    THREAD,
    EDIT
}

@Suppress("LongMethod")
@Composable
fun MessageInputBar(
    state: MessageInputBarState,
    inputText: MessageInputText,
    threadTitle: TextFieldState,
    callbacks: MessageInputBarCallbacks,
    modifier: Modifier = Modifier
) {
    val viewThemeUtils = LocalViewThemeUtils.current
    var anchorWidthPx by remember { mutableIntStateOf(0) }
    var anchorTopPx by remember { mutableFloatStateOf(0f) }
    // the popup has its own window, so it has to be hidden along with the view of the input
    val isViewShown = rememberIsViewShown()

    Column(modifier = modifier.fillMaxWidth()) {
        if (state.hasCall) {
            Box(modifier = Modifier.padding(horizontal = halfMargin, vertical = margin)) {
                CallStartedBanner(
                    viewThemeUtils = viewThemeUtils,
                    onJoinVideoCall = callbacks.onJoinVideoCall,
                    onJoinAudioCall = callbacks.onJoinAudioCall
                )
            }
        }

        Box(
            modifier = Modifier
                .padding(start = halfMargin, end = halfMargin, bottom = halfMargin)
                .onGloballyPositioned {
                    anchorWidthPx = it.size.width
                    anchorTopPx = it.positionInWindow().y
                }
        ) {
            // the popup has to fit above the input, it must not cover it
            val suggestionsMaxHeight = with(LocalDensity.current) { anchorTopPx.toDp() }
            val showSuggestions = isViewShown &&
                state.holdRecording == null &&
                state.mentionSuggestions.isNotEmpty() &&
                suggestionsMaxHeight >= minClickableArea
            if (showSuggestions && state.mentionAvatarSource != null) {
                Popup(
                    popupPositionProvider = AboveAnchorPositionProvider,
                    properties = PopupProperties(focusable = false)
                ) {
                    MentionSuggestionList(
                        suggestions = state.mentionSuggestions,
                        query = state.mentionSearchTerm,
                        avatarSource = state.mentionAvatarSource,
                        onSuggestionClick = callbacks.onMentionClick,
                        modifier = Modifier
                            .width(with(LocalDensity.current) { anchorWidthPx.toDp() })
                            .heightIn(max = suggestionsMaxHeight)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(cardCornerRadius),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column {
                    state.editedMessageText?.let { EditHeader(it, callbacks.onCancelEdit) }
                    if (state.isThreadCreation) {
                        ThreadHeader(threadTitle, callbacks.onCancelThread)
                    }
                    if (state.isReactionOnly) {
                        Text(
                            text = stringResource(R.string.nc_channel_only_moderators_can_post),
                            color = colorResource(R.color.medium_emphasis_text),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(margin)
                        )
                    } else {
                        state.quotedMessage?.let {
                            QuotedMessage(it, state.imageAuthorization, callbacks.onCancelReply)
                        }
                        InputRow(state, inputText, threadTitle, callbacks)
                    }
                    if (state.isEmojiPickerVisible) {
                        EmojiPicker(onEmojiPicked = callbacks.onEmojiPicked)
                    }
                }
            }
        }
    }
}

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
private fun InputRow(
    state: MessageInputBarState,
    inputText: MessageInputText,
    threadTitle: TextFieldState,
    callbacks: MessageInputBarCallbacks
) {
    val hasText = inputText.state.text.isNotEmpty()
    val endButton = when {
        state.editedMessageText != null -> EndButton.EDIT
        state.isThreadCreation -> EndButton.THREAD
        hasText -> EndButton.SEND
        else -> EndButton.RECORD
    }
    val isThreadSubmitEnabled = hasText && threadTitle.text.isNotEmpty()
    val holdRecording = state.holdRecording
    val showAttachment = endButton == EndButton.SEND || endButton == EndButton.RECORD
    val showSchedule = endButton == EndButton.RECORD &&
        state.hasScheduledMessages &&
        state.isOnline &&
        holdRecording == null

    val focusRequester = remember { FocusRequester() }

    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            // the text field stays while a recording is held, so its focus and with it the keyboard are kept
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = if (holdRecording != null) {
                        Modifier.alpha(0f).clearAndSetSemantics {}
                    } else {
                        Modifier
                    }
                ) {
                    if (showAttachment) {
                        AttachmentButton(
                            enabled = state.isOnline,
                            onClick = callbacks.onAttachmentClick,
                            onLongClick = callbacks.onAttachmentLongClick
                        )
                    }
                    SmileyButton(state.isEmojiPickerVisible, focusRequester, callbacks.onToggleEmojiPicker)
                    MessageTextField(
                        inputText = inputText,
                        onInputClick = { if (state.isEmojiPickerVisible) callbacks.onHideEmojiPicker() },
                        onImageReceived = callbacks.onImageReceived,
                        onCtrlEnter = {
                            val submit = when {
                                endButton == EndButton.EDIT -> callbacks.onSubmitEdit
                                endButton == EndButton.THREAD && isThreadSubmitEnabled -> callbacks.onSubmitThread
                                endButton == EndButton.SEND -> callbacks.onSend
                                else -> null
                            }
                            submit?.invoke()
                            submit != null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                    )
                }
                if (holdRecording != null) {
                    HoldRecordingContent(holdRecording, state.isVideoRecording, modifier = Modifier.fillMaxWidth())
                    // takes the touches meant for the hidden buttons and text field
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                    )
                }
            }
            if (showSchedule) {
                InputIconButton(
                    iconRes = R.drawable.outline_schedule_24,
                    contentDescription = stringResource(R.string.nc_schedule_message),
                    onClick = callbacks.onScheduledMessagesClick
                )
            }
            when (endButton) {
                EndButton.EDIT -> InputIconButton(
                    iconRes = R.drawable.ic_check_24,
                    contentDescription = stringResource(R.string.nc_send_edit_message),
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = callbacks.onSubmitEdit
                )

                EndButton.THREAD -> InputIconButton(
                    iconRes = R.drawable.outline_forum_24,
                    contentDescription = stringResource(R.string.start_thread),
                    tint = MaterialTheme.colorScheme.secondary,
                    enabled = isThreadSubmitEnabled,
                    onClick = callbacks.onSubmitThread
                )

                EndButton.SEND -> SendButton(state, callbacks)

                EndButton.RECORD -> RecordButton(
                    visible = state.isOnline,
                    isVideo = state.isVideoRecording,
                    onGesture = callbacks.onRecordGesture,
                    onAccessibilityClick = callbacks.onRecordClick
                )
            }
        }
        if (holdRecording == null && inputText.state.text.length >= inputText.maxLength) {
            Text(
                text = stringResource(R.string.nc_limit_hit, inputText.maxLength.toString()),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = margin, end = margin, bottom = quarterMargin)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageTextField(
    inputText: MessageInputText,
    onInputClick: () -> Unit,
    onImageReceived: (Uri) -> Unit,
    /** Submits the message for Ctrl+Enter. Returns false if there is nothing to submit. */
    onCtrlEnter: () -> Boolean,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val currentOnInputClick by rememberUpdatedState(onInputClick)
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect {
            if (it is PressInteraction.Release) currentOnInputClick()
        }
    }
    val maxHeight = LocalWindowInfo.current.containerDpSize.height / MAX_INPUT_HEIGHT_DIVISOR
    val chipTextStyle = MaterialTheme.typography.bodyLarge.copy(
        color = MaterialTheme.colorScheme.onSurface,
        lineHeight = TextUnit.Unspecified
    )
    // every line is high enough for a mention chip, which is centered on it
    val textStyle = chipTextStyle.copy(
        lineHeight = rememberMentionChipLineHeight(chipTextStyle),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    )
    val outputTransformation = rememberMentionChipsTransformation(inputText, chipTextStyle)
    val scrollState = rememberScrollState()
    var textLayout by remember { mutableStateOf<(() -> TextLayoutResult?)?>(null) }

    BasicTextField(
        state = inputText.state,
        inputTransformation = inputText.inputTransformation,
        outputTransformation = outputTransformation,
        textStyle = textStyle,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = true),
        lineLimits = TextFieldLineLimits.MultiLine(),
        onTextLayout = { getResult -> textLayout = getResult },
        scrollState = scrollState,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = minClickableArea, max = maxHeight)
            .contentReceiver { content -> content.consumeImages(onImageReceived) }
            .onPreviewKeyEvent { event ->
                val isSendChord = event.type == KeyEventType.KeyDown &&
                    event.isCtrlPressed &&
                    (event.key == Key.Enter || event.key == Key.NumPadEnter)
                isSendChord && onCtrlEnter()
            },
        decorator = { innerTextField ->
            // clipped outside of the padding, so the mention chips, which are higher than a line, aren't cut off
            Box(
                modifier = Modifier
                    .clipToBounds()
                    .padding(vertical = inputVerticalPadding),
                contentAlignment = Alignment.CenterStart
            ) {
                if (inputText.state.text.isEmpty()) {
                    Text(
                        text = stringResource(R.string.nc_hint_enter_a_message),
                        style = textStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                MentionChipsLayer(inputText, chipTextStyle, { textLayout?.invoke() }, scrollState, innerTextField)
            }
        }
    )
}

/** Hands images committed by the keyboard, e.g. GIFs, to [onImageReceived] instead of inserting them as text. */
@OptIn(ExperimentalFoundationApi::class)
private fun TransferableContent.consumeImages(onImageReceived: (Uri) -> Unit): TransferableContent? {
    if (source != TransferableContent.Source.Keyboard || !hasMediaType(MediaType.Image)) return this
    return consume { item ->
        val uri = item.uri
        if (uri != null) onImageReceived(uri)
        uri != null
    }
}

@Composable
private fun SmileyButton(isEmojiPickerVisible: Boolean, focusRequester: FocusRequester, onToggle: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    InputIconButton(
        iconRes = if (isEmojiPickerVisible) {
            R.drawable.ic_baseline_keyboard_24
        } else {
            R.drawable.ic_insert_emoticon_black_24dp
        },
        contentDescription = stringResource(
            if (isEmojiPickerVisible) R.string.nc_show_keyboard else R.string.nc_add_emojis
        ),
        onClick = {
            if (isEmojiPickerVisible) {
                focusRequester.requestFocus()
                keyboard?.show()
            } else {
                keyboard?.hide()
            }
            onToggle()
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AttachmentButton(enabled: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(minClickableArea)
            .alpha(if (enabled) 1f else 0f)
            .combinedClickable(
                enabled = enabled,
                interactionSource = null,
                indication = ripple(bounded = false),
                role = Role.Button,
                onClickLabel = stringResource(R.string.nc_add_attachment),
                onClick = onClick,
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_baseline_attach_file_24),
            contentDescription = stringResource(R.string.nc_add_attachment),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SendButton(state: MessageInputBarState, callbacks: MessageInputBarCallbacks) {
    var showMenu by remember { mutableStateOf(false) }
    Box {
        Box(
            modifier = Modifier
                .size(minClickableArea)
                .combinedClickable(
                    interactionSource = null,
                    indication = ripple(bounded = false),
                    role = Role.Button,
                    onClick = callbacks.onSend,
                    onLongClick = { showMenu = true }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_send_24px),
                contentDescription = stringResource(R.string.nc_description_send_message_button),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            SendOptionItem(
                iconRes = R.drawable.ic_baseline_notifications_off_24,
                text = stringResource(R.string.send_without_notification),
                visible = true
            ) {
                showMenu = false
                callbacks.onSendOption(SendOption.WITHOUT_NOTIFICATION)
            }
            SendOptionItem(
                iconRes = R.drawable.outline_schedule_send_24,
                text = stringResource(R.string.nc_send_later),
                visible = state.isOnline && state.canScheduleMessages
            ) {
                showMenu = false
                callbacks.onSendOption(SendOption.LATER)
            }
            SendOptionItem(
                iconRes = R.drawable.outline_schedule_send_24,
                text = stringResource(R.string.nc_schedule_message_without_notification),
                visible = state.isOnline && state.canScheduleSilently
            ) {
                showMenu = false
                callbacks.onSendOption(SendOption.LATER_WITHOUT_NOTIFICATION)
            }
        }
    }
}

@Composable
private fun SendOptionItem(@DrawableRes iconRes: Int, text: String, visible: Boolean, onClick: () -> Unit) {
    if (!visible) return
    DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(painter = painterResource(iconRes), contentDescription = null) },
        onClick = onClick
    )
}

@Composable
private fun RecordButton(
    visible: Boolean,
    isVideo: Boolean,
    onGesture: (RecordGesture) -> Unit,
    onAccessibilityClick: () -> Unit
) {
    val currentOnGesture by rememberUpdatedState(onGesture)
    val description = stringResource(
        if (isVideo) R.string.nc_description_record_video else R.string.nc_description_record_voice
    )
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(
        modifier = Modifier
            .size(minClickableArea)
            .onGloballyPositioned { coordinates = it }
            .alpha(if (visible) 1f else 0f)
            .then(
                if (visible) {
                    Modifier.semantics {
                        contentDescription = description
                        role = Role.Button
                        // a click which does not come from a touch (TalkBack, Switch Access, keyboard)
                        onClick {
                            onAccessibilityClick()
                            true
                        }
                    }
                } else {
                    Modifier.clearAndSetSemantics {}
                }
            )
            .then(
                if (visible) {
                    // the button is at the edge of the screen: sliding from it must not start the back gesture
                    Modifier.systemGestureExclusion().recordGestures({ coordinates }, { currentOnGesture(it) })
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(
                if (isVideo) R.drawable.ic_baseline_videocam_24 else R.drawable.ic_baseline_mic_24
            ),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Reports the touches of the record button to [onGesture]. Positions are taken on the screen, relative to where the
 * button was when it was pressed, as the button moves when e.g. the keyboard is hidden for the recording.
 */
private fun Modifier.recordGestures(coordinates: () -> LayoutCoordinates?, onGesture: (RecordGesture) -> Unit) =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            val buttonCoordinates = coordinates()?.takeIf { it.isAttached }
            val origin = buttonCoordinates?.localToScreen(Offset.Zero)
            val positionAtDown = { position: Offset ->
                if (origin != null && buttonCoordinates.isAttached) {
                    buttonCoordinates.localToScreen(position) - origin
                } else {
                    position
                }
            }
            onGesture(RecordGesture.Down(down.position.x))
            var isFinished = false
            try {
                while (!isFinished) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.changedToUpIgnoreConsumed()) {
                        change.consume()
                        onGesture(RecordGesture.Up)
                        isFinished = true
                    } else if (change.positionChanged()) {
                        change.consume()
                        val position = positionAtDown(change.position)
                        onGesture(RecordGesture.Move(position.x, position.y))
                    }
                }
            } finally {
                if (!isFinished) onGesture(RecordGesture.Cancel)
            }
        }
    }

@Composable
private fun HoldRecordingContent(recording: HoldRecordingUi, isVideo: Boolean, modifier: Modifier = Modifier) {
    val blink by rememberInfiniteTransition(label = "recording").animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(BLINK_DURATION_MILLIS, easing = LinearEasing), RepeatMode.Reverse),
        label = "recordingBlink"
    )
    val density = LocalDensity.current
    Row(modifier = modifier.height(minClickableArea), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(minClickableArea), contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(
                    if (isVideo) R.drawable.ic_baseline_videocam_24 else R.drawable.ic_baseline_mic_red_24
                ),
                contentDescription = stringResource(
                    if (isVideo) {
                        R.string.nc_description_record_video
                    } else {
                        R.string.nc_microphone_enabled_audio_recording
                    }
                ),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.alpha(blink)
            )
        }
        RecordingDuration(recording.startedAt, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // the text slides out of sight behind the duration instead of over it
        Box(modifier = Modifier.weight(1f).clipToBounds(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.nc_voice_message_slide_to_cancel),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 16.sp,
                maxLines = 1,
                modifier = Modifier.offset {
                    IntOffset((with(density) { slideTextOffset.toPx() } + recording.slideOffsetPx).toInt(), 0)
                }
            )
        }
    }
}

/** The time since [startedAt], an [SystemClock.elapsedRealtime], counted up like a chronometer. */
@Composable
fun RecordingDuration(startedAt: Long, color: Color, modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(startedAt) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(DURATION_TICK_MILLIS - (now - startedAt) % DURATION_TICK_MILLIS)
        }
    }
    Text(
        text = DateUtils.formatElapsedTime(((now - startedAt) / DURATION_TICK_MILLIS).coerceAtLeast(0)),
        color = color,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(horizontal = 5.dp)
    )
}

@Composable
private fun EmojiPicker(onEmojiPicked: (String) -> Unit) {
    val backgroundColor = MaterialTheme.colorScheme.surfaceContainerLow
    val selectedTabColor = MaterialTheme.colorScheme.primary
    val unselectedTabColor = MaterialTheme.colorScheme.onSurfaceVariant
    val currentOnEmojiPicked by rememberUpdatedState(onEmojiPicked)
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(emojiPickerHeight),
        factory = { context ->
            EmojiPickerView(ContextThemeWrapper(context, R.style.ThemeOverlay_App_EmojiPicker))
                .apply {
                    setBackgroundColor(backgroundColor.toArgb())
                    setRecentEmojiProvider(MessageInputRecentEmojiProvider(context))
                    setOnEmojiPickedListener(Consumer { item -> currentOnEmojiPicked(item.emoji) })
                    themeEmojiPickerCategoryTabs(this, selectedTabColor.toArgb(), unselectedTabColor.toArgb())
                    protectEmojiPickerScrollGesture(this)
                }
        }
    )
}

@Composable
internal fun InputIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    enabled: Boolean = true
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(minClickableArea)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = tint
        )
    }
}

/** Places a popup right above its anchor, with the anchor's start edge. */
private object AboveAnchorPositionProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset = IntOffset(anchorBounds.left, (anchorBounds.top - popupContentSize.height).coerceAtLeast(0))
}

private class MessageInputRecentEmojiProvider(context: Context) : RecentEmojiProvider {
    private val prefs = context.getSharedPreferences("recent_emojis", Context.MODE_PRIVATE)

    override fun recordSelection(emoji: String) {
        val updated = listOf(emoji) + getStoredList().filterNot { it == emoji }
        prefs.edit { putString("recent", updated.take(MAX_STORED_RECENT_EMOJIS).joinToString(",")) }
    }

    override suspend fun getRecentEmojiList(): List<String> = getStoredList()

    private fun getStoredList(): List<String> =
        prefs.getString("recent", null)
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?: emptyList()

    companion object {
        private const val MAX_STORED_RECENT_EMOJIS = 20
    }
}

internal val minClickableArea = 48.dp
private val margin = 16.dp
internal val halfMargin = 8.dp
private val quarterMargin = 4.dp
private val cardCornerRadius = 24.dp
private val inputVerticalPadding = 12.dp
private val emojiPickerHeight = 250.dp
private val slideTextOffset = 30.dp
private const val DISABLED_ALPHA = 0.7f
internal const val LINE_SPACING = 1.2f
private const val MAX_INPUT_HEIGHT_DIVISOR = 3
private const val BLINK_DURATION_MILLIS = 750
private const val DURATION_TICK_MILLIS = 1000L

/** Whether the view that hosts the composition is shown, i.e. it and all its ancestors are visible. */
@Composable
private fun rememberIsViewShown(): Boolean {
    val view = LocalView.current
    var isShown by remember(view) { mutableStateOf(view.isShown) }
    DisposableEffect(view) {
        val listener = ViewTreeObserver.OnGlobalLayoutListener { isShown = view.isShown }
        view.viewTreeObserver.addOnGlobalLayoutListener(listener)
        onDispose { view.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
    }
    return isShown
}
