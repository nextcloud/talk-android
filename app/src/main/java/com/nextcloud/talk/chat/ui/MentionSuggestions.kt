/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.transform.CircleCropTransformation
import com.nextcloud.talk.PhoneUtils.isPhoneNumber
import com.nextcloud.talk.R
import com.nextcloud.talk.models.json.mention.MentionDto
import com.nextcloud.talk.ui.ActorAvatarImage
import com.nextcloud.talk.ui.chat.MentionChipModel
import com.nextcloud.talk.ui.chat.resolveMentionAvatarUrl
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CharacterAvatarUtils

const val MENTION_SOURCE_CALLS = "calls"
const val MENTION_SOURCE_GUESTS = "guests"
const val MENTION_SOURCE_GROUPS = "groups"
const val MENTION_SOURCE_EMAILS = "emails"
const val MENTION_SOURCE_TEAMS = "teams"
const val MENTION_SOURCE_FEDERATION = "federated_users"

/** What the server of the chat is asked for, to show the avatars of mention suggestions. */
data class MentionAvatarSource(val baseUrl: String, val credentials: String, val roomToken: String)

/**
 * Teams use a "team/<id>" objectId that should not be exposed; show "Team" like the web client does.
 */
fun mentionSecondaryText(source: String?, objectId: String?, teamLabel: String): String =
    if (source == MENTION_SOURCE_TEAMS) {
        teamLabel
    } else {
        "@$objectId"
    }

/** The name a mention suggestion is shown and inserted with. */
fun MentionDto.displayLabel(guestLabel: String): String =
    when {
        !label.isNullOrBlank() -> label!!
        source == MENTION_SOURCE_GUESTS || source == MENTION_SOURCE_EMAILS -> guestLabel
        else -> ""
    }

/** The chip a picked mention is shown as in the input, like mentions in chat messages. */
fun MentionDto.toChipModel(
    label: String,
    avatarSource: MentionAvatarSource,
    activeUserId: String?,
    darkTheme: Boolean
): MentionChipModel {
    val type = when (source) {
        MENTION_SOURCE_GUESTS -> "guest"
        MENTION_SOURCE_EMAILS -> "email"
        MENTION_SOURCE_CALLS -> "call"
        MENTION_SOURCE_GROUPS -> "user-group"
        MENTION_SOURCE_TEAMS -> "circle"
        else -> "user"
    }
    val rawId = id.orEmpty()
    val isFederated = source == MENTION_SOURCE_FEDERATION
    return MentionChipModel(
        id = rawId,
        rawId = rawId,
        name = label,
        type = type,
        isFederated = isFederated,
        isSelfMention = !isFederated && type == "user" && rawId == activeUserId,
        isClickableUserMention = false,
        avatarUrl = resolveMentionAvatarUrl(
            rawId = rawId,
            type = type,
            mentionId = rawId,
            isFederated = isFederated,
            activeUserBaseUrl = avatarSource.baseUrl,
            roomToken = avatarSource.roomToken,
            darkTheme = darkTheme
        ),
        avatarAuthHeader = avatarSource.credentials.takeIf { isFederated }
    )
}

@Composable
fun MentionSuggestionList(
    suggestions: List<MentionDto>,
    query: String,
    avatarSource: MentionAvatarSource,
    onSuggestionClick: (MentionDto) -> Unit,
    modifier: Modifier = Modifier
) {
    // the rows are keyed by their suggestion, and equal keys would crash the list
    val distinctSuggestions = remember(suggestions) { suggestions.distinctBy { it.key() } }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colorResource(R.color.bg_default),
        shadowElevation = suggestionsElevation
    ) {
        LazyColumn(modifier = Modifier.heightIn(max = suggestionsMaxHeight)) {
            items(distinctSuggestions, key = { it.key() }) { mention ->
                MentionSuggestionItem(
                    mention = mention,
                    query = query,
                    avatarSource = avatarSource,
                    onClick = { onSuggestionClick(mention) }
                )
            }
        }
    }
}

@Composable
private fun MentionSuggestionItem(
    mention: MentionDto,
    query: String,
    avatarSource: MentionAvatarSource,
    onClick: () -> Unit
) {
    val guestLabel = stringResource(R.string.nc_guest)
    val name = mention.displayLabel(guestLabel)
    val secondaryText = mentionSecondaryText(mention.source, mention.id, stringResource(R.string.nc_team))
    val highlightColor = MaterialTheme.colorScheme.primary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = itemHorizontalPadding, vertical = itemVerticalPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MentionAvatar(
            mention = mention,
            name = name,
            avatarSource = avatarSource,
            modifier = Modifier.size(avatarSize)
        )
        Spacer(modifier = Modifier.width(itemHorizontalPadding))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = remember(name, query, highlightColor) { name.highlighted(query, highlightColor) },
                color = colorResource(R.color.conversation_item_header),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = remember(secondaryText, query, highlightColor) {
                    secondaryText.highlighted(query, highlightColor)
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MentionAvatar(
    mention: MentionDto,
    name: String,
    avatarSource: MentionAvatarSource,
    modifier: Modifier = Modifier
) {
    when (mention.source) {
        MENTION_SOURCE_CALLS -> PlaceholderAvatar(
            if (isPhoneNumber(name)) R.drawable.ic_phone_small else R.drawable.ic_avatar_group_small,
            modifier
        )

        MENTION_SOURCE_GROUPS -> PlaceholderAvatar(R.drawable.ic_avatar_group_small, modifier)

        MENTION_SOURCE_TEAMS -> PlaceholderAvatar(R.drawable.ic_avatar_team_small, modifier)

        MENTION_SOURCE_GUESTS, MENTION_SOURCE_EMAILS -> ActorAvatarImage(
            avatar = CharacterAvatarUtils.guestAvatar(name, stringResource(R.string.nc_guest)),
            modifier = modifier.clip(CircleShape)
        )

        else -> {
            val isDark = isSystemInDarkTheme()
            val url = if (mention.source == MENTION_SOURCE_FEDERATION) {
                ApiUtils.getUrlForFederatedAvatar(
                    avatarSource.baseUrl,
                    avatarSource.roomToken,
                    mention.id.orEmpty(),
                    if (isDark) 1 else 0,
                    true
                )
            } else {
                ApiUtils.getUrlForAvatar(avatarSource.baseUrl, mention.id, true, isDark)
            }
            val context = LocalContext.current
            val request = remember(url, avatarSource.credentials) {
                ImageRequest.Builder(context)
                    .data(url)
                    .addHeader("Authorization", avatarSource.credentials)
                    .transformations(CircleCropTransformation())
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = stringResource(R.string.avatar),
                contentScale = ContentScale.Crop,
                placeholder = painterResource(R.drawable.account_circle_48dp),
                error = painterResource(R.drawable.account_circle_48dp),
                modifier = modifier.clip(CircleShape)
            )
        }
    }
}

@Composable
private fun PlaceholderAvatar(@DrawableRes iconRes: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = stringResource(R.string.avatar),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxSize()
        )
    }
}

private fun String.highlighted(query: String, color: Color): AnnotatedString =
    buildAnnotatedString {
        append(this@highlighted)
        if (query.isEmpty()) return@buildAnnotatedString
        val source = this@highlighted.lowercase()
        val term = query.lowercase()
        var start = source.indexOf(term)
        while (start != -1) {
            addStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold), start, start + term.length)
            start = source.indexOf(term, start + term.length)
        }
    }

private val suggestionsElevation = 6.dp
private val suggestionsMaxHeight = 320.dp

private fun MentionDto.key() = "$source/$id"
private val avatarSize = 40.dp
private val itemHorizontalPadding = 16.dp
private val itemVerticalPadding = 8.dp
