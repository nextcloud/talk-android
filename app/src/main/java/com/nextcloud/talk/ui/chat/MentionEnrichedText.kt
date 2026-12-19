/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.ui.chat

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDecoration
import com.nextcloud.talk.chat.ui.model.ChatMessageUi
import com.nextcloud.talk.utils.DisplayUtils
import kotlin.math.max
import kotlin.math.min

/**
 * Ends a text cut after its most lines, the same as Android's own ellipsis. That one is missing where the text is
 * cut at a line break, so the text is cut here, see [ellipsisCutoff].
 */
internal const val TEXT_ELLIPSIS = "\u2026"

private val messageTokenRegex =
    Regex("""(\{[^{}]+\}|\*\*.*?\*\*|\*.*?\*|~~.*?~~|`.*?`|\[.*?]\(.*?\)|https?://\S+)""")

private data class MentionRichText(val annotated: AnnotatedString, val inlineContent: Map<String, InlineTextContent>)

@Composable
fun MentionEnrichedText(
    message: ChatMessageUi,
    modifier: Modifier = Modifier,
    textStyle: TextStyle,
    maxLines: Int = Int.MAX_VALUE,
    highlightSearchTerm: String? = null,
    enableMentionClicks: Boolean = true,
    enableLinks: Boolean = true,
    onDisabledMentionClick: (() -> Unit)? = null
) {
    var isMultilineLayout by remember(message.id, message.message) {
        mutableStateOf(message.message.contains("\n") || message.message.contains("\r"))
    }
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant
    val darkTheme = DisplayUtils.isDarkModeOn(LocalContext.current)
    val richText = remember(
        message,
        isMultilineLayout,
        linkColor,
        codeBackground,
        textStyle,
        enableLinks,
        darkTheme
    ) {
        buildMentionRichText(
            message = message,
            linkColor = linkColor,
            codeBackground = codeBackground,
            textStyle = textStyle,
            isMultilineLayout = isMultilineLayout,
            enableMentionClicks = enableMentionClicks,
            enableLinks = enableLinks,
            onDisabledMentionClick = onDisabledMentionClick,
            darkTheme = darkTheme
        )
    }
    val highlightedText = remember(richText.annotated, highlightSearchTerm) {
        richText.annotated.withSearchHighlight(highlightSearchTerm)
    }
    val resolvedTextStyle = if (richText.inlineContent.isEmpty()) {
        textStyle
    } else {
        textStyle.copy(lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified)
    }
    val ellipsized = rememberEllipsizedText(highlightedText, maxLines, resolvedTextStyle)

    Text(
        modifier = modifier,
        text = ellipsized.text,
        inlineContent = richText.inlineContent,
        style = resolvedTextStyle,
        maxLines = maxLines,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        onTextLayout = { textLayoutResult ->
            val isCurrentlyMultiline = textLayoutResult.lineCount > 1
            if (isMultilineLayout != isCurrentlyMultiline) {
                isMultilineLayout = isCurrentlyMultiline
            }
            ellipsized.onTextLayout(textLayoutResult)
        }
    )
}

/** [text] cut after [maxLines] lines and ended with [TEXT_ELLIPSIS], once [onTextLayout] has seen it overflow. */
private class EllipsizedText(
    private val fullText: AnnotatedString,
    private val maxLines: Int,
    private val ellipsisWidth: Float
) {
    private var cutoff by mutableStateOf<Int?>(null)

    val text: AnnotatedString
        get() = cutoff?.let { fullText.subSequence(0, it) + AnnotatedString(TEXT_ELLIPSIS) } ?: fullText

    fun onTextLayout(result: TextLayoutResult) {
        if (cutoff == null && result.didOverflowHeight) cutoff = result.ellipsisCutoff(maxLines - 1, ellipsisWidth)
    }
}

@Composable
private fun rememberEllipsizedText(text: AnnotatedString, maxLines: Int, style: TextStyle): EllipsizedText {
    val textMeasurer = rememberTextMeasurer()
    return remember(text, maxLines, style) {
        EllipsizedText(text, maxLines, textMeasurer.measure(TEXT_ELLIPSIS, style).size.width.toFloat())
    }
}

/**
 * Where to cut the text after [lastLine] so that [TEXT_ELLIPSIS], [ellipsisWidth] wide, still fits on it. Unlike
 * [androidx.compose.ui.text.style.TextOverflow.Ellipsis] this also ends a text that is cut at a line break.
 */
private fun TextLayoutResult.ellipsisCutoff(lastLine: Int, ellipsisWidth: Float): Int {
    val constraints = layoutInput.constraints
    val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth.toFloat() else size.width.toFloat()
    val lineStart = getLineStart(lastLine)
    val x = if (getParagraphDirection(lineStart) == ResolvedTextDirection.Rtl) {
        max(getLineLeft(lastLine), ellipsisWidth)
    } else {
        min(getLineRight(lastLine), maxWidth - ellipsisWidth)
    }
    val y = (getLineTop(lastLine) + getLineBottom(lastLine)) / 2
    var end = min(getOffsetForPosition(Offset(x, y)), getLineEnd(lastLine, visibleEnd = true))
    while (end > lineStart && layoutInput.text[end - 1].isWhitespace()) end--
    return end
}

private fun buildMentionRichText(
    message: ChatMessageUi,
    linkColor: Color,
    codeBackground: Color,
    textStyle: TextStyle,
    isMultilineLayout: Boolean,
    enableMentionClicks: Boolean,
    enableLinks: Boolean,
    onDisabledMentionClick: (() -> Unit)?,
    darkTheme: Boolean
): MentionRichText {
    val inlineContent = linkedMapOf<String, InlineTextContent>()
    var mentionCounter = 0

    val annotated = buildAnnotatedString {
        var lastIndex = 0
        for (match in messageTokenRegex.findAll(message.plainMessage)) {
            val range = match.range
            if (lastIndex < range.first) {
                append(message.plainMessage.substring(lastIndex, range.first))
            }

            val token = match.value
            when {
                token.startsWith("{") && token.endsWith("}") -> {
                    val key = token.removePrefix("{").removeSuffix("}")
                    val mention = parseMentionChipModel(
                        key = key,
                        messageParameters = message.messageParameters,
                        activeUserId = message.activeUserId,
                        activeUserBaseUrl = message.activeUserBaseUrl,
                        roomToken = message.roomToken,
                        enableMentionClicks = enableMentionClicks,
                        authHeader = message.authHeader,
                        darkTheme = darkTheme
                    )
                    if (mention == null) {
                        appendFallbackParameter(token, message.messageParameters)
                    } else {
                        val inlineId = "mention-${message.id}-$mentionCounter"
                        mentionCounter += 1
                        appendMentionChip(
                            inlineId,
                            mention,
                            inlineContent,
                            textStyle,
                            isMultilineLayout,
                            onDisabledMentionClick
                        )
                    }
                }

                token.startsWith(
                    "**"
                ) -> appendStyledToken(token.removeSurrounding("**"), SpanStyle(fontWeight = FontWeight.Bold))
                token.startsWith(
                    "*"
                ) -> appendStyledToken(token.removeSurrounding("*"), SpanStyle(fontStyle = FontStyle.Italic))
                token.startsWith(
                    "~~"
                ) -> appendStyledToken(
                    token.removeSurrounding("~~"),
                    SpanStyle(textDecoration = TextDecoration.LineThrough)
                )
                token.startsWith("`") -> {
                    appendStyledToken(
                        token.removeSurrounding("`"),
                        SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)
                    )
                }

                token.startsWith("[") -> {
                    val textPart = token.substringAfter("[").substringBefore("]")
                    val url = token.substringAfter("(").substringBefore(")")
                    if (enableLinks) appendLinkedToken(textPart, url, linkColor) else append(textPart)
                }

                token.startsWith("http") -> {
                    if (enableLinks) appendLinkedToken(token, token, linkColor) else append(token)
                }
            }

            lastIndex = range.last + 1
        }

        if (lastIndex < message.plainMessage.length) {
            append(message.plainMessage.substring(lastIndex))
        }
    }

    return MentionRichText(annotated = annotated, inlineContent = inlineContent)
}

private fun AnnotatedString.Builder.appendStyledToken(text: String, style: SpanStyle) {
    val start = length
    append(text)
    addStyle(style, start, length)
}

private fun AnnotatedString.Builder.appendLinkedToken(text: String, url: String, linkColor: Color) {
    val start = length
    append(text)
    addStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline), start, length)
    addLink(LinkAnnotation.Url(url), start, length)
}

private fun AnnotatedString.Builder.appendFallbackParameter(
    token: String,
    messageParameters: Map<String, Map<String, String>>
) {
    val key = token.removePrefix("{").removeSuffix("}")
    val replacementText = messageParameters[key]?.get("name")
    if (replacementText == null) {
        append(token)
    } else {
        append(replacementText)
    }
}
