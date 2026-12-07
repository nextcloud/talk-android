/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.ui.chat.MentionChipIcon
import com.nextcloud.talk.ui.chat.mentionAvatarSize
import com.nextcloud.talk.ui.chat.resolveMentionFallbackIcon
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * The text field can't hold inline content, so a picked mention stays text: its "@" is widened and hidden to make room
 * for the avatar, which is placed over it, and the rounded background of the chip is drawn behind the text.
 */

/** Colors the picked mentions of [inputText] like chips and makes room for their avatars. */
@Composable
fun rememberMentionChipsTransformation(inputText: MessageInputText, textStyle: TextStyle): OutputTransformation {
    val colors = mentionChipColors()
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val atSpacing = remember(textStyle, density) {
        val atWidth = textMeasurer.measure("@", textStyle).size.width
        val target = with(density) { (chipStartPadding + mentionAvatarSize + chipAvatarGap).toPx() }
        with(density) { (target - atWidth).coerceAtLeast(0f).toSp() }
    }
    return remember(inputText, colors, atSpacing) {
        val atStyle = SpanStyle(color = Color.Transparent, letterSpacing = atSpacing)
        OutputTransformation {
            inputText.mentions.filter { it.chip != null && it.end <= length }.forEach { mention ->
                addStyle(atStyle, mention.start, mention.start + 1)
                addStyle(SpanStyle(color = colors.foreground(mention)), mention.start + 1, mention.end)
            }
        }
    }
}

/**
 * Shows the chips of the picked mentions of [inputText] for the [innerTextField] of a text field that is scrolled by
 * [scrollState] and laid out as [textLayout] tells.
 */
@Composable
fun MentionChipsLayer(
    inputText: MessageInputText,
    textLayout: () -> TextLayoutResult?,
    scrollState: ScrollState,
    innerTextField: @Composable () -> Unit
) {
    val colors = mentionChipColors()
    val chips = inputText.mentions.filter { it.chip != null }
    Box(
        modifier = Modifier
            .drawBehind {
                val layout = textLayout() ?: return@drawBehind
                chips.forEach { drawChipBackground(layout, it, colors.background(it), scrollState.value.toFloat()) }
            }
    ) {
        innerTextField()
        chips.forEach { mention ->
            val chip = mention.chip!!
            key(mention.start, chip.id) {
                Box(
                    modifier = Modifier.offset {
                        avatarPosition(textLayout(), mention, scrollState.value) ?: IntOffset(HIDDEN, HIDDEN)
                    }
                ) {
                    MentionChipIcon(mention = chip, fallbackIcon = resolveMentionFallbackIcon(chip))
                }
            }
        }
    }
}

private class MentionChipColors(
    private val chipBackground: Color,
    private val chipForeground: Color,
    private val selfBackground: Color,
    private val selfForeground: Color
) {
    fun background(mention: InputMention) = if (mention.chip?.isSelfMention == true) selfBackground else chipBackground
    fun foreground(mention: InputMention) = if (mention.chip?.isSelfMention == true) selfForeground else chipForeground
}

@Composable
private fun mentionChipColors(): MentionChipColors {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        MentionChipColors(scheme.surfaceContainerHighest, scheme.onSurface, scheme.primary, scheme.onPrimary)
    }
}

private fun DrawScope.drawChipBackground(
    layout: TextLayoutResult,
    mention: InputMention,
    color: Color,
    scrollY: Float
) {
    if (mention.end > layout.layoutInput.text.length || mention.end <= mention.start) return
    val height = chipHeight.toPx()
    val radius = CornerRadius(height / 2)
    val firstLine = layout.getLineForOffset(mention.start)
    val lastLine = layout.getLineForOffset(mention.end - 1)
    for (line in firstLine..lastLine) {
        val left = if (line == firstLine) layout.getBoundingBox(mention.start).left else layout.getLineLeft(line)
        val right = if (line == lastLine) {
            layout.getBoundingBox(mention.end - 1).right + chipEndPadding.toPx()
        } else {
            layout.getLineRight(line)
        }
        val center = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2 - scrollY
        drawRoundRect(
            color = color,
            topLeft = Offset(minOf(left, right), center - height / 2),
            size = Size(abs(right - left), height),
            cornerRadius = radius
        )
    }
}

private fun Density.avatarPosition(layout: TextLayoutResult?, mention: InputMention, scrollY: Int): IntOffset? {
    if (layout == null || mention.end > layout.layoutInput.text.length) return null
    val line = layout.getLineForOffset(mention.start)
    val center = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2 - scrollY
    val x = layout.getBoundingBox(mention.start).left + chipStartPadding.toPx()
    return IntOffset(x.roundToInt(), (center - mentionAvatarSize.toPx() / 2).roundToInt())
}

private val chipHeight = 24.dp
private val chipStartPadding = 2.dp
private val chipAvatarGap = 4.dp
private val chipEndPadding = 4.dp
private const val HIDDEN = -10_000
