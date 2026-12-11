/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import android.content.res.Configuration
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.transform.CircleCropTransformation
import com.nextcloud.talk.R
import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.models.json.reactions.ReactionVoterDto.ReactionActorType
import com.nextcloud.talk.repositories.reactions.ReactionVoter
import com.nextcloud.talk.ui.ActorAvatarImage
import com.nextcloud.talk.ui.withAuthHeader
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CharacterAvatarUtils
import kotlinx.coroutines.launch

private val VoterRowHeight = 64.dp
private val AvatarSize = 40.dp
private const val MAX_SHEET_HEIGHT_FRACTION = 0.6f
private const val MAX_SKELETON_ROWS = 6
private const val SKELETON_MIN_ALPHA = 0.3f
private const val SKELETON_PULSE_MILLIS = 800
private const val REFRESH_FAILED_KEY = "refreshFailed"

/**
 * Lists who reacted to a message, per emoji on swipeable pages. Own reactions can be removed from here, the
 * sheet then follows [state] and closes once the message has no reactions left.
 */
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShowReactionsModalBottomSheet(
    state: ReactionsSheetUiState,
    baseUrl: String?,
    credentials: String?,
    canRemoveOwnReactions: Boolean,
    onRemoveReaction: (String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(state.isEmpty) {
        if (state.isEmpty) {
            sheetState.hide()
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        ReactionsSheetLayout(
            state = state,
            baseUrl = baseUrl,
            credentials = credentials,
            canRemoveOwnReactions = canRemoveOwnReactions,
            onRemoveReaction = onRemoveReaction,
            onRetry = onRetry
        )
    }
}

@Suppress("LongParameterList")
@Composable
internal fun ReactionsSheetLayout(
    state: ReactionsSheetUiState,
    baseUrl: String?,
    credentials: String?,
    canRemoveOwnReactions: Boolean,
    onRemoveReaction: (String) -> Unit,
    onRetry: () -> Unit,
    initialPage: Int = 0
) {
    val tabs = state.tabs
    val pagerState = rememberPagerState(initialPage = initialPage) { tabs.size }
    val chipsState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(pagerState.currentPage) {
        chipsState.animateScrollToItem((pagerState.currentPage - 1).coerceAtLeast(0))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
    ) {
        LazyRow(
            state = chipsState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            overscrollEffect = null,
            modifier = Modifier.padding(bottom = 8.dp)
        ) {
            itemsIndexed(tabs, key = { _, tab -> tab.emoji ?: "" }) { index, tab ->
                ReactionTabChip(
                    tab = tab,
                    selected = pagerState.currentPage == index,
                    onClick = { scope.launch { pagerState.animateScrollToPage(index) } }
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            key = { page -> tabs.getOrNull(page)?.emoji ?: "" },
            verticalAlignment = Alignment.Top,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxWidth()
                .height(pagerHeight(rows = tabs.firstOrNull()?.count ?: 0))
        ) { page ->
            val tab = tabs.getOrNull(page) ?: return@HorizontalPager
            ReactionsPage(
                tab = tab,
                voters = state.votersFor(tab),
                loadFailed = state.loadFailed,
                refreshFailed = state.refreshFailed,
                baseUrl = baseUrl,
                credentials = credentials,
                canRemoveOwnReactions = canRemoveOwnReactions,
                onRemoveReaction = onRemoveReaction,
                onRetry = onRetry
            )
        }
    }
}

/**
 * A height that fits the longest page, so swiping between pages does not resize the sheet.
 */
@Composable
private fun pagerHeight(rows: Int): Dp {
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    return (VoterRowHeight * rows.coerceAtLeast(1)).coerceAtMost(windowHeight * MAX_SHEET_HEIGHT_FRACTION)
}

@Composable
private fun ReactionTabChip(tab: ReactionTab, selected: Boolean, onClick: () -> Unit) {
    val label = tab.emoji ?: stringResource(R.string.reactions_tab_all)
    val description = pluralStringResource(R.plurals.reactions_tab_description, tab.count, label, tab.count)
    val colors = MaterialTheme.colorScheme

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) colors.secondaryContainer else colors.surfaceContainerHighest)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics { contentDescription = description }
            .heightIn(min = 36.dp)
            .padding(horizontal = 14.dp)
    ) {
        Text(
            text = label,
            style = if (tab.emoji ==
                null
            ) {
                MaterialTheme.typography.labelLarge
            } else {
                MaterialTheme.typography.titleMedium
            },
            color = if (selected) colors.onSecondaryContainer else colors.onSurface
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = tab.count.toString(),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun ReactionsPage(
    tab: ReactionTab,
    voters: List<ReactionVoter>?,
    loadFailed: Boolean,
    refreshFailed: Boolean,
    baseUrl: String?,
    credentials: String?,
    canRemoveOwnReactions: Boolean,
    onRemoveReaction: (String) -> Unit,
    onRetry: () -> Unit
) {
    when {
        voters != null -> LazyColumn(modifier = Modifier.fillMaxSize()) {
            if (refreshFailed) {
                item(key = REFRESH_FAILED_KEY) {
                    ReactionsLoadFailed(onRetry = onRetry, modifier = Modifier.animateItem())
                }
            }
            items(voters.withUniqueKeys(), key = { (key, _) -> key }) { (_, voter) ->
                ReactionVoterRow(
                    voter = voter,
                    baseUrl = baseUrl,
                    credentials = credentials,
                    canRemove = canRemoveOwnReactions && voter.isSelf,
                    onRemove = { onRemoveReaction(voter.emoji) },
                    modifier = Modifier.animateItem()
                )
            }
        }

        loadFailed -> ReactionsLoadFailed(onRetry = onRetry)

        else -> ReactionsSkeleton(rows = tab.count.coerceIn(1, MAX_SKELETON_ROWS))
    }
}

@Suppress("LongParameterList")
@Composable
private fun ReactionVoterRow(
    voter: ReactionVoter,
    baseUrl: String?,
    credentials: String?,
    canRemove: Boolean,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                enabled = canRemove,
                onClickLabel = stringResource(R.string.reactions_remove),
                onClick = onRemove
            )
            .heightIn(min = VoterRowHeight)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ReactionVoterAvatar(voter = voter, baseUrl = baseUrl, credentials = credentials)
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (voter.isSelf) stringResource(R.string.reactions_you) else voter.displayName.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (canRemove) {
                Text(
                    text = stringResource(R.string.reactions_tap_to_remove),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            text = voter.emoji,
            fontSize = 24.sp,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

@Composable
private fun ReactionVoterAvatar(voter: ReactionVoter, baseUrl: String?, credentials: String?) {
    val guestLabel = stringResource(R.string.nc_guest)
    // Guests have no avatar on the server, so theirs is drawn from their name here
    val drawnAvatar = remember(voter.actorType, voter.displayName, guestLabel) {
        if (voter.actorType == ReactionActorType.GUESTS) {
            CharacterAvatarUtils.guestAvatar(voter.displayName, guestLabel)
        } else {
            null
        }
    }

    if (drawnAvatar != null) {
        ActorAvatarImage(avatar = drawnAvatar, modifier = Modifier.size(AvatarSize))
        return
    }

    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val avatarRequest = remember(voter.actorType, voter.actorId, baseUrl, isDark, credentials) {
        if (voter.actorType == ReactionActorType.USERS && baseUrl != null) {
            ImageRequest.Builder(context)
                .data(ApiUtils.getUrlForAvatar(baseUrl, voter.actorId, false, isDark))
                .transformations(CircleCropTransformation())
                .withAuthHeader(credentials)
                .build()
        } else {
            null
        }
    }
    AsyncImage(
        model = avatarRequest ?: R.drawable.account_circle_96dp,
        contentDescription = null,
        placeholder = painterResource(R.drawable.account_circle_96dp),
        error = painterResource(R.drawable.account_circle_96dp),
        modifier = Modifier.size(AvatarSize)
    )
}

@Composable
private fun ReactionsSkeleton(rows: Int) {
    val transition = rememberInfiniteTransition(label = "reactionsSkeleton")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = SKELETON_MIN_ALPHA,
        animationSpec = infiniteRepeatable(tween(SKELETON_PULSE_MILLIS), RepeatMode.Reverse),
        label = "reactionsSkeletonAlpha"
    )
    val placeholderColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Column(modifier = Modifier.alpha(alpha)) {
        repeat(rows) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(VoterRowHeight)
                    .padding(horizontal = 16.dp)
            ) {
                Box(
                    Modifier
                        .size(AvatarSize)
                        .clip(CircleShape)
                        .background(placeholderColor)
                )
                Spacer(Modifier.width(16.dp))
                Box(
                    Modifier
                        .size(width = 140.dp, height = 14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(placeholderColor)
                )
            }
        }
    }
}

/**
 * A failed load as one row, so it fits the sheet even when it is sized for a single reaction.
 */
@Composable
private fun ReactionsLoadFailed(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = VoterRowHeight)
            .padding(start = 16.dp, end = 8.dp)
    ) {
        Text(
            text = stringResource(R.string.reactions_load_failed),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onRetry) {
            Text(stringResource(R.string.nc_retry))
        }
    }
}

private fun previewVoter(emoji: String, actorId: String, name: String, timestamp: Long, isSelf: Boolean = false) =
    ReactionVoter(
        emoji = emoji,
        actorType = if (actorId.startsWith("guest")) ReactionActorType.GUESTS else ReactionActorType.USERS,
        actorId = actorId,
        displayName = name,
        timestamp = timestamp,
        isSelf = isSelf
    )

@Suppress("MagicNumber")
private fun previewState(voters: List<ReactionVoter>?, loadFailed: Boolean = false) =
    ReactionsSheetUiState(
        message = ChatMessage(),
        tabs = listOf(
            ReactionTab(null, 6),
            ReactionTab("👍", 3),
            ReactionTab("❤️", 2),
            ReactionTab("😂", 1)
        ),
        voters = voters,
        loadFailed = loadFailed
    )

@Suppress("MagicNumber")
private val previewVoters = listOf(
    previewVoter("👍", "alice", "Alice", 6, isSelf = true),
    previewVoter("❤️", "dave", "Dave", 5),
    previewVoter("👍", "bob", "Bob", 4),
    previewVoter("😂", "guest1", "مروة", 3),
    previewVoter("👍", "carol", "Carol", 2),
    previewVoter("❤️", "erin", "Erin with a very long display name that does not fit", 1)
)

@Composable
private fun PreviewSurface(content: @Composable () -> Unit) {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface(content = content)
    }
}

@Preview(name = "Light")
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "RTL · Arabic", locale = "ar")
@Composable
private fun PreviewReactionsSheet() {
    PreviewSurface {
        ReactionsSheetLayout(
            state = previewState(previewVoters),
            baseUrl = null,
            credentials = null,
            canRemoveOwnReactions = true,
            onRemoveReaction = {},
            onRetry = {}
        )
    }
}

@Preview(name = "Emoji tab")
@Composable
private fun PreviewReactionsSheetEmojiTab() {
    PreviewSurface {
        ReactionsSheetLayout(
            state = previewState(previewVoters),
            baseUrl = null,
            credentials = null,
            canRemoveOwnReactions = true,
            onRemoveReaction = {},
            onRetry = {},
            initialPage = 1
        )
    }
}

@Preview(name = "Loading")
@Composable
private fun PreviewReactionsSheetLoading() {
    PreviewSurface {
        ReactionsSheetLayout(
            state = previewState(voters = null),
            baseUrl = null,
            credentials = null,
            canRemoveOwnReactions = true,
            onRemoveReaction = {},
            onRetry = {}
        )
    }
}

@Preview(name = "Load failed")
@Composable
private fun PreviewReactionsSheetLoadFailed() {
    PreviewSurface {
        ReactionsSheetLayout(
            state = previewState(voters = null, loadFailed = true),
            baseUrl = null,
            credentials = null,
            canRemoveOwnReactions = true,
            onRemoveReaction = {},
            onRetry = {}
        )
    }
}
