/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2017-2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nextcloud.talk.R
import com.nextcloud.talk.contacts.loadImage
import com.nextcloud.talk.events.UserMentionClickEvent
import com.nextcloud.talk.ui.ActorAvatarImage
import com.nextcloud.talk.ui.theme.LocalViewThemeUtils
import com.nextcloud.talk.utils.ActorAvatar
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CharacterAvatarUtils
import org.greenrobot.eventbus.EventBus

val mentionParameterTypes = setOf("user", "guest", "call", "user-group", "email", "circle")

val mentionAvatarSize = 20.dp
val mentionIconSize = 20.dp

private const val MIN_CHIP_LABEL_LENGTH = 4
private const val MAX_CHIP_LABEL_LENGTH = 22
private const val CHIP_FIXED_OVERHEAD_DP = 33f
private const val CHIP_CHAR_WIDTH_EM = 0.56f
private const val CHIP_SINGLE_LINE_HEIGHT_DP = 24f
private const val CHIP_MULTILINE_HEIGHT_DP = 26f
private const val CHIP_FALLBACK_FONT_SIZE_SP = 16f
private const val CHIP_BACKGROUND_ALPHA = 0.1f

/** The padding above and below the avatar and name of a single line [MentionChip]. */
val mentionChipVerticalPadding = 2.dp

/** The width of a [MentionChip] besides its name: the paddings, the avatar and the gap between avatar and name. */
val mentionChipFixedWidth = CHIP_FIXED_OVERHEAD_DP.dp
private val multilineChipVerticalPadding = 3.dp

data class MentionChipModel(
    val id: String,
    val rawId: String,
    val name: String,
    val type: String,
    val isFederated: Boolean,
    val isSelfMention: Boolean,
    val isClickableUserMention: Boolean,
    val avatarUrl: String?,
    val avatarAuthHeader: String? = null
) {
    /** Whether the chip is shown in the primary color, see [isHighlightedMention]. */
    val isHighlighted: Boolean
        get() = isHighlightedMention(type, isSelfMention)
}

/** The background of a chip that isn't highlighted: a slight shade of whatever it is shown on. */
@Composable
fun mentionChipBackgroundColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = CHIP_BACKGROUND_ALPHA)

/** Whether a mention is shown in the primary color, like in the web client: that of the user and of everyone. */
fun isHighlightedMention(type: String, isSelfMention: Boolean): Boolean = isSelfMention || type == "call"

fun parseMentionChipModel(
    key: String,
    messageParameters: Map<String, Map<String, String>>,
    activeUserId: String?,
    activeUserBaseUrl: String?,
    roomToken: String?,
    enableMentionClicks: Boolean = true,
    authHeader: String? = null,
    darkTheme: Boolean = false
): MentionChipModel? =
    messageParameters[key]
        ?.takeIf { it["type"] in mentionParameterTypes }
        ?.let { parameter ->
            val type = parameter["type"]!!
            val rawId = parameter["id"].orEmpty()
            val name = parameter["name"].orEmpty()
            val server = parameter["server"]
            val isFederated = !server.isNullOrEmpty()
            val mentionId = if (isFederated) "$rawId@$server" else rawId
            val isSelfMention = rawId == activeUserId
            val avatarUrl = resolveMentionAvatarUrl(
                rawId = rawId,
                type = type,
                mentionId = mentionId,
                isFederated = isFederated,
                activeUserBaseUrl = activeUserBaseUrl,
                roomToken = roomToken,
                darkTheme = darkTheme
            )

            MentionChipModel(
                id = mentionId,
                rawId = rawId,
                name = name,
                type = type,
                isFederated = isFederated,
                isSelfMention = isSelfMention,
                isClickableUserMention = enableMentionClicks && type == "user" && !isSelfMention && !isFederated,
                avatarUrl = avatarUrl,
                avatarAuthHeader = authHeader.takeIf { mentionAvatarNeedsAuth(type, isFederated) }
            )
        }

@Suppress("LongParameterList")
fun resolveMentionAvatarUrl(
    rawId: String,
    type: String,
    mentionId: String,
    isFederated: Boolean,
    activeUserBaseUrl: String?,
    roomToken: String?,
    darkTheme: Boolean = false
): String? {
    val baseUrl = activeUserBaseUrl ?: return null
    return when {
        isFederated && !roomToken.isNullOrEmpty() -> ApiUtils.getUrlForFederatedAvatar(
            baseUrl = baseUrl,
            token = roomToken,
            cloudId = mentionId,
            darkTheme = if (darkTheme) 1 else 0,
            requestBigSize = false
        )
        // Guests and email participants have no avatar on the server, so nothing is requested for
        // them - their chip is drawn from resolveMentionCharacter instead, as on web
        type == "guest" || type == "email" -> null
        // the mention of everyone shows the avatar of the conversation
        type == "call" && !roomToken.isNullOrEmpty() ->
            ApiUtils.getUrlForConversationAvatarWithVersion(1, baseUrl, roomToken, darkTheme, null)
        type == "call" || type == "user-group" || type == "circle" -> null
        rawId.isNotEmpty() -> ApiUtils.getUrlForAvatar(baseUrl, rawId, false, darkTheme)
        else -> null
    }
}

/** Whether the avatar of a mention needs the credentials of the user: those of other servers and conversations. */
fun mentionAvatarNeedsAuth(type: String, isFederated: Boolean): Boolean = isFederated || type == "call"

fun resolveMentionFallbackIcon(mention: MentionChipModel): Int =
    when {
        mention.type == "call" && mention.name.startsWith("+") -> R.drawable.icon_circular_phone
        mention.type == "call" -> R.drawable.ic_circular_group_mentions
        mention.type == "user-group" -> R.drawable.ic_circular_group_mentions
        mention.type == "circle" -> R.drawable.icon_circular_team
        mention.isSelfMention -> R.drawable.mention_chip
        else -> R.drawable.ic_circular_user
    }

fun estimateMentionChipWidthInEm(label: String, fontSizeSp: Float): Float {
    val clampedLength = label.length.coerceIn(MIN_CHIP_LABEL_LENGTH, MAX_CHIP_LABEL_LENGTH)
    return CHIP_FIXED_OVERHEAD_DP / fontSizeSp + (clampedLength * CHIP_CHAR_WIDTH_EM)
}

fun buildMentionInlineContent(
    mention: MentionChipModel,
    textStyle: TextStyle,
    isMultilineLayout: Boolean,
    onDisabledMentionClick: (() -> Unit)? = null
): InlineTextContent {
    val fontSizeSp = if (textStyle.fontSize.isSpecified) textStyle.fontSize.value else CHIP_FALLBACK_FONT_SIZE_SP
    val width = estimateMentionChipWidthInEm(mention.name, fontSizeSp)
    val heightDp = if (isMultilineLayout) CHIP_MULTILINE_HEIGHT_DP else CHIP_SINGLE_LINE_HEIGHT_DP
    val heightEm = heightDp / fontSizeSp
    val verticalAlign = if (isMultilineLayout) PlaceholderVerticalAlign.Bottom else PlaceholderVerticalAlign.Center
    val boxAlignment = if (isMultilineLayout) Alignment.BottomStart else Alignment.Center
    return InlineTextContent(
        placeholder = Placeholder(
            width = width.em,
            height = heightEm.em,
            placeholderVerticalAlign = verticalAlign
        )
    ) { _ ->
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = boxAlignment
        ) {
            MentionChip(
                mention = mention,
                textStyle = textStyle,
                isMultilineLayout = isMultilineLayout,
                onDisabledMentionClick = onDisabledMentionClick
            )
        }
    }
}

fun AnnotatedString.Builder.appendMentionChip(
    inlineId: String,
    mention: MentionChipModel,
    inlineContent: MutableMap<String, InlineTextContent>,
    textStyle: TextStyle,
    isMultilineLayout: Boolean,
    onDisabledMentionClick: (() -> Unit)? = null
) {
    inlineContent[inlineId] = buildMentionInlineContent(mention, textStyle, isMultilineLayout, onDisabledMentionClick)
    appendInlineContent(inlineId, "@${mention.name}")
}

fun AnnotatedString.Builder.appendBoldToken(text: String) {
    val start = length
    append(text)
    addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
}

@Suppress("LongMethod")
@Composable
fun MentionChip(
    mention: MentionChipModel,
    textStyle: TextStyle,
    isMultilineLayout: Boolean,
    onDisabledMentionClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val viewThemeUtils = LocalViewThemeUtils.current
    val density = LocalDensity.current
    val chipCornerRadius = dimensionResource(R.dimen.standard_padding)
    val chipTextSize = with(density) {
        if (textStyle.fontSize.isSpecified) {
            textStyle.fontSize
        } else {
            dimensionResource(R.dimen.chat_text_size).value.sp
        }
    }
    val backgroundColor = if (mention.isHighlighted) {
        viewThemeUtils.getColorScheme(context).primary
    } else {
        mentionChipBackgroundColor()
    }
    val textColor = if (mention.isHighlighted) {
        viewThemeUtils.getColorScheme(context).onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val fallbackIcon = resolveMentionFallbackIcon(mention)
    val verticalPadding = if (isMultilineLayout) multilineChipVerticalPadding else mentionChipVerticalPadding
    val chipContentDescription = if (mention.isClickableUserMention) {
        stringResource(R.string.mention_open_chat_with, mention.name)
    } else {
        mention.name
    }

    val clickModifier = when {
        mention.isClickableUserMention -> Modifier.clickable {
            EventBus.getDefault().post(UserMentionClickEvent(mention.id))
        }

        onDisabledMentionClick != null -> Modifier.clickable {
            onDisabledMentionClick()
        }

        else -> Modifier
    }

    Row(
        modifier = Modifier
            .semantics {
                contentDescription = chipContentDescription
                if (mention.isClickableUserMention) role = Role.Button
            }
            .clip(RoundedCornerShape(chipCornerRadius))
            .background(backgroundColor)
            .then(clickModifier)
            .padding(start = verticalPadding, top = verticalPadding, end = 4.dp, bottom = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        MentionChipIcon(mention = mention, fallbackIcon = fallbackIcon)

        Text(
            text = mention.name,
            color = textColor,
            maxLines = 1,
            modifier = Modifier.padding(end = 3.dp),
            style = textStyle.copy(
                color = textColor,
                fontSize = chipTextSize,
                fontWeight = FontWeight.Normal,
                fontStyle = FontStyle.Normal,
                fontFamily = FontFamily.Default
            )
        )
    }
}

@Composable
fun MentionChipIcon(mention: MentionChipModel, fallbackIcon: Int) {
    val guestLabel = stringResource(R.string.nc_guest)
    // A mentioned guest has no avatar on the server, so their chip is drawn from their name
    val character = remember(mention.type, mention.rawId, mention.name, guestLabel) {
        CharacterAvatarUtils.avatarFor(mention.type, mention.rawId, mention.name, guestLabel)
            as? ActorAvatar.Character
    }
    when {
        character != null -> ActorAvatarImage(
            avatar = character,
            modifier = Modifier.size(mentionAvatarSize)
        )

        mention.avatarUrl != null -> {
            val context = LocalContext.current
            val loadedImage = remember(mention.avatarUrl, mention.avatarAuthHeader) {
                loadImage(mention.avatarUrl, context, fallbackIcon, mention.avatarAuthHeader)
            }
            AsyncImage(model = loadedImage, contentDescription = null, modifier = Modifier.size(mentionAvatarSize))
        }

        else -> Icon(
            painter = painterResource(fallbackIcon),
            contentDescription = null,
            modifier = Modifier.size(mentionIconSize),
            tint = Color.Unspecified
        )
    }
}
