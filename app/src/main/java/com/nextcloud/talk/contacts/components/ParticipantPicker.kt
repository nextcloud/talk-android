/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts.components

import android.content.res.Configuration
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedSuggestionChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.R
import com.nextcloud.talk.contacts.key
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto

private val chipAvatarSize = InputChipDefaults.AvatarSize
private val chipLabelMaxWidth = 160.dp
private val chipSpacing = 8.dp
private const val MAX_CHIP_LINES = 2
private const val EXPANDED_VISIBLE_LINES = 3.5f
private val chipLineHeight = 48.dp
private val expandedMaxHeight = chipLineHeight * EXPANDED_VISIBLE_LINES
private val fadeLength = 32.dp

/**
 * Search input of the participant picker, focused when it is first shown. It keeps the text itself, starting with
 * [initialQuery], so fast typing isn't overtaken by the query coming back through [onQueryChange].
 */
@Composable
fun ParticipantSearchField(initialQuery: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val updateQuery: (String) -> Unit = {
        query = it
        onQueryChange(it)
    }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    OutlinedTextField(
        value = query,
        onValueChange = updateQuery,
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
        placeholder = { Text(stringResource(R.string.nc_search)) },
        leadingIcon = {
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.ic_search_24px),
                contentDescription = null
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { updateQuery("") }) {
                    Icon(
                        imageVector = ImageVector.vectorResource(R.drawable.ic_close_search),
                        contentDescription = stringResource(R.string.nc_search_clear)
                    )
                }
            }
        },
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(
            onSearch = { keyboardController?.hide() }
        )
    )
}

/**
 * The selected participants as chips over at most [MAX_CHIP_LINES] lines. Clicking a chip removes the participant.
 * Participants that don't fit are summed up in a chip showing all of them, in an area that scrolls when it gets
 * taller than [expandedMaxHeight], cutting the last visible line in half to hint at the hidden ones. A chip over
 * its bottom end folds them again, with room left below the last line to scroll it clear of that chip.
 */
@Composable
fun SelectedParticipantsChips(
    participants: List<AutocompleteUserDto>,
    avatarUrl: (String) -> String,
    onRemove: (AutocompleteUserDto) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var isOverflowing by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    ScrollToAddedChip(scrollState, participants.size, enabled = expanded)

    val showLess = expanded && isOverflowing
    Box(modifier.fillMaxWidth().animateContentSize()) {
        SubcomposeLayout(
            Modifier
                .fillMaxWidth()
                .heightIn(max = expandedMaxHeight)
                .fadingEdges(scrollState)
                .verticalScroll(scrollState)
                .padding(start = 16.dp, end = 16.dp, bottom = if (showLess) chipLineHeight else 0.dp)
        ) { constraints ->
            val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
            val maxWidth = constraints.maxWidth
            val spacing = chipSpacing.roundToPx()
            val chips = subcompose(ChipSlot.Chips) {
                participants.forEach { participant ->
                    key(participant.key()) {
                        ParticipantChip(participant, avatarUrl, onRemove)
                    }
                }
            }.map { it.measure(looseConstraints) }

            val chipWidths = chips.map { it.width }
            val overflows = flowLines(chipWidths, maxWidth, spacing).size > MAX_CHIP_LINES
            isOverflowing = overflows
            val visibleCount: Int
            val indicator: Placeable?
            if (!overflows || expanded) {
                visibleCount = chips.size
                indicator = null
            } else {
                val widestIndicator = subcompose(ChipSlot.WidestIndicator) {
                    ToggleChip(moreLabel(participants.size), onClick = {})
                }.single().measure(looseConstraints)
                visibleCount = visibleChipCount(chipWidths, widestIndicator.width, maxWidth, spacing, MAX_CHIP_LINES)
                indicator = subcompose(ChipSlot.Indicator) {
                    ToggleChip(moreLabel(participants.size - visibleCount)) { expanded = true }
                }.single().measure(looseConstraints)
            }

            placeInLines(chips.take(visibleCount) + listOfNotNull(indicator), maxWidth, spacing)
        }
        if (showLess) {
            ToggleChip(
                label = stringResource(R.string.nc_show_less),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp)
            ) { expanded = false }
        }
    }
}

/**
 * Scrolls to the end once a chip is added to [count].
 */
@Composable
private fun ScrollToAddedChip(scrollState: ScrollState, count: Int, enabled: Boolean) {
    var previousCount by remember { mutableIntStateOf(count) }
    LaunchedEffect(count) {
        if (enabled && count > previousCount) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
        previousCount = count
    }
}

/**
 * Fades out the content at the edges it can be scrolled towards.
 */
private fun Modifier.fadingEdges(scrollState: ScrollState): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            val fadeHeight = fadeLength.toPx().coerceAtMost(size.height / 2)
            if (scrollState.canScrollBackward) {
                drawRect(
                    brush = Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, endY = fadeHeight),
                    size = Size(size.width, fadeHeight),
                    blendMode = BlendMode.DstIn
                )
            }
            if (scrollState.canScrollForward) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Black,
                        1f to Color.Transparent,
                        startY = size.height - fadeHeight,
                        endY = size.height
                    ),
                    topLeft = Offset(0f, size.height - fadeHeight),
                    size = Size(size.width, fadeHeight),
                    blendMode = BlendMode.DstIn
                )
            }
        }

private fun MeasureScope.placeInLines(placeables: List<Placeable>, maxWidth: Int, spacing: Int): MeasureResult {
    val lines = flowLines(placeables.map { it.width }, maxWidth, spacing)
    val lineHeights = lines.map { line -> line.maxOf { placeables[it].height } }
    return layout(maxWidth, lineHeights.sum()) {
        var y = 0
        lines.forEachIndexed { lineIndex, line ->
            var x = 0
            line.forEach { index ->
                val placeable = placeables[index]
                placeable.placeRelative(x, y + (lineHeights[lineIndex] - placeable.height) / 2)
                x += placeable.width + spacing
            }
            y += lineHeights[lineIndex]
        }
    }
}

private enum class ChipSlot { Chips, WidestIndicator, Indicator }

@Composable
private fun ParticipantChip(
    participant: AutocompleteUserDto,
    avatarUrl: (String) -> String,
    onRemove: (AutocompleteUserDto) -> Unit
) {
    val label = participant.label.orEmpty()
    InputChip(
        selected = false,
        onClick = { onRemove(participant) },
        label = {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = chipLabelMaxWidth)
            )
        },
        avatar = { ContactAvatar(participant, avatarUrl, chipAvatarSize) },
        trailingIcon = {
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.ic_close_search),
                contentDescription = stringResource(R.string.nc_remove_participant_named, label),
                modifier = Modifier.size(InputChipDefaults.IconSize)
            )
        }
    )
}

@Composable
private fun moreLabel(hiddenCount: Int): String =
    pluralStringResource(R.plurals.nc_selected_participants_more, hiddenCount, hiddenCount)

@Composable
private fun ToggleChip(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ElevatedSuggestionChip(onClick = onClick, label = { Text(label) }, modifier = modifier)
}

/**
 * Breaks items of the given [widths] into lines no wider than [maxWidth], returning the item indices of each line.
 */
internal fun flowLines(widths: List<Int>, maxWidth: Int, spacing: Int): List<List<Int>> {
    val lines = mutableListOf<MutableList<Int>>()
    var lineWidth = 0
    widths.forEachIndexed { index, width ->
        val line = lines.lastOrNull()
        if (line != null && lineWidth + spacing + width <= maxWidth) {
            line += index
            lineWidth += spacing + width
        } else {
            lines += mutableListOf(index)
            lineWidth = width
        }
    }
    return lines
}

/**
 * How many of the chips fit into [maxLines] lines, leaving room for an indicator of the hidden ones if not all fit.
 */
internal fun visibleChipCount(
    chipWidths: List<Int>,
    indicatorWidth: Int,
    maxWidth: Int,
    spacing: Int,
    maxLines: Int
): Int {
    if (flowLines(chipWidths, maxWidth, spacing).size <= maxLines) {
        return chipWidths.size
    }
    return (chipWidths.size - 1 downTo 0).first { count ->
        flowLines(chipWidths.take(count) + indicatorWidth, maxWidth, spacing).size <= maxLines
    }
}

/**
 * Bottom bar confirming the selection. It stays above the soft keyboard.
 */
@Composable
fun ConfirmSelectionBar(selectedCount: Int, enabled: Boolean, onConfirm: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            Button(onClick = onConfirm, enabled = enabled) {
                Text(
                    text = if (selectedCount == 0) {
                        stringResource(R.string.nc_contacts_done)
                    } else {
                        pluralStringResource(R.plurals.nc_add_participants_count, selectedCount, selectedCount)
                    }
                )
            }
        }
    }
}

@Preview(name = "Light Mode")
@Preview(name = "Dark Mode", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "RTL / Arabic", locale = "ar")
@Composable
private fun ParticipantPickerPreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ParticipantSearchField(initialQuery = "Ali", onQueryChange = {}, modifier = Modifier.padding(16.dp))
                SelectedParticipantsChips(
                    participants = listOf("Alice Anderson", "Bob", "Carol Christensen", "Dave", "Eve", "Frank")
                        .map { AutocompleteUserDto(it.lowercase(), it, "users") } +
                        AutocompleteUserDto("admin", "Administrators", "groups") +
                        AutocompleteUserDto("leon@example.com", "leon@example.com", "emails"),
                    avatarUrl = { "" },
                    onRemove = {}
                )
                ConfirmSelectionBar(selectedCount = 3, enabled = true, onConfirm = {})
            }
        }
    }
}
