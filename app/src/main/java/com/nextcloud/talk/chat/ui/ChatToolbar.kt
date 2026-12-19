/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import android.content.res.Configuration
import android.widget.ImageView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.nextcloud.talk.R
import com.nextcloud.talk.chat.MenuItemData
import com.nextcloud.talk.extensions.loadNoteToSelfAvatar
import com.nextcloud.talk.extensions.loadSystemAvatar

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatToolbar(state: ChatToolbarState, callbacks: ChatToolbarCallbacks, modifier: Modifier = Modifier) {
    Box(modifier = modifier) {
        TopAppBar(
            navigationIcon = {
                if (state.selectedCount > 0) {
                    IconButton(onClick = callbacks.onSelectionClose) {
                        Icon(painterResource(R.drawable.ic_baseline_close_24), stringResource(R.string.close_icon))
                    }
                } else {
                    // in the search, back leaves the search instead of the chat
                    IconButton(onClick = if (state.isSearchMode) callbacks.onSearchClose else callbacks.onNavigateUp) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back_button))
                    }
                }
            },
            title = {
                if (state.selectedCount > 0) {
                    Text(stringResource(R.string.nc_chat_selected_count, state.selectedCount))
                } else if (state.isSearchMode) {
                    SearchField(state = state, callbacks = callbacks)
                } else {
                    ConversationHeader(state = state, onClick = callbacks.onTitleClick.takeIf { state.titleClickable })
                }
            },
            actions = { ToolbarActions(state = state, callbacks = callbacks) },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                actionIconContentColor = MaterialTheme.colorScheme.onSurface
            ),
            windowInsets = WindowInsets(0, 0, 0, 0)
        )

        if (state.isLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surface
            )
        }
    }
}

@Suppress("LongMethod")
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ToolbarActions(state: ChatToolbarState, callbacks: ChatToolbarCallbacks) {
    if (state.selectedCount > 0) {
        if (state.canForwardSelection) {
            IconButton(onClick = callbacks.onSelectionForward) {
                Icon(painterResource(R.drawable.forward_24), stringResource(R.string.nc_forward_message))
            }
        }
        IconButton(onClick = callbacks.onSelectionCopy) {
            Icon(painterResource(R.drawable.ic_content_copy), stringResource(R.string.nc_copy_message))
        }
        if (state.canDeleteSelection) {
            SelectionDeleteAction(selectedCount = state.selectedCount, onDelete = callbacks.onSelectionDelete)
        }
    } else if (state.isSearchMode) {
        IconButton(onClick = callbacks.onSearchPrevious) {
            Icon(
                painterResource(R.drawable.ic_keyboard_arrow_up),
                stringResource(R.string.message_search_previous_result)
            )
        }
        IconButton(onClick = callbacks.onSearchNext) {
            Icon(
                painterResource(R.drawable.ic_keyboard_arrow_down),
                stringResource(R.string.message_search_next_result)
            )
        }
        IconButton(onClick = callbacks.onSearchClose) {
            Icon(painterResource(R.drawable.ic_clear_24), stringResource(R.string.close_icon))
        }
    } else {
        if (state.threadNotificationIcon != null) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { expanded = true }) {
                    Icon(painterResource(state.threadNotificationIcon), stringResource(R.string.thread_notifications))
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(stringResource(R.string.notifications_default))
                                Text(
                                    stringResource(R.string.notifications_default_description),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = {
                            callbacks.onThreadNotificationLevelChange(0)
                            expanded = false
                        },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.baseline_notifications_24), contentDescription = null)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.notification_all_messages)) },
                        onClick = {
                            callbacks.onThreadNotificationLevelChange(1)
                            expanded = false
                        },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.outline_notifications_active_24), contentDescription = null)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.notification_mention_only)) },
                        onClick = {
                            callbacks.onThreadNotificationLevelChange(2)
                            expanded = false
                        },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.baseline_notifications_24), contentDescription = null)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.notification_off)) },
                        onClick = {
                            callbacks.onThreadNotificationLevelChange(3)
                            expanded = false
                        },
                        leadingIcon = {
                            Icon(
                                painterResource(R.drawable.ic_baseline_notifications_off_24),
                                contentDescription = null
                            )
                        }
                    )
                }
            }
        }
        if (state.showEventMenu) {
            IconButton(onClick = callbacks.onEventMenu) {
                Icon(
                    painterResource(R.drawable.baseline_calendar_today_24),
                    stringResource(R.string.nc_event_conversation_menu)
                )
            }
        }
        if (state.showVoiceCall) {
            CallButton(
                iconRes = R.drawable.ic_call_white_24dp,
                contentDescription = stringResource(R.string.nc_conversation_menu_voice_call),
                onClick = callbacks.onVoiceCall,
                onLongClick = callbacks.onSilentVoiceCall.takeIf { state.supportsSilentCall }
            )
        }
        if (state.showVideoCall) {
            CallButton(
                iconRes = R.drawable.ic_videocam_white_24px,
                contentDescription = stringResource(R.string.nc_conversation_menu_video_call),
                onClick = callbacks.onVideoCall,
                onLongClick = callbacks.onSilentVideoCall.takeIf { state.supportsSilentCall }
            )
        }
        if (state.overflowItems.isNotEmpty()) {
            OverflowMenuButton(state = state, callbacks = callbacks)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CallButton(iconRes: Int, contentDescription: String, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    var showMenu by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics { role = Role.Button }
            .combinedClickable(
                onClick = onClick,
                onLongClick = if (onLongClick != null) ({ showMenu = true }) else null
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurface
        )
        if (onLongClick != null) {
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.call_without_notification)) },
                    onClick = {
                        onLongClick()
                        showMenu = false
                    },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_baseline_notifications_off_24), contentDescription = null)
                    }
                )
            }
        }
    }
}

@Composable
private fun OverflowMenuButton(state: ChatToolbarState, callbacks: ChatToolbarCallbacks) {
    var expanded by remember { mutableStateOf(false) }
    // the recent threads as they were when the menu opened, so the menu doesn't change while it is shown
    var threadsAtOpen by remember { mutableStateOf<List<RecentThreadMenuItem>>(emptyList()) }
    Box {
        IconButton(
            onClick = {
                threadsAtOpen = state.recentThreads
                expanded = true
            }
        ) {
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.ic_more_vert_24px),
                contentDescription = stringResource(R.string.nc_common_more)
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.overflowItems.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.title) },
                    onClick = {
                        item.onClick()
                        expanded = false
                    },
                    leadingIcon = item.icon?.let { iconRes ->
                        { Icon(painterResource(iconRes), contentDescription = null) }
                    }
                )
            }
            if (state.showRecentThreads) {
                RecentThreadsMenuSection(
                    threads = threadsAtOpen,
                    onThreadClick = { threadId ->
                        callbacks.onRecentThreadClick(threadId)
                        expanded = false
                    },
                    onShowAll = {
                        callbacks.onShowAllThreads()
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ConversationHeader(state: ChatToolbarState, onClick: (() -> Unit)?) {
    val rowModifier = if (onClick != null) {
        Modifier.combinedClickable(onClick = onClick)
    } else {
        Modifier
    }
    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (state.avatarType != ChatToolbarAvatarType.NONE) {
            ConversationAvatar(
                avatarType = state.avatarType,
                avatarUrl = state.avatarUrl,
                credentials = state.credentials,
                userStatus = state.userStatus,
                modifier = Modifier.size(42.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Column {
            Text(
                text = state.title,
                fontSize = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (state.isClassified) {
                Surface(
                    modifier = Modifier.padding(top = 2.dp),
                    color = MaterialTheme.colorScheme.error,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.nc_classified_conversation),
                            color = MaterialTheme.colorScheme.onError,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (state.subtitle.isNotEmpty()) {
                Text(
                    text = state.subtitle,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun ConversationAvatar(
    avatarType: ChatToolbarAvatarType,
    avatarUrl: String?,
    credentials: String?,
    userStatus: String?,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        when (avatarType) {
            ChatToolbarAvatarType.URL -> {
                val context = LocalContext.current
                val request = ImageRequest.Builder(context)
                    .data(avatarUrl)
                    .apply { credentials?.let { addHeader("Authorization", it) } }
                    .crossfade(true)
                    .build()

                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholder = painterResource(R.drawable.account_circle_96dp),
                    error = painterResource(R.drawable.account_circle_96dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            }

            ChatToolbarAvatarType.SYSTEM, ChatToolbarAvatarType.NOTE_TO_SELF -> {
                val isSystem = avatarType == ChatToolbarAvatarType.SYSTEM
                if (LocalInspectionMode.current) {
                    Icon(
                        painter = painterResource(
                            if (isSystem) R.drawable.ic_launcher_foreground else R.drawable.ic_note_to_self
                        ),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AndroidView(
                        factory = { ctx ->
                            ImageView(ctx).apply { if (isSystem) loadSystemAvatar() else loadNoteToSelfAvatar() }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            ChatToolbarAvatarType.NONE -> Unit
        }

        if (userStatus != null) {
            UserStatusBadge(
                status = userStatus,
                modifier = Modifier
                    .size(18.dp)
                    .align(Alignment.BottomEnd)
            )
        }
    }
}

/** The dot of a user [status] such as "online" or "dnd", drawn on [backgroundColor]. Nothing for "offline". */
@Composable
internal fun UserStatusBadge(
    status: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color = MaterialTheme.colorScheme.surface
) {
    val iconRes = when (status) {
        "online" -> R.drawable.online_status
        "away" -> R.drawable.ic_user_status_away
        "busy" -> R.drawable.ic_user_status_busy
        "dnd" -> R.drawable.ic_user_status_dnd
        else -> null
    }
    if (iconRes != null) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = null,
            modifier = modifier.clip(CircleShape),
            colorFilter = ColorFilter.tint(backgroundColor, BlendMode.DstOver)
        )
    }
}

@Composable
private fun SearchField(state: ChatToolbarState, callbacks: ChatToolbarCallbacks) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    // the hint and the text share one style, so the cursor lines up with the hint
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
    BasicTextField(
        value = state.searchQuery,
        onValueChange = callbacks.onSearchQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
        singleLine = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { callbacks.onSearchSubmit() }),
        decorationBox = { innerTextField ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (state.searchQuery.isEmpty()) {
                    Text(
                        text = stringResource(R.string.message_search_hint),
                        style = textStyle,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    )
                }
                innerTextField()
            }
        }
    )
}

private const val PREVIEW_WIDTH_DP = 360

@OptIn(ExperimentalMaterial3Api::class)
@Preview(name = "Normal mode · Light", widthDp = PREVIEW_WIDTH_DP)
@Preview(name = "Normal mode · Dark", widthDp = PREVIEW_WIDTH_DP, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NormalModePreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            ChatToolbar(
                state = ChatToolbarState(
                    title = "Alice",
                    subtitle = "🌵 On a trip",
                    avatarUrl = null,
                    userStatus = "online",
                    showVoiceCall = true,
                    showVideoCall = true,
                    overflowItems = listOf(
                        MenuItemData(title = "Search", onClick = {}),
                        MenuItemData(title = "Conversation info", onClick = {}),
                        MenuItemData(title = "Shared items", onClick = {})
                    ),
                    recentThreads = listOf(
                        RecentThreadMenuItem(threadId = 1, title = "Release planning", subtitle = "Mia: Sounds good"),
                        RecentThreadMenuItem(threadId = 2, title = "Bug triage", subtitle = "Leo: Fixed it")
                    ),
                    showRecentThreads = true,
                    titleClickable = true
                ),
                callbacks = ChatToolbarCallbacks()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(name = "Normal mode · RTL / Arabic", widthDp = PREVIEW_WIDTH_DP, locale = "ar")
@Composable
private fun NormalModeRtlPreview() {
    MaterialTheme(colorScheme = lightColorScheme()) {
        Surface {
            ChatToolbar(
                state = ChatToolbarState(
                    title = "أليس",
                    subtitle = "متصل",
                    showVoiceCall = true,
                    showVideoCall = true
                ),
                callbacks = ChatToolbarCallbacks()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(name = "Search mode · Light", widthDp = PREVIEW_WIDTH_DP)
@Preview(name = "Search mode · Dark", widthDp = PREVIEW_WIDTH_DP, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SearchModePreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            ChatToolbar(
                state = ChatToolbarState(
                    title = "Alice",
                    isSearchMode = true,
                    searchQuery = "hello"
                ),
                callbacks = ChatToolbarCallbacks()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(name = "Search mode · RTL / Arabic", widthDp = PREVIEW_WIDTH_DP, locale = "ar")
@Composable
private fun SearchModeRtlPreview() {
    MaterialTheme(colorScheme = lightColorScheme()) {
        Surface {
            ChatToolbar(
                state = ChatToolbarState(
                    title = "أليس",
                    isSearchMode = true,
                    searchQuery = ""
                ),
                callbacks = ChatToolbarCallbacks()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(name = "Loading · Light", widthDp = PREVIEW_WIDTH_DP)
@Preview(name = "Loading · Dark", widthDp = PREVIEW_WIDTH_DP, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun LoadingPreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            ChatToolbar(
                state = ChatToolbarState(
                    title = "Team chat",
                    isSearchMode = true,
                    isLoading = true
                ),
                callbacks = ChatToolbarCallbacks()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(name = "Thread view · Light", widthDp = PREVIEW_WIDTH_DP)
@Preview(name = "Thread view · Dark", widthDp = PREVIEW_WIDTH_DP, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ThreadViewPreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            ChatToolbar(
                state = ChatToolbarState(
                    title = "Q3 planning discussion",
                    subtitle = "12 replies",
                    threadNotificationIcon = R.drawable.baseline_notifications_24
                ),
                callbacks = ChatToolbarCallbacks()
            )
        }
    }
}
