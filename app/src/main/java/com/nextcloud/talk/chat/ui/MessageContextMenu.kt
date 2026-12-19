/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import android.content.Context
import android.view.ContextThemeWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.core.util.Consumer
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.emoji2.emojipicker.RecentEmojiProvider
import com.nextcloud.talk.R
import com.nextcloud.talk.ui.chat.LocalUngroupedFraction
import com.nextcloud.talk.ui.chat.LocalMessageBubblePlaced
import com.nextcloud.talk.ui.chat.LocalMessageTextMaxLines
import com.nextcloud.talk.ui.theme.protectEmojiPickerScrollGesture
import com.nextcloud.talk.ui.theme.themeEmojiPickerCategoryTabs
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import kotlin.math.roundToInt

private const val MAX_RECENTS = 8
private const val RECENT_REACTIONS_PREFS = "recent_reaction_emojis"
private const val RECENT_REACTIONS_KEY = "recent"
private const val MAX_STORED_RECENT_REACTIONS = 20
private const val ANIMATION_MILLIS = 200
private const val SCRIM_ALPHA = 0.6f
private const val POPUP_START_SCALE = 0.8f
private const val HOVERED_EMOJI_SCALE = 1.6f
private const val HOVERED_ENTRY_ALPHA = 0.12f
private const val HOVER_ANIMATION_MILLIS = 100
private const val ANCHOR_LOOKUP_FRAMES = 10
private const val MORE_EMOJIS_KEY = "more_emojis"
private const val MORE_ENTRIES_KEY = "more_entries"
private const val MAX_COLLAPSED_ENTRIES = 4
private const val EXPAND_ON_HOVER_MILLIS = 400L
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val HORIZONTAL_CENTER = 0.5f
private const val MESSAGE_MAX_LINES = 20

private val defaultReactionEmojis = listOf("👍", "👎", "❤️", "😂", "😕", "😢", "🙏", "🔥")
private val emojiPickerHeight = 360.dp
private val screenMargin = 8.dp
private val popupGap = 8.dp
private val minMessageHeight = 64.dp
private val menuMinWidth = 200.dp
private val menuMaxWidth = 300.dp
private val menuEntryHeight = 48.dp
private val autoScrollEdge = 40.dp
private val autoScrollMaxSpeed = 600.dp
private val reactionEmojiSize = 22.sp
private val hoveredEmojiLift = 52.dp

internal class ReactionRecentEmojiProvider(context: Context) : RecentEmojiProvider {
    private val prefs = context.getSharedPreferences(RECENT_REACTIONS_PREFS, Context.MODE_PRIVATE)

    override fun recordSelection(emoji: String) {
        val updated = listOf(emoji) + getStoredList().filterNot { it == emoji }
        prefs.edit { putString(RECENT_REACTIONS_KEY, updated.take(MAX_STORED_RECENT_REACTIONS).joinToString(",")) }
    }

    override suspend fun getRecentEmojiList(): List<String> = getStoredList()

    private fun getStoredList(): List<String> =
        prefs.getString(RECENT_REACTIONS_KEY, null)
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
}

/**
 * One entry of the message context menu. The menu closes after [onClick] unless [keepsMenuOpen] is set, e.g. for an
 * entry that asks for a confirmation first.
 *
 * A long menu first shows only the entries with the lowest [priority], the others are behind a "More" entry.
 */
data class MessageMenuEntry(
    val key: String,
    val iconRes: Int,
    val text: String,
    val isDestructive: Boolean = false,
    val keepsMenuOpen: Boolean = false,
    val priority: Int = Int.MAX_VALUE,
    val onClick: () -> Unit
)

/** The reaction bar above the message; [onEmojiClick] gets the emoji to add, or to remove if in [selfReactions]. */
data class MessageMenuReactions(val selfReactions: Set<String>, val onEmojiClick: (String) -> Unit)

/**
 * Context menu of a chat message: the chat is dimmed, a copy of the message is moved to where the reactions above
 * it and the menu below it fit on the screen. The finger that opened the menu with a long press can be dragged
 * onto an emoji or an entry and lifted there to pick it, see [MessageContextMenuTracker].
 *
 * The menu closes when [isOpen] turns false or when it asks for that itself with [onDismiss], which it calls at once.
 * It then animates back to the row and calls [onClosed] at the end; the caller keeps composing it until then.
 *
 * Must fill the whole window: the bounds from [boundsRegistry] are in root coordinates and placed as they are.
 */
@Suppress("LongParameterList", "LongMethod")
@Composable
fun MessageContextMenu(
    messageId: Int,
    incoming: Boolean,
    tracker: MessageContextMenuTracker,
    boundsRegistry: MessageBoundsRegistry,
    reactions: MessageMenuReactions?,
    entries: List<MessageMenuEntry>,
    onDismiss: () -> Unit,
    isOpen: Boolean = true,
    onClosed: () -> Unit = {},
    header: (@Composable () -> Unit)? = null,
    messageContent: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val isPreview = LocalInspectionMode.current
    val state = remember(messageId) { MenuState(messageId, tracker, boundsRegistry, scope, isPreview) }
    state.onDismiss = onDismiss
    state.onClosed = onClosed
    var showEmojiPicker by rememberSaveable(messageId) { mutableStateOf(false) }
    var showsMoreEntries by remember(messageId) { mutableStateOf(false) }

    LaunchedEffect(messageId) {
        keyboard?.hide()
        state.open()
    }

    LaunchedEffect(tracker.hoveredKey) {
        if (tracker.hoveredKey != null) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    val close: () -> Unit = { state.close() }
    LaunchedEffect(isOpen) {
        if (!isOpen) state.close()
    }
    // An entry that opened another screen stops this one before the animation ends: it is not finished later.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (state.isClosing) state.finishClosing()
    }
    // Entries and emojis stay on screen while the menu animates out, but must not act a second time then.
    val pick: (MessageMenuEntry) -> Unit = { entry ->
        if (!state.isClosing) {
            entry.onClick()
            if (!entry.keepsMenuOpen) state.close()
        }
    }
    val react: (String) -> Unit = { emoji ->
        if (!state.isClosing) {
            reactions?.onEmojiClick?.invoke(emoji)
            state.close()
        }
    }

    BackHandler(onBack = close)
    DisposableEffect(state) {
        onDispose { state.dispose() }
    }

    if (!state.isAnchorResolved) return

    val paneTitle = stringResource(R.string.message_context_menu_title)
    val dismissLabel = stringResource(R.string.nc_common_dismiss)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics {
                this.paneTitle = paneTitle
                isTraversalGroup = true
                dismiss(label = dismissLabel) {
                    close()
                    true
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = state.progress.value }
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA))
                .pointerInput(Unit) { consumeGestures(onTap = close) }
        )
        MessageContextMenuLayout(
            anchor = state.anchor,
            bubbleEdges = state.bubbleEdges,
            incoming = incoming,
            progress = { state.progress.value },
            reactionBar = {
                if (reactions != null) {
                    ReactionBar(
                        tracker = tracker,
                        hoveredEntry = (entries + moreEntriesEntry {}).firstOrNull { it.key == tracker.hoveredKey },
                        selfReactions = reactions.selfReactions,
                        onEmojiClick = react,
                        onMoreEmojiClick = { showEmojiPicker = true }
                    )
                }
            },
            message = {
                Box(
                    modifier = Modifier
                        .clearAndSetSemantics { }
                        .pointerInput(Unit) { consumeGestures(onTap = { showsMoreEntries = !showsMoreEntries }) }
                ) {
                    // The copy turns into a single message with its sender while it is lifted out of its group,
                    // and a long text is cut, so that the menu keeps its room.
                    val ungrouped = remember(state) { { state.progress.value } }
                    CompositionLocalProvider(
                        LocalUngroupedFraction provides ungrouped,
                        LocalMessageTextMaxLines provides MESSAGE_MAX_LINES,
                        LocalMessageBubblePlaced provides { bubble ->
                            val bounds = bubble.boundsInRoot()
                            state.bubbleEdges = bounds.left to bounds.right
                        }
                    ) {
                        messageContent()
                    }
                }
            },
            menu = {
                MenuCard(
                    tracker = tracker,
                    header = header,
                    entries = entries,
                    showsMoreEntries = showsMoreEntries,
                    onShowMoreEntries = { showsMoreEntries = true },
                    onPick = pick
                )
            }
        )
    }

    if (showEmojiPicker) {
        EmojiPickerSheet(
            onEmojiSelected = { emoji ->
                showEmojiPicker = false
                react(emoji)
            },
            onDismiss = { showEmojiPicker = false }
        )
    }
}

/** Consumes every gesture before the content below can react to it, and calls [onTap] when one ends. */
/**
 * Opens and closes one message context menu: the move of the copy between the row and its place in the menu, and
 * what the chat and the tracker are told meanwhile.
 */
@Stable
private class MenuState(
    private val messageId: Int,
    private val tracker: MessageContextMenuTracker,
    private val boundsRegistry: MessageBoundsRegistry,
    private val scope: CoroutineScope,
    isPreview: Boolean
) {
    val progress = Animatable(if (isPreview) 1f else 0f)
    var anchor by mutableStateOf<Rect?>(null)
        private set
    var isAnchorResolved by mutableStateOf(isPreview)
        private set
    var isClosing by mutableStateOf(false)
        private set

    /** Left and right edge of the bubble of the copy in root coordinates, or null if the message has none. */
    var bubbleEdges by mutableStateOf<Pair<Float, Float>?>(null)
    private var isClosed = false
    var onDismiss: () -> Unit = {}
    var onClosed: () -> Unit = {}

    suspend fun open() {
        // After a recreation the rows are laid out a few frames after the menu is composed.
        var frames = 0
        while (anchor == null && frames < ANCHOR_LOOKUP_FRAMES) {
            anchor = boundsRegistry.boundsInRoot(messageId)
            if (anchor == null) withFrameNanos { }
            frames++
        }
        isAnchorResolved = true
        // Composed in the same frame as the copy of the row, so the row never blinks.
        boundsRegistry.coveredMessageId = messageId
        tracker.isMenuShown = true
        tracker.startDrag()
        progress.animateTo(1f, tween(ANIMATION_MILLIS))
    }

    fun close() {
        if (isClosing) return
        isClosing = true
        tracker.isMenuShown = false
        tracker.cancelDrag()
        // Told at once, so that a recreated screen does not open the menu again.
        onDismiss()
        scope.launch {
            boundsRegistry.boundsInRoot(messageId)?.let { anchor = it }
            progress.animateTo(0f, tween(ANIMATION_MILLIS))
            finishClosing()
        }
    }

    fun finishClosing() {
        if (isClosed) return
        isClosed = true
        uncover()
        onClosed()
    }

    fun dispose() {
        tracker.isMenuShown = false
        uncover()
    }

    private fun uncover() {
        if (boundsRegistry.coveredMessageId == messageId) boundsRegistry.coveredMessageId = null
    }
}

private suspend fun PointerInputScope.consumeGestures(onTap: () -> Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
        var isDragEnd: Boolean
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            // The tracker consumed the lift that ended a drag started here, which is no tap.
            isDragEnd = event.changes.any { it.isConsumed }
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
        if (!isDragEnd) onTap()
    }
}

/**
 * Places the reaction bar above the message and the menu below it. The menu gets its full height if the screen
 * allows it, else it scrolls; a message taller than the space left is scaled down. The message is then moved as
 * little as possible from its place in the chat, [progress] animates that move.
 *
 * Both popups start at the edge of the bubble that the message is aligned to, see [bubbleEdges], or at the screen
 * edge without one.
 */
@Suppress("LongMethod", "LongParameterList")
@Composable
private fun MessageContextMenuLayout(
    anchor: Rect?,
    bubbleEdges: Pair<Float, Float>?,
    incoming: Boolean,
    progress: () -> Float,
    reactionBar: @Composable () -> Unit,
    message: @Composable () -> Unit,
    menu: @Composable () -> Unit
) {
    val insets = WindowInsets.safeDrawing
    val buttonSize = dimensionResource(R.dimen.reaction_bottom_sheet_layout_size)
    val barPadding = dimensionResource(R.dimen.standard_quarter_margin)
    val hoveredEmojiHeadroom = hoveredEmojiLift - barPadding + buttonSize * (HOVERED_EMOJI_SCALE - 1f)
    Layout(
        contents = listOf(reactionBar, message, menu),
        modifier = Modifier.fillMaxSize()
    ) { (reactionMeasurables, messageMeasurables, menuMeasurables), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val margin = screenMargin.roundToPx()
        val gap = popupGap.roundToPx()
        val bottom = height - insets.getBottom(this) - margin
        val left = insets.getLeft(this, layoutDirection) + margin
        val right = width - insets.getRight(this, layoutDirection) - margin
        val screenTop = insets.getTop(this) + margin
        // A hovered emoji is lifted out of the bar and must not leave the screen.
        val top = if (reactionMeasurables.isEmpty()) screenTop else max(screenTop, hoveredEmojiHeadroom.roundToPx())
        val available = bottom - top
        val popupConstraints = Constraints(maxWidth = max(0, right - left))

        val reactionPlaceable = reactionMeasurables.firstOrNull()?.measure(popupConstraints)
        val reactionHeight = reactionPlaceable?.let { it.height + gap } ?: 0

        val messageWidth = anchor?.width?.roundToInt() ?: width
        val messagePlaceable = messageMeasurables.first().measure(Constraints.fixedWidth(messageWidth))
        val messageHeight = messagePlaceable.height
        val keptMessageHeight = min(messageHeight, minMessageHeight.roundToPx())

        val menuPlaceable = menuMeasurables.first().measure(
            popupConstraints.copy(maxHeight = max(0, available - reactionHeight - gap - keptMessageHeight))
        )
        val messageSpace = max(1, available - reactionHeight - gap - menuPlaceable.height)
        val scale = if (messageHeight > messageSpace) messageSpace.toFloat() / messageHeight else 1f
        val scaledMessageHeight = (messageHeight * scale).roundToInt()

        val startY = anchor?.top?.roundToInt() ?: ((height - messageHeight) / 2)
        val minY = top + reactionHeight
        val maxY = max(minY, bottom - gap - menuPlaceable.height - scaledMessageHeight)
        val targetY = startY.coerceIn(minY, maxY)

        val isAtLeft = incoming == (layoutDirection == LayoutDirection.Ltr)
        val pivotX = if (isAtLeft) 0f else 1f
        fun popupX(popupWidth: Int): Int {
            val x = when {
                bubbleEdges == null -> if (isAtLeft) left else right - popupWidth
                isAtLeft -> bubbleEdges.first.roundToInt()
                else -> bubbleEdges.second.roundToInt() - popupWidth
            }
            return x.coerceIn(left, max(left, right - popupWidth))
        }

        layout(width, height) {
            val fraction = progress()
            val popupScale = lerp(POPUP_START_SCALE, 1f, fraction)
            messagePlaceable.placeWithLayer(
                x = anchor?.left?.roundToInt() ?: 0,
                y = lerp(startY.toFloat(), targetY.toFloat(), fraction).roundToInt()
            ) {
                val messageScale = lerp(1f, scale, fraction)
                scaleX = messageScale
                scaleY = messageScale
                transformOrigin = TransformOrigin(pivotX, 0f)
            }
            reactionPlaceable?.placeWithLayer(popupX(reactionPlaceable.width), targetY - reactionHeight) {
                alpha = fraction
                scaleX = popupScale
                scaleY = popupScale
                transformOrigin = TransformOrigin(pivotX, 1f)
            }
            menuPlaceable.placeWithLayer(popupX(menuPlaceable.width), targetY + scaledMessageHeight + gap) {
                alpha = fraction
                scaleX = popupScale
                scaleY = popupScale
                transformOrigin = TransformOrigin(pivotX, 0f)
            }
        }
    }
}

@Composable
private fun ReactionBar(
    tracker: MessageContextMenuTracker,
    hoveredEntry: MessageMenuEntry?,
    selfReactions: Set<String>,
    onEmojiClick: (String) -> Unit,
    onMoreEmojiClick: () -> Unit
) {
    val context = LocalContext.current
    val recentEmojiProvider = remember(context) { ReactionRecentEmojiProvider(context) }
    var emojis by remember { mutableStateOf(defaultReactionEmojis) }
    LaunchedEffect(recentEmojiProvider) {
        val recents = recentEmojiProvider.getRecentEmojiList()
        emojis = (recents + defaultReactionEmojis).distinct().take(MAX_RECENTS)
    }

    val buttonSize = dimensionResource(R.dimen.reaction_bottom_sheet_layout_size)
    val spacing = dimensionResource(R.dimen.standard_quarter_margin)
    val barPadding = dimensionResource(R.dimen.standard_quarter_margin)
    val pickEmoji: (String) -> Unit = { emoji ->
        recentEmojiProvider.recordSelection(emoji)
        onEmojiClick(emoji)
    }

    val labelFraction by animateFloatAsState(
        if (hoveredEntry != null) 1f else 0f,
        tween(HOVER_ANIMATION_MILLIS),
        label = "hoveredEntryLabel"
    )

    BoxWithConstraints {
        val slotWidth = buttonSize + spacing
        val maxVisible = max(0, ((maxWidth - barPadding * 2 - buttonSize) / slotWidth).toInt())
        Box {
            Surface(
                modifier = Modifier.matchParentSize(),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
                content = {}
            )
            Row(
                modifier = Modifier
                    .padding(barPadding)
                    .graphicsLayer { alpha = 1f - labelFraction },
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalAlignment = Alignment.CenterVertically
            ) {
                emojis.take(maxVisible).forEach { emoji ->
                    ReactionButton(
                        modifier = with(tracker) { Modifier.dragTarget(emoji) { pickEmoji(emoji) } },
                        isHovered = tracker.hoveredKey == emoji,
                        isSelected = emoji in selfReactions,
                        onClick = { pickEmoji(emoji) }
                    ) {
                        Text(text = emoji, fontSize = reactionEmojiSize)
                    }
                }
                MoreEmojisButton(tracker = tracker, onClick = onMoreEmojiClick)
            }
            HoveredEntryLabel(hoveredEntry = hoveredEntry, modifier = Modifier.matchParentSize())
        }
    }
}

/** While the finger is on a menu entry, the reaction bar names that entry: it is never covered by the hand. */
@Composable
private fun HoveredEntryLabel(hoveredEntry: MessageMenuEntry?, modifier: Modifier) {
    Crossfade(
        targetState = hoveredEntry,
        modifier = modifier,
        animationSpec = tween(HOVER_ANIMATION_MILLIS),
        label = "hoveredEntryLabel"
    ) { entry ->
        if (entry != null) EntryLabel(entry)
    }
}

@Composable
private fun EntryLabel(entry: MessageMenuEntry) {
    val color = if (entry.isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painter = painterResource(entry.iconRes), contentDescription = null, tint = color)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = entry.text,
            color = color,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MoreEmojisButton(tracker: MessageContextMenuTracker, onClick: () -> Unit) {
    val isHovered = tracker.hoveredKey == MORE_EMOJIS_KEY
    // Lifted out of the bar, the icon is drawn over the dark scrim.
    val tint by animateColorAsState(
        if (isHovered) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "moreEmojisTint"
    )
    ReactionButton(
        modifier = with(tracker) { Modifier.dragTarget(MORE_EMOJIS_KEY, onClick) },
        isHovered = isHovered,
        isSelected = false,
        onClick = onClick
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_dots_horizontal),
            contentDescription = stringResource(R.string.emoji_more),
            tint = tint
        )
    }
}

@Composable
private fun ReactionButton(
    modifier: Modifier,
    isHovered: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val hoverFraction by animateFloatAsState(if (isHovered) 1f else 0f, label = "hoveredEmoji")
    Box(
        modifier = modifier
            .zIndex(if (isHovered) 1f else 0f)
            .size(dimensionResource(R.dimen.reaction_bottom_sheet_layout_size))
            .graphicsLayer {
                val scale = lerp(1f, HOVERED_EMOJI_SCALE, hoverFraction)
                scaleX = scale
                scaleY = scale
                translationY = -hoveredEmojiLift.toPx() * hoverFraction
                transformOrigin = TransformOrigin(HORIZONTAL_CENTER, 1f)
            }
            .clip(CircleShape)
            .background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * The entries of the menu. A long menu shows the entries behind "More" only with [showsMoreEntries], which the
 * menu turns on with [onShowMoreEntries].
 */
@Suppress("LongParameterList")
@Composable
private fun MenuCard(
    tracker: MessageContextMenuTracker,
    header: (@Composable () -> Unit)?,
    entries: List<MessageMenuEntry>,
    showsMoreEntries: Boolean,
    onShowMoreEntries: () -> Unit,
    onPick: (MessageMenuEntry) -> Unit
) {
    val canCollapse = entries.size > MAX_COLLAPSED_ENTRIES + 1
    val isExpanded = !canCollapse || showsMoreEntries
    val primaryEntries = if (canCollapse) entries.sortedBy { it.priority }.take(MAX_COLLAPSED_ENTRIES) else entries
    val moreEntries = entries - primaryEntries.toSet()
    val scrollState = rememberScrollState()
    AutoScrollWhileDragging(tracker, scrollState)

    LaunchedEffect(tracker.hoveredKey) {
        if (tracker.hoveredKey == MORE_ENTRIES_KEY) {
            delay(EXPAND_ON_HOVER_MILLIS)
            onShowMoreEntries()
        }
    }

    @Composable
    fun EntryRow(entry: MessageMenuEntry) {
        MenuEntryRow(
            modifier = with(tracker) { Modifier.dragTarget(entry.key) { onPick(entry) } },
            entry = entry,
            isHovered = tracker.hoveredKey == entry.key,
            onClick = { onPick(entry) }
        )
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = Modifier
            .width(IntrinsicSize.Max)
            .widthIn(min = menuMinWidth, max = menuMaxWidth)
    ) {
        Column(
            modifier = Modifier
                .animateContentSize(tween(ANIMATION_MILLIS))
                .onPlaced { tracker.entriesCoordinates = it }
                .verticalScroll(scrollState)
                .padding(vertical = 8.dp)
        ) {
            header?.invoke()
            primaryEntries.forEach { EntryRow(it) }
            if (isExpanded) {
                moreEntries.forEach { EntryRow(it) }
            } else {
                MenuEntryRow(
                    modifier = with(tracker) { Modifier.dragTarget(MORE_ENTRIES_KEY, onShowMoreEntries) },
                    entry = moreEntriesEntry(onShowMoreEntries),
                    isHovered = tracker.hoveredKey == MORE_ENTRIES_KEY,
                    onClick = onShowMoreEntries
                )
            }
        }
    }
}

/**
 * Scrolls the menu entries while a finger dragging over the menu is held at their top or bottom edge, faster closer
 * to the edge, for a menu too long for the screen.
 */
@Composable
private fun AutoScrollWhileDragging(tracker: MessageContextMenuTracker, scrollState: ScrollState) {
    val density = LocalDensity.current
    LaunchedEffect(tracker.isDraggingOverMenu) {
        if (!tracker.isDraggingOverMenu) return@LaunchedEffect
        val edge = with(density) { autoScrollEdge.toPx() }
        val maxSpeed = with(density) { autoScrollMaxSpeed.toPx() }
        var lastFrame = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { it }
            val seconds = (frame - lastFrame) / NANOS_PER_SECOND
            lastFrame = frame
            // The rows were laid out at the last scroll position by now.
            tracker.refreshHover()
            val speed = autoScrollSpeed(tracker.dragPosition, tracker.entriesCoordinates, edge, maxSpeed)
            if (speed != 0f) scrollState.scrollBy(speed * seconds)
        }
    }
}

/**
 * Scroll speed in pixels per second for a finger at [position]: negative within [edge] of the top of [viewport],
 * positive within [edge] of its bottom or below it by up to [edge], growing towards [maxSpeed] at the edge.
 */
private fun autoScrollSpeed(position: Offset?, viewport: LayoutCoordinates?, edge: Float, maxSpeed: Float): Float {
    val bounds = viewport?.takeIf { it.isAttached }?.boundsInRoot()
    if (position == null || bounds == null || position.x < bounds.left || position.x > bounds.right) return 0f
    val upDepth = bounds.top + edge - position.y
    val downDepth = position.y - (bounds.bottom - edge)
    return when {
        position.y >= bounds.top && upDepth > 0f -> -maxSpeed * min(1f, upDepth / edge)
        position.y <= bounds.bottom + edge && downDepth > 0f -> maxSpeed * min(1f, downDepth / edge)
        else -> 0f
    }
}

/** The entry that shows the entries hidden in a long menu. */
@Composable
private fun moreEntriesEntry(onClick: () -> Unit) =
    MessageMenuEntry(
        key = MORE_ENTRIES_KEY,
        iconRes = R.drawable.ic_dots_horizontal,
        text = stringResource(R.string.nc_common_more),
        onClick = onClick
    )

@Composable
private fun MenuEntryRow(modifier: Modifier, entry: MessageMenuEntry, isHovered: Boolean, onClick: () -> Unit) {
    val contentColor = if (entry.isDestructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val hoverColor = if (isHovered) contentColor.copy(alpha = HOVERED_ENTRY_ALPHA) else Color.Transparent
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = menuEntryHeight)
            .background(hoverColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(entry.iconRes),
            contentDescription = null,
            tint = if (entry.isDestructive) contentColor else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = entry.text,
            color = contentColor,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmojiPickerSheet(onEmojiSelected: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val recentEmojiProvider = remember(context) { ReactionRecentEmojiProvider(context) }
    val backgroundColor = MaterialTheme.colorScheme.surfaceContainerLow
    val selectedTabColor = MaterialTheme.colorScheme.primary.toArgb()
    val unselectedTabColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = backgroundColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back_button))
            }
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(emojiPickerHeight),
                factory = { ctx ->
                    EmojiPickerView(ContextThemeWrapper(ctx, R.style.ThemeOverlay_App_EmojiPicker)).apply {
                        setBackgroundColor(backgroundColor.toArgb())
                        setRecentEmojiProvider(recentEmojiProvider)
                        setOnEmojiPickedListener(Consumer { item -> onEmojiSelected(item.emoji) })
                        themeEmojiPickerCategoryTabs(this, selectedTabColor, unselectedTabColor)
                        protectEmojiPickerScrollGesture(this)
                    }
                }
            )
        }
    }
}
