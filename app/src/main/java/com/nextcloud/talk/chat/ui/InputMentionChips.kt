/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.ui.chat.MentionChip
import com.nextcloud.talk.ui.chat.mentionAvatarSize
import com.nextcloud.talk.ui.chat.mentionChipFixedWidth
import com.nextcloud.talk.ui.chat.mentionChipVerticalPadding
import kotlin.math.roundToInt

/*
 * The text field can't hold inline content, so a picked mention stays text, which is hidden: its "@" is stretched to
 * make room for the parts of the chip besides the name, and the same chip as in chat messages is placed over it. The
 * lines of the text field are high enough for a chip.
 */

/** The line height for text in [textStyle] that fits a mention chip, with a gap to the chips of other lines. */
@Composable
fun rememberMentionChipLineHeight(textStyle: TextStyle): TextUnit {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(textStyle, density) {
        with(density) {
            val textHeight = textMeasurer.measure("@", textStyle).size.height.toFloat()
            val chipHeight = maxOf(mentionAvatarSize.toPx(), textHeight) + 2 * mentionChipVerticalPadding.toPx()
            (chipHeight + chipLineGap.toPx()).toSp()
        }
    }
}

/** Hides the picked mentions of [inputText] in text with [textStyle] and makes room for their chips. */
@Composable
fun rememberMentionChipsTransformation(inputText: MessageInputText, textStyle: TextStyle): OutputTransformation {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val atScale = remember(textStyle, density) {
        val atWidth = textMeasurer.measure("@", textStyle).getBoundingBox(0).width
        val fixedWidth = with(density) { mentionChipFixedWidth.toPx() }
        if (atWidth > 0f) fixedWidth / atWidth else 1f
    }
    return remember(inputText, atScale) {
        val atStyle = SpanStyle(color = Color.Transparent, textGeometricTransform = TextGeometricTransform(atScale))
        val nameStyle = SpanStyle(color = Color.Transparent)
        OutputTransformation {
            inputText.mentions.filter { it.chip != null && it.end <= length }.forEach { mention ->
                // the chip is a single line, so the hidden name must not wrap either
                for (i in mention.start + 1 until mention.end) {
                    if (asCharSequence()[i] == ' ') replace(i, i + 1, NO_BREAK_SPACE)
                }
                addStyle(atStyle, mention.start, mention.start + 1)
                addStyle(nameStyle, mention.start + 1, mention.end)
            }
        }
    }
}

/**
 * Shows the chips of the picked mentions of [inputText], with their names in [textStyle], for the [innerTextField] of
 * a text field that is scrolled by [scrollState] and laid out as [textLayout] tells.
 */
@Composable
fun MentionChipsLayer(
    inputText: MessageInputText,
    textStyle: TextStyle,
    textLayout: () -> TextLayoutResult?,
    scrollState: ScrollState,
    innerTextField: @Composable () -> Unit
) {
    Box {
        innerTextField()
        inputText.mentions.filter { it.chip != null }.forEach { mention ->
            val chip = mention.chip!!
            key(mention.start, chip.id) {
                Box(modifier = Modifier.chipPosition(textLayout, mention, scrollState)) {
                    MentionChip(mention = chip, textStyle = textStyle, isMultilineLayout = false)
                }
            }
        }
    }
}

/** Places the chip at the start of the hidden text of [mention], centered on its line. */
private fun Modifier.chipPosition(
    textLayout: () -> TextLayoutResult?,
    mention: InputMention,
    scrollState: ScrollState
) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        val layout = textLayout()
        if (layout == null || mention.end > layout.layoutInput.text.length) {
            placeable.place(HIDDEN, HIDDEN)
            return@layout
        }
        val line = layout.getLineForOffset(mention.start)
        val center = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2 - scrollState.value
        val x = layout.getBoundingBox(mention.start).left
        placeable.place(x.roundToInt(), (center - placeable.height / 2f).roundToInt())
    }
}

private val chipLineGap = 2.dp
private const val NO_BREAK_SPACE = " "
private const val HIDDEN = -10_000
