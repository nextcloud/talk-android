/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2017-2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.ui.chat

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateBounds
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.core.graphics.ColorUtils
import coil.compose.AsyncImage
import com.nextcloud.talk.R
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.chat.ChatActivity
import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.chat.ui.model.ChatMessageUi
import com.nextcloud.talk.chat.ui.model.MessageReactionUi
import com.nextcloud.talk.chat.ui.model.MessageStatusIcon
import com.nextcloud.talk.chat.ui.model.MessageTypeContent
import com.nextcloud.talk.contacts.loadImage
import com.nextcloud.talk.ui.ActorAvatarImage
import com.nextcloud.talk.ui.theme.LocalViewThemeUtils
import com.nextcloud.talk.utils.CharacterAvatarUtils
import com.nextcloud.talk.utils.DateUtils
import com.nextcloud.talk.utils.DisplayUtils
import com.nextcloud.talk.utils.TextMatchers
import java.time.LocalDate
import coil.request.ImageRequest
import com.nextcloud.talk.ui.withAuthHeader
import kotlin.math.roundToInt

private val regularTextSize = 16.sp
private val timeTextSize = 12.sp
private val authorTextSize = 12.sp
private const val LINE_SPACING = 1.2f
private const val SINGLE_EMOJI_SIZE_MULTIPLIER = 2.5f
private const val HALF_OPACITY = 127
private const val MESSAGE_LENGTH_THRESHOLD = 25
private const val ANIMATED_BLINK = 500
private const val MESSAGE_BUBBLE_MAX_WIDTH_FRACTION = 0.8f

private val TAG = ChatActivity::class.java.simpleName

private val bubbleRadiusBig = 10.dp
private val bubbleRadiusSmall = 2.dp
private val quoteThumbnailSize = 40.dp
private val quoteIconContainerRadius = 8.dp
private val quoteIconSize = 24.dp

private val reactionRadius = 50.dp
private const val REACTION_COLOR_ANIMATION_MILLIS = 150
private const val REACTION_APPEARANCE_ANIMATION_MILLIS = 90
private const val REACTION_APPEARANCE_INITIAL_SCALE = 0.85f
private const val REACTION_APPEARANCE_INITIAL_ALPHA = 0.7f
private val reactionChipHeight = 28.dp
private val reactionOverlap = reactionChipHeight / 2

internal val LocalReactionClickHandler = compositionLocalOf<(Int, String) -> Unit> { { _, _ -> } }
internal val LocalReactionLongClickHandler = compositionLocalOf<(Int) -> Unit> { {} }
internal val LocalOpenThreadHandler = compositionLocalOf<(Int) -> Unit> { {} }
internal val LocalQuotedMessageClickHandler = compositionLocalOf<(Int) -> Unit> { {} }
internal val LocalMessageLongClickHandler = compositionLocalOf<(Int) -> Unit> { {} }
internal val LocalHighlightSearchTerm = compositionLocalOf<String?> { null }
internal val LocalShowThreadButton = compositionLocalOf { true }
internal val LocalAvatarClickHandler = compositionLocalOf<(Int) -> Unit> { {} }

/**
 * How far a message in a group is shown like a single one, from 0 to 1: the corners of its bubble on the side of its
 * group are rounded, and in a group chat its sender is shown, in a color that can be read on the dimmed chat. The
 * message context menu animates its copy of the message with it, so that it is clear whose message it is.
 */
internal val LocalUngroupedFraction = compositionLocalOf<() -> Float> { { 0f } }

/** Told where the bubble of a message is placed: the message context menu aligns its popups with it. */
internal val LocalMessageBubblePlaced = compositionLocalOf<((LayoutCoordinates) -> Unit)?> { null }

/** Most lines the text of a message shows before it is ellipsized, e.g. in the message context menu. */
internal val LocalMessageTextMaxLines = compositionLocalOf { Int.MAX_VALUE }

/** Radius of a bubble corner that is [small] while [isGrouped], see [LocalUngroupedFraction]. */
internal fun groupedCornerRadius(isGrouped: Boolean, small: Dp, big: Dp, rounding: Float): Dp =
    if (isGrouped) lerp(small, big, rounding) else big

private enum class MetadataLayoutMode {
    CAPTION,
    OVERLAY,
    INLINE,
    BELOW
}

private fun resolveMetadataLayoutMode(
    captionText: String?,
    forceTimeOverlay: Boolean,
    showInlineMetadata: Boolean
): MetadataLayoutMode =
    when {
        captionText != null -> MetadataLayoutMode.CAPTION
        forceTimeOverlay -> MetadataLayoutMode.OVERLAY
        showInlineMetadata -> MetadataLayoutMode.INLINE
        else -> MetadataLayoutMode.BELOW
    }

private fun shouldShowTimeNextToContent(
    message: ChatMessageUi,
    forceTimeBelow: Boolean,
    forceTimeOverlay: Boolean,
    showQuote: Boolean
): Boolean {
    val containsLinebreak = message.message.contains("\n") || message.message.contains("\r")
    val shouldShowTimeBelowContent = forceTimeBelow ||
        forceTimeOverlay ||
        message.hasMentionChips() ||
        showQuote ||
        containsLinebreak ||
        message.isEdited

    return !shouldShowTimeBelowContent && (message.message.length < MESSAGE_LENGTH_THRESHOLD)
}

private val mentionChipTypes = setOf("user", "guest", "call", "user-group", "email", "circle")

private fun ChatMessageUi.hasMentionChips(): Boolean =
    messageParameters.any { (key, parameter) ->
        plainMessage.contains("{$key}") && parameter["type"] in mentionChipTypes
    }

@Suppress("Detekt.LongMethod", "LongParameterList")
@Composable
fun MessageScaffold(
    uiMessage: ChatMessageUi,
    conversationThreadId: Long? = null,
    includePadding: Boolean = true,
    isOneToOneConversation: Boolean = true,
    captionText: String? = null,
    forceTimeBelow: Boolean = false,
    forceTimeOverlay: Boolean = false,
    bubbleColor: Color? = null,
    contentWidthFraction: (availableWidth: Dp) -> Float = { 1f },
    content: @Composable () -> Unit
) {
    val incoming = uiMessage.incoming
    val context = LocalContext.current
    val viewThemeUtils = LocalViewThemeUtils.current
    val isInspectionMode = LocalInspectionMode.current
    val primaryContainer = colorScheme.primaryContainer
    val resolvedBubbleColor = remember(bubbleColor, incoming, uiMessage.isDeleted, isInspectionMode, primaryContainer) {
        bubbleColor ?: if (incoming) {
            val colorRes = if (uiMessage.isDeleted) {
                R.color.bg_message_list_incoming_bubble_deleted
            } else {
                R.color.bg_message_list_incoming_bubble
            }
            Color(getColorFromTheme(context, colorRes))
        } else {
            if (isInspectionMode) {
                primaryContainer
            } else {
                val colorInt = viewThemeUtils.talk
                    .getOutgoingMessageBubbleColor(context, uiMessage.isDeleted, false)
                if (uiMessage.isDeleted) {
                    Color(ColorUtils.setAlphaComponent(colorInt, HALF_OPACITY))
                } else {
                    Color(colorInt)
                }
            }
        }
    }

    val showQuote = !uiMessage.isDeleted &&
        uiMessage.parentMessage?.let {
            it.id.toLong() != conversationThreadId
        } ?: false

    val showInlineMetadata = shouldShowTimeNextToContent(
        message = uiMessage,
        forceTimeBelow = forceTimeBelow,
        forceTimeOverlay = forceTimeOverlay,
        showQuote = showQuote
    )
    val metadataLayoutMode = resolveMetadataLayoutMode(
        captionText = captionText,
        forceTimeOverlay = forceTimeOverlay,
        showInlineMetadata = showInlineMetadata
    )

    val rounding = LocalUngroupedFraction.current()
    val shape = remember(incoming, uiMessage.isGrouped, uiMessage.isGroupedWithNext, rounding) {
        val groupedSideTop = groupedCornerRadius(uiMessage.isGrouped, bubbleRadiusSmall, bubbleRadiusBig, rounding)
        val groupedSideBottom =
            groupedCornerRadius(uiMessage.isGroupedWithNext, bubbleRadiusSmall, bubbleRadiusBig, rounding)
        if (incoming) {
            RoundedCornerShape(
                topStart = groupedSideTop,
                topEnd = bubbleRadiusBig,
                bottomEnd = bubbleRadiusBig,
                bottomStart = groupedSideBottom
            )
        } else {
            RoundedCornerShape(
                topStart = bubbleRadiusBig,
                topEnd = groupedSideTop,
                bottomEnd = groupedSideBottom,
                bottomStart = bubbleRadiusBig
            )
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val messageBubbleMaxWidth = maxWidth * MESSAGE_BUBBLE_MAX_WIDTH_FRACTION
        val resolvedContentMinWidth = messageBubbleMaxWidth * contentWidthFraction(messageBubbleMaxWidth)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (incoming) Arrangement.Start else Arrangement.End
        ) {
            MessageLeadingDecoration(
                uiMessage = uiMessage,
                isOneToOneConversation = isOneToOneConversation
            )
            MessageBubbleWithReactions(
                uiMessage = uiMessage,
                incoming = incoming,
                includePadding = includePadding,
                isOneToOneConversation = isOneToOneConversation,
                conversationThreadId = conversationThreadId,
                maxBubbleWidth = messageBubbleMaxWidth,
                shape = shape,
                resolvedBubbleColor = resolvedBubbleColor,
                metadataLayoutMode = metadataLayoutMode,
                captionText = captionText,
                showInlineMetadata = showInlineMetadata,
                showQuote = showQuote,
                contentMinWidth = resolvedContentMinWidth,
                content = content
            )
        }
    }
}

/** How far the sender of [uiMessage] is shown, see [LocalUngroupedFraction]. */
@Composable
private fun senderFraction(uiMessage: ChatMessageUi): Float =
    if (uiMessage.isGrouped) LocalUngroupedFraction.current() else 1f

@Composable
private fun RowScope.MessageLeadingDecoration(uiMessage: ChatMessageUi, isOneToOneConversation: Boolean) {
    val onAvatarClick = LocalAvatarClickHandler.current
    val senderFraction = senderFraction(uiMessage)
    if (uiMessage.incoming && isOneToOneConversation && senderFraction > 0f) {
        val avatarModifier = Modifier
            .graphicsLayer { alpha = senderFraction }
            .size(48.dp)
            .align(Alignment.Top)
            .padding(end = 8.dp)
            .then(
                if (uiMessage.actorType == "users") {
                    Modifier.combinedClickable(onClick = { onAvatarClick(uiMessage.id) })
                } else {
                    Modifier
                }
            )
        val guestLabel = stringResource(R.string.nc_guest)
        // Guests, email participants and bots have no avatar on the server, so theirs is drawn here
        val actorAvatar = remember(uiMessage.actorType, uiMessage.actorId, uiMessage.actorDisplayName, guestLabel) {
            CharacterAvatarUtils.avatarFor(
                actorType = uiMessage.actorType,
                actorId = uiMessage.actorId,
                displayName = uiMessage.actorDisplayName,
                guestLabel = guestLabel
            )
        }

        if (actorAvatar != null) {
            ActorAvatarImage(avatar = actorAvatar, modifier = avatarModifier)
        } else {
            val errorPlaceholderImage: Int = R.drawable.account_circle_96dp
            val avatarContext = LocalContext.current
            val darkTheme = DisplayUtils.isDarkModeOn(avatarContext)
            val avatarAuthHeader = uiMessage.authHeader.takeIf {
                uiMessage.actorType == ChatMessage.ACTOR_TYPE_FEDERATED_USERS
            }
            val avatarUrl = remember(
                uiMessage.actorType,
                uiMessage.actorId,
                uiMessage.activeUserBaseUrl,
                uiMessage.roomToken,
                darkTheme
            ) {
                uiMessage.avatarUrl(darkTheme)
            }
            val loadedImage = remember(avatarUrl, avatarAuthHeader) {
                loadImage(avatarUrl, avatarContext, errorPlaceholderImage, avatarAuthHeader)
            }
            AsyncImage(
                model = loadedImage,
                contentDescription = stringResource(R.string.user_avatar),
                modifier = avatarModifier
            )
        }
    } else if (uiMessage.incoming && isOneToOneConversation) {
        Spacer(Modifier.width(48.dp))
    } else if (uiMessage.incoming) {
        Spacer(Modifier.width(8.dp))
    }
}

/** Name of the sender above the bubble, turning light while the message is lifted out onto the dimmed chat. */
@Composable
private fun SenderName(uiMessage: ChatMessageUi) {
    val senderFraction = senderFraction(uiMessage)
    if (senderFraction == 0f) return
    val color = lerp(colorScheme.onSurfaceVariant, Color.White, LocalUngroupedFraction.current())
    Text(
        text = uiMessage.actorDisplayName,
        fontSize = authorTextSize,
        color = color,
        modifier = Modifier
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, (placeable.height * senderFraction).roundToInt()) {
                    placeable.placeRelativeWithLayer(0, 0) { alpha = senderFraction }
                }
            }
            .padding(start = 4.dp, bottom = 2.dp)
    )
}

@Suppress("LongParameterList")
@Composable
private fun MessageBubbleWithReactions(
    uiMessage: ChatMessageUi,
    incoming: Boolean,
    includePadding: Boolean,
    isOneToOneConversation: Boolean,
    conversationThreadId: Long?,
    maxBubbleWidth: Dp,
    shape: RoundedCornerShape,
    resolvedBubbleColor: Color,
    metadataLayoutMode: MetadataLayoutMode,
    captionText: String?,
    showInlineMetadata: Boolean,
    showQuote: Boolean,
    contentMinWidth: Dp,
    content: @Composable () -> Unit
) {
    val bubbleModifier = Modifier
        .defaultMinSize(60.dp, 40.dp)
        .widthIn(60.dp, maxBubbleWidth)

    val hasReactionsOrThread = uiMessage.reactions.isNotEmpty() ||
        isFirstMessageOfThreadInNormalChat(uiMessage, conversationThreadId)

    Column(horizontalAlignment = if (incoming) Alignment.Start else Alignment.End) {
        if (incoming && isOneToOneConversation) {
            SenderName(uiMessage)
        }
        val onBubblePlaced = LocalMessageBubblePlaced.current
        Surface(
            modifier = bubbleModifier
                .openMenuOnClick(uiMessage.id)
                .then(if (onBubblePlaced != null) Modifier.onGloballyPositioned(onBubblePlaced) else Modifier),
            color = resolvedBubbleColor,
            contentColor = colorScheme.onSurface,
            shape = shape
        ) {
            MessageBubbleContent(
                uiMessage = uiMessage,
                includePadding = includePadding,
                conversationThreadId = conversationThreadId,
                metadataLayoutMode = metadataLayoutMode,
                captionText = captionText,
                showInlineMetadata = showInlineMetadata,
                showQuote = showQuote,
                contentMinWidth = contentMinWidth,
                contentMaxWidth = maxBubbleWidth,
                content = content
            )
        }
        if (hasReactionsOrThread) {
            PinnedReactionsRow(
                uiMessage = uiMessage,
                conversationThreadId = conversationThreadId,
                modifier = Modifier
                    .offset(y = -reactionOverlap)
                    .padding(horizontal = 8.dp)
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun MessageBubbleContent(
    uiMessage: ChatMessageUi,
    includePadding: Boolean,
    conversationThreadId: Long?,
    metadataLayoutMode: MetadataLayoutMode,
    captionText: String?,
    showInlineMetadata: Boolean,
    showQuote: Boolean,
    contentMinWidth: Dp,
    contentMaxWidth: Dp,
    content: @Composable () -> Unit
) {
    val bubbleContentModifier = if (includePadding) {
        Modifier.padding(10.dp, 4.dp, 10.dp, 4.dp)
    } else {
        Modifier
    }

    Column(
        modifier = bubbleContentModifier,
        verticalArrangement = Arrangement.Center
    ) {
        MessageHeader(
            uiMessage = uiMessage,
            paddingAlreadyApplied = includePadding,
            showQuote = showQuote,
            conversationThreadId = conversationThreadId,
            contentMinWidth = contentMinWidth
        )
        MessageBodyWithMetadata(
            uiMessage = uiMessage,
            metadataLayoutMode = metadataLayoutMode,
            captionText = captionText,
            showInlineMetadata = showInlineMetadata,
            contentMinWidth = contentMinWidth,
            contentMaxWidth = contentMaxWidth,
            content = content
        )
    }
}

@Composable
private fun MessageHeader(
    uiMessage: ChatMessageUi,
    paddingAlreadyApplied: Boolean,
    showQuote: Boolean,
    conversationThreadId: Long?,
    contentMinWidth: Dp
) {
    if (showQuote) {
        uiMessage.parentMessage?.let {
            CommonMessageQuote(it, contentMinWidth = contentMinWidth)
        }
    }

    ThreadTitle(
        message = uiMessage,
        conversationThreadId = conversationThreadId,
        padding = if (paddingAlreadyApplied) 0.dp else 8.dp
    )
}

@Suppress("LongParameterList")
@Composable
private fun ColumnScope.MessageBodyWithMetadata(
    uiMessage: ChatMessageUi,
    metadataLayoutMode: MetadataLayoutMode,
    captionText: String?,
    showInlineMetadata: Boolean,
    contentMinWidth: Dp,
    contentMaxWidth: Dp,
    suppressMetadata: Boolean = false,
    content: @Composable () -> Unit
) {
    when (metadataLayoutMode) {
        MetadataLayoutMode.CAPTION -> {
            content()
            CaptionWithMetadata(
                captionText = captionText.orEmpty(),
                uiMessage = uiMessage,
                showInlineMetadata = showInlineMetadata,
                contentMinWidth = contentMinWidth,
                contentMaxWidth = contentMaxWidth,
                suppressMetadata = suppressMetadata
            )
        }

        MetadataLayoutMode.OVERLAY -> {
            // Not fillMaxWidth(): OVERLAY is media-only, and media's own content already decides
            // its width (e.g. shrinking narrower for portrait) - forcing full width here would
            // leave the bubble at full size with empty space beside a narrower image instead of
            // letting the bubble shrink to match.
            Box {
                content()
                if (!suppressMetadata) {
                    OverlayMetadataBadge(uiMessage = uiMessage)
                }
            }
        }

        MetadataLayoutMode.INLINE -> {
            if (suppressMetadata) {
                Box(modifier = Modifier.padding(bottom = 5.dp)) {
                    content()
                }
            } else {
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Box(
                        modifier = Modifier
                            .padding(bottom = 5.dp)
                            .weight(1f, fill = false)
                    ) {
                        content()
                    }
                    MessageMetadata(uiMessage)
                }
            }
        }

        MetadataLayoutMode.BELOW -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                content()
            }
            if (!suppressMetadata) {
                Row(
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(top = 8.dp, bottom = 5.dp, end = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MessageMetadata(uiMessage)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.OverlayMetadataBadge(uiMessage: ChatMessageUi) {
    Box(modifier = Modifier.matchParentSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 8.dp, end = 8.dp)
                .background(Color.Black.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
        ) {
            MessageMetadata(uiMessage = uiMessage, color = Color.White)
        }
    }
}

@Composable
private fun PinnedReactionsRow(uiMessage: ChatMessageUi, conversationThreadId: Long?, modifier: Modifier = Modifier) {
    val showThreadButton = isFirstMessageOfThreadInNormalChat(uiMessage, conversationThreadId) &&
        LocalShowThreadButton.current
    if (!showThreadButton && uiMessage.reactions.isEmpty()) return

    val onReactionClick = LocalReactionClickHandler.current
    val onReactionLongClick = LocalReactionLongClickHandler.current
    val onOpenThread = LocalOpenThreadHandler.current

    // reactions that are already shown when the message enters the composition must not animate in
    // again while scrolling, only the ones added afterwards
    val initiallyShownEmojis = remember { uiMessage.reactions.map { it.emoji }.toSet() }

    LookaheadScope {
        Row(
            modifier = modifier
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showThreadButton) {
                ThreadButtonComposable(
                    replyAmount = uiMessage.threadReplies,
                    incoming = uiMessage.incoming,
                    onButtonClick = { onOpenThread(uiMessage.id) }
                )
            }
            uiMessage.reactions.forEach { reaction ->
                key(reaction.emoji) {
                    MessageReactionChip(
                        messageId = uiMessage.id,
                        incoming = uiMessage.incoming,
                        reaction = reaction,
                        animateAppearance = reaction.emoji !in initiallyShownEmojis,
                        onReactionClick = onReactionClick,
                        onReactionLongClick = onReactionLongClick,
                        modifier = Modifier.animateBounds(this@LookaheadScope)
                    )
                }
            }
        }
    }
}

/**
 * A reaction is rendered as soon as it is tapped, before the server confirmed it, so every change of
 * the chip is animated: the count counts up or down, the colors fade between the self reaction style
 * and the plain style, and a chip that becomes a self reaction slides to its new place in the row.
 * A request that finally fails reverts the reaction and plays the same animations backwards.
 */
@Suppress("LongParameterList")
@Composable
private fun MessageReactionChip(
    messageId: Int,
    incoming: Boolean,
    reaction: MessageReactionUi,
    animateAppearance: Boolean,
    onReactionClick: (Int, String) -> Unit,
    onReactionLongClick: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val themedColors = LocalViewThemeUtils.current.getColorScheme(LocalContext.current)

    val targetBackgroundColor = if (reaction.isSelfReaction) {
        themedColors.primaryContainer
    } else if (incoming) {
        colorResource(R.color.bg_message_list_incoming_bubble)
    } else {
        themedColors.surfaceVariant
    }
    val targetBorderColor = if (reaction.isSelfReaction) {
        themedColors.primary
    } else {
        themedColors.surface
    }
    val targetTextColor = if (incoming || reaction.isSelfReaction) {
        colorResource(R.color.high_emphasis_text)
    } else {
        themedColors.onSurfaceVariant
    }

    val colorSpec = tween<Color>(REACTION_COLOR_ANIMATION_MILLIS)
    val backgroundColor by animateColorAsState(targetBackgroundColor, colorSpec, label = "reactionBackground")
    val borderColor by animateColorAsState(targetBorderColor, colorSpec, label = "reactionBorder")
    val textColor by animateColorAsState(targetTextColor, colorSpec, label = "reactionText")

    // a chip that is added must be readable in the frame it appears in, so it is drawn right away and
    // only grows into its full size and opacity, instead of being faded in from nothing
    var appeared by remember { mutableStateOf(!animateAppearance) }
    LaunchedEffect(Unit) { appeared = true }
    val appearance by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = tween(REACTION_APPEARANCE_ANIMATION_MILLIS),
        label = "reactionAppearance"
    )

    Row(
        modifier = modifier
            .graphicsLayer {
                alpha = lerp(REACTION_APPEARANCE_INITIAL_ALPHA, 1f, appearance)
                scaleX = lerp(REACTION_APPEARANCE_INITIAL_SCALE, 1f, appearance)
                scaleY = scaleX
            }
            .border(1.5.dp, borderColor, RoundedCornerShape(reactionRadius))
            .background(backgroundColor, RoundedCornerShape(reactionRadius))
            .combinedClickable(
                onClick = { onReactionClick(messageId, reaction.emoji) },
                onLongClick = { onReactionLongClick(messageId) }
            )
            .padding(start = 8.dp, top = 2.dp, end = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = reaction.emoji,
            color = textColor,
            fontSize = 13.sp
        )
        Spacer(modifier = Modifier.width(4.dp))
        AnimatedContent(
            targetState = reaction.amount,
            transitionSpec = { reactionAmountTransition(targetState > initialState) },
            label = "reactionAmount"
        ) { amount ->
            Text(
                text = amount.toString(),
                color = textColor,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

private fun AnimatedContentTransitionScope<Int>.reactionAmountTransition(countingUp: Boolean): ContentTransform {
    val direction = if (countingUp) 1 else -1
    return (slideInVertically { height -> direction * height } + fadeIn())
        .togetherWith(slideOutVertically { height -> -direction * height } + fadeOut())
        .using(SizeTransform(clip = false))
}

@Composable
private fun MessageMetadata(uiMessage: ChatMessageUi, color: Color = colorScheme.onSurfaceVariant) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
        modifier = Modifier
            .padding(
                start = 10.dp,
                end = 10.dp
            )
    ) {
        if (uiMessage.isEdited) {
            Text(
                modifier = Modifier.padding(end = 4.dp),
                text = stringResource(R.string.hint_edited_message),
                fontSize = timeTextSize,
                color = color
            )
        }
        if (uiMessage.isSilent) {
            Icon(
                painter = painterResource(R.drawable.ic_baseline_notifications_off_24),
                contentDescription = stringResource(R.string.silent_message_hint),
                modifier = Modifier
                    .padding(end = 4.dp)
                    .size(16.dp),
                tint = color
            )
        }
        TimeDisplay(uiMessage, color)
        if (!uiMessage.incoming) {
            ReadStatus(uiMessage, color)
        }
    }
}

@Composable
private fun ColumnScope.CaptionWithMetadata(
    captionText: String,
    uiMessage: ChatMessageUi,
    showInlineMetadata: Boolean,
    contentMinWidth: Dp,
    contentMaxWidth: Dp,
    suppressMetadata: Boolean = false
) {
    val highlightSearchTerm = LocalHighlightSearchTerm.current
    if (!suppressMetadata && showInlineMetadata) {
        Row(
            modifier = Modifier
                .widthIn(min = contentMinWidth)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            EnrichedText(
                uiMessage,
                modifier = Modifier.padding(end = 8.dp),
                highlightSearchTerm = highlightSearchTerm
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                MessageMetadata(uiMessage)
            }
        }
    } else {
        EnrichedText(
            uiMessage,
            modifier = Modifier
                .widthIn(min = contentMinWidth, max = contentMaxWidth)
                .padding(start = 8.dp, end = 8.dp),
            highlightSearchTerm = highlightSearchTerm
        )
        if (!suppressMetadata) {
            Row(
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(bottom = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MessageMetadata(uiMessage)
            }
        }
    }
}

@Suppress("LongMethod")
@Composable
fun CommonMessageQuote(message: ChatMessageUi, contentMinWidth: Dp = 0.dp) {
    val lineColor = if (!message.incoming) {
        colorScheme.primary
    } else {
        colorScheme.onSurfaceVariant
    }
    val bgColor = colorResource(R.color.reply_background)
    val onQuotedMessageClick = LocalQuotedMessageClickHandler.current
    Row(
        modifier = Modifier
            .padding(vertical = 4.dp)
            .combinedClickable(onClick = { onQuotedMessageClick(message.id) })
            .widthIn(min = contentMinWidth)
            .drawBehind {
                val barWidth = 4.dp.toPx()
                val r = 8.dp.toPx()
                drawPath(
                    Path().apply {
                        addRoundRect(
                            RoundRect(
                                rect = Rect(0f, 0f, barWidth, size.height),
                                topLeft = CornerRadius(r),
                                topRight = CornerRadius.Zero,
                                bottomRight = CornerRadius.Zero,
                                bottomLeft = CornerRadius(r)
                            )
                        )
                    },
                    lineColor
                )
                drawPath(
                    Path().apply {
                        addRoundRect(
                            RoundRect(
                                rect = Rect(barWidth, 0f, size.width, size.height),
                                topLeft = CornerRadius.Zero,
                                topRight = CornerRadius(r),
                                bottomRight = CornerRadius(r),
                                bottomLeft = CornerRadius.Zero
                            )
                        )
                    },
                    bgColor
                )
            }
            .padding(start = 12.dp, top = 4.dp, end = 4.dp, bottom = 4.dp)
    ) {
        when (val c = message.content) {
            is MessageTypeContent.Media -> QuoteMediaRow(message, c)
            is MessageTypeContent.Voice -> QuoteIconRow(
                actorDisplayName = message.quoteAuthor,
                iconRes = R.drawable.ic_baseline_mic_24,
                label = stringResource(R.string.nc_voice_message)
            )
            is MessageTypeContent.AudioFile -> QuoteIconRow(
                actorDisplayName = message.quoteAuthor,
                iconRes = R.drawable.ic_mimetype_audio,
                label = c.fileName
            )
            is MessageTypeContent.Poll -> QuoteIconRow(
                actorDisplayName = message.quoteAuthor,
                iconRes = R.drawable.ic_baseline_bar_chart_24,
                label = c.pollName
            )
            is MessageTypeContent.Deck -> QuoteIconRow(
                actorDisplayName = message.quoteAuthor,
                iconRes = R.drawable.deck,
                label = c.cardName
            )
            is MessageTypeContent.Geolocation -> QuoteIconRow(
                actorDisplayName = message.quoteAuthor,
                iconRes = R.drawable.baseline_location_pin_24,
                label = c.name
            )
            else -> QuoteTextContent(message, onClick = { onQuotedMessageClick(message.id) })
        }
    }
}

@Composable
private fun QuoteTextContent(message: ChatMessageUi, onClick: () -> Unit) {
    Column(modifier = Modifier.combinedClickable(onClick = onClick)) {
        Text(
            message.quoteAuthor,
            fontSize = authorTextSize,
            color = colorResource(R.color.no_emphasis_text)
        )

        val isInspectionMode = LocalInspectionMode.current
        val isSingleEmoji = !isInspectionMode &&
            message.messageParameters.isEmpty() &&
            TextMatchers.isMessageWithSingleEmoticonOnly(message.plainMessage)
        val fontSize = if (isSingleEmoji) regularTextSize * SINGLE_EMOJI_SIZE_MULTIPLIER else regularTextSize

        MentionEnrichedText(
            message = message,
            modifier = Modifier.padding(end = 4.dp),
            textStyle = TextStyle(
                fontSize = fontSize,
                color = colorScheme.onSurface,
                lineHeight = fontSize * LINE_SPACING
            ),
            maxLines = 4,
            enableMentionClicks = false,
            enableLinks = false,
            onDisabledMentionClick = onClick
        )
    }
}

@Composable
private fun QuoteMediaRow(message: ChatMessageUi, content: MessageTypeContent.Media) {
    val label = message.messageParameters.values
        .find { it["type"] == "file" }
        ?.get("name")
        ?: message.plainMessage
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .padding(end = 8.dp)
                .size(quoteThumbnailSize)
                .clip(RoundedCornerShape(quoteIconContainerRadius))
                .background(colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (content.previewUrl != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(content.previewUrl)
                        .withAuthHeader(content.authHeader)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                    error = painterResource(content.drawableResourceId)
                )
            } else {
                Icon(
                    painter = painterResource(content.drawableResourceId),
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(quoteIconSize)
                )
            }
        }
        QuoteIconRowText(author = message.quoteAuthor, label = label)
    }
}

@Composable
private fun QuoteIconRow(actorDisplayName: String, iconRes: Int, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .padding(end = 8.dp)
                .size(quoteThumbnailSize)
                .clip(RoundedCornerShape(quoteIconContainerRadius))
                .background(colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = colorScheme.onSurfaceVariant,
                modifier = Modifier.size(quoteIconSize)
            )
        }
        QuoteIconRowText(author = actorDisplayName, label = label)
    }
}

@Composable
private fun QuoteIconRowText(author: String, label: String) {
    Column {
        Text(
            author,
            fontSize = authorTextSize,
            color = colorResource(R.color.no_emphasis_text)
        )
        Text(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium,
            color = colorScheme.onSurfaceVariant
        )
    }
}

private fun getColorFromTheme(context: Context, resourceId: Int): Int {
    val isDarkMode = DisplayUtils.isAppThemeDarkMode(context)
    val nightConfig = android.content.res.Configuration()
    nightConfig.uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES
    val nightContext = context.createConfigurationContext(nightConfig)

    return if (isDarkMode) {
        nightContext.getColor(resourceId)
    } else {
        context.getColor(resourceId)
    }
}

@Suppress("Detekt.TooGenericExceptionCaught")
@Composable
fun TimeDisplay(message: ChatMessageUi, color: Color = colorScheme.onSurfaceVariant) {
    val context = LocalContext.current
    val timeString = remember(message.timestamp) {
        try {
            DateUtils(context).getLocalTimeStringFromTimestamp(message.timestamp)
        } catch (e: Exception) {
            NextcloudTalkApplication.sharedApplication?.logger?.w(
                TAG,
                "Failed to format message timestamp, falling back to placeholder: ${e.message}"
            )
            "--:--"
        }
    }
    Text(
        timeString,
        fontSize = timeTextSize,
        textAlign = TextAlign.Center,
        color = color,
        maxLines = 1,
        softWrap = false
    )
}

@Composable
fun ReadStatus(message: ChatMessageUi, color: Color = colorScheme.onSurfaceVariant) {
    val icon = when (message.statusIcon) {
        MessageStatusIcon.FAILED -> painterResource(R.drawable.baseline_error_outline_24)
        MessageStatusIcon.SENDING -> painterResource(R.drawable.baseline_schedule_24)
        MessageStatusIcon.READ -> painterResource(R.drawable.ic_check_all)
        MessageStatusIcon.SENT -> painterResource(R.drawable.ic_check)
        MessageStatusIcon.SCHEDULED -> painterResource(R.drawable.outline_schedule_24)
    }

    val contentDescription = when (message.statusIcon) {
        MessageStatusIcon.FAILED -> stringResource(R.string.nc_message_failed)
        MessageStatusIcon.SENDING -> stringResource(R.string.nc_message_sending)
        MessageStatusIcon.READ -> stringResource(R.string.nc_message_read)
        MessageStatusIcon.SENT -> stringResource(R.string.nc_message_sent)
        MessageStatusIcon.SCHEDULED -> stringResource(R.string.nc_message_scheduled)
    }

    Icon(
        painter = icon,
        contentDescription = contentDescription,
        modifier = Modifier
            .padding(start = 4.dp)
            .size(16.dp),
        tint = color
    )
}

@Composable
fun ThreadTitle(
    message: ChatMessageUi,
    conversationThreadId: Long? = null,
    padding: androidx.compose.ui.unit.Dp = 0.dp
) {
    if (isFirstMessageOfThreadInNormalChat(message, conversationThreadId)) {
        val highlightSearchTerm = LocalHighlightSearchTerm.current
        val highlightedText = rememberSearchHighlightedText(message.threadTitle, highlightSearchTerm)
        Row(
            modifier = Modifier
                .padding(horizontal = padding, vertical = 10.dp)
        ) {
            val threadIcon = painterResource(message.threadTitleIconRes)
            Icon(
                threadIcon,
                "",
                tint = colorScheme.onSurface,
                modifier = Modifier
                    .padding(top = 2.dp, end = 6.dp)
                    .size(18.dp)
                    .align(Alignment.Top)
            )
            Text(
                text = highlightedText,
                fontSize = regularTextSize,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface
            )
        }
    }
}

internal fun resolveMarkdownSource(message: ChatMessageUi): String {
    var result = message.plainMessage
    for ((key, params) in message.messageParameters) {
        val token = "{$key}"
        if (result.contains(token)) {
            val name = params["name"].orEmpty()
            val replacement = if (params["type"] in mentionChipTypes) "@$name" else name
            result = result.replace(token, replacement)
        }
    }
    return result
}

@Composable
fun EnrichedText(
    message: ChatMessageUi,
    modifier: Modifier,
    maxLines: Int = LocalMessageTextMaxLines.current,
    highlightSearchTerm: String? = null
) {
    val isInspectionMode = LocalInspectionMode.current
    val isSingleEmoji = !isInspectionMode &&
        message.messageParameters.isEmpty() &&
        TextMatchers.isMessageWithSingleEmoticonOnly(message.plainMessage)
    val fontSize = if (isSingleEmoji) regularTextSize * SINGLE_EMOJI_SIZE_MULTIPLIER else regularTextSize

    if (message.renderMarkdown) {
        MarkdownText(
            message = message,
            textColor = colorScheme.onSurface,
            modifier = modifier,
            maxLines = maxLines,
            textSizeSp = fontSize.value,
            highlightSearchTerm = highlightSearchTerm
        )
    } else {
        MentionEnrichedText(
            message = message,
            modifier = modifier,
            textStyle = TextStyle(
                fontSize = fontSize,
                color = colorScheme.onSurface,
                lineHeight = fontSize * LINE_SPACING
            ),
            maxLines = maxLines,
            highlightSearchTerm = highlightSearchTerm
        )
    }
}

fun isFirstMessageOfThreadInNormalChat(message: ChatMessageUi, conversationThreadId: Long?): Boolean =
    conversationThreadId == null && message.isThread

@Preview(showBackground = true, name = "Incoming Message")
@Preview(
    showBackground = true,
    name = "Incoming Message Dark",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun MessageScaffoldIncomingPreview() {
    PreviewContainer {
        val uiMessage = ChatMessageUi(
            id = 1,
            message = "Hello! How are you?",
            renderMarkdown = false,
            actorDisplayName = "John Doe",
            isThread = false,
            threadTitle = "",
            threadReplies = 0,
            incoming = true,
            isDeleted = false,
            statusIcon = MessageStatusIcon.SENT,
            timestamp = System.currentTimeMillis() / 1000,
            date = LocalDate.now(),
            content = null
        )
        MessageScaffold(uiMessage = uiMessage) {
            EnrichedText(
                uiMessage,
                Modifier.padding(start = 10.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Incoming Message")
@Preview(
    showBackground = true,
    name = "Incoming Message Dark",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun MessageScaffoldIncomingLongPreview() {
    PreviewContainer {
        val uiMessage = ChatMessageUi(
            id = 1,
            message = "Hello! How are youuuuuuuuuuuuuuuuuuuuuuuuuuuuuu?",
            renderMarkdown = false,
            actorDisplayName = "John Doe",
            isThread = false,
            threadTitle = "",
            threadReplies = 0,
            incoming = true,
            isDeleted = false,
            statusIcon = MessageStatusIcon.SENT,
            timestamp = System.currentTimeMillis() / 1000,
            date = LocalDate.now(),
            content = null
        )
        MessageScaffold(uiMessage = uiMessage) {
            EnrichedText(
                uiMessage,
                Modifier.padding(start = 10.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Outgoing Message")
@Preview(
    showBackground = true,
    name = "Outgoing Message Dark",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun MessageScaffoldOutgoingPreview() {
    PreviewContainer {
        val uiMessage = ChatMessageUi(
            id = 2,
            message = "I'm doing great, thanks!",
            renderMarkdown = false,
            actorDisplayName = "Me",
            isThread = false,
            threadTitle = "",
            threadReplies = 0,
            incoming = false,
            isDeleted = false,
            statusIcon = MessageStatusIcon.READ,
            timestamp = System.currentTimeMillis() / 1000,
            date = LocalDate.now(),
            content = null
        )
        MessageScaffold(uiMessage = uiMessage) {
            EnrichedText(
                uiMessage,
                Modifier.padding(start = 10.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Quoted Message")
@Composable
private fun CommonMessageQuotePreview() {
    PreviewContainer {
        val uiMessage = ChatMessageUi(
            id = 3,
            message = "This is a quoted message",
            renderMarkdown = false,
            actorDisplayName = "Original Author",
            isThread = false,
            threadTitle = "",
            threadReplies = 0,
            incoming = true,
            isDeleted = false,
            statusIcon = MessageStatusIcon.SENT,
            timestamp = System.currentTimeMillis() / 1000,
            date = LocalDate.now(),
            content = null
        )
        CommonMessageQuote(
            message = uiMessage
        )
    }
}
