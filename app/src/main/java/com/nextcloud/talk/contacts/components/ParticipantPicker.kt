/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts.components

import android.content.res.Configuration
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.R
import com.nextcloud.talk.contacts.ContactsViewModel.SelectionChange
import com.nextcloud.talk.contacts.key
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import kotlinx.coroutines.flow.first

private val chipAvatarSize = InputChipDefaults.AvatarSize
private val chipLabelMaxWidth = 160.dp
private val chipSpacing = 8.dp
private val fadeLength = 32.dp
private val chipRowPadding = 16.dp
private const val MAX_CHIP_ROWS = 2

/**
 * Search input of the participant picker, focused if [takeInitialFocus] allows it. It keeps the text itself,
 * starting with [initialQuery], so fast typing isn't overtaken by the query coming back through [onQueryChange].
 * Text restored after the app was stopped in the background is passed to [onQueryChange] again.
 */
@Composable
fun ParticipantSearchField(
    initialQuery: String,
    onQueryChange: (String) -> Unit,
    takeInitialFocus: () -> Boolean,
    modifier: Modifier = Modifier
) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initialQuery, TextRange(initialQuery.length)))
    }
    val query = field.text
    val updateField: (TextFieldValue) -> Unit = {
        val changed = it.text != field.text
        field = it
        if (changed) {
            onQueryChange(it.text)
        }
    }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        if (query != initialQuery) {
            onQueryChange(query)
        }
        if (takeInitialFocus()) {
            focusRequester.requestFocus()
        }
    }

    OutlinedTextField(
        value = field,
        onValueChange = updateField,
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
                IconButton(onClick = { updateField(TextFieldValue()) }) {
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
 * The selected participants as chips in up to [MAX_CHIP_ROWS] rows. Chips fill the visible width first; once it is
 * full, they are added to the shortest row, so the rows grow beyond the screen and scroll sideways, faded out at the
 * edges they can be scrolled towards. Clicking a chip removes the participant. Adding one scrolls it into view.
 */
@Composable
fun SelectedParticipantsChips(
    participants: List<AutocompleteUserDto>,
    avatarUrl: (String) -> String,
    onRemove: (AutocompleteUserDto) -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val lastChip = remember { ChipBounds() }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val viewportWidth = constraints.maxWidth
        val density = LocalDensity.current
        val padding = with(density) { chipRowPadding.roundToPx() }
        val margin = with(density) { fadeLength.roundToPx() }
        ScrollToAddedChip(participants.size) {
            snapshotFlow { lastChip.measuredCount }.first { it == participants.size }
            val target = scrollTargetFor(lastChip, scrollState.value, viewportWidth, margin)
            scrollState.animateScrollTo(target.coerceIn(0, scrollState.maxValue))
        }

        Layout(
            content = {
                participants.forEach { participant ->
                    key(participant.key()) {
                        ParticipantChip(participant, avatarUrl, onRemove)
                    }
                }
            },
            modifier = Modifier
                .fadingEdges(scrollState)
                .horizontalScroll(scrollState)
                .padding(horizontal = chipRowPadding)
        ) { measurables, _ ->
            val placeables = measurables.map { it.measure(Constraints()) }
            val placements = placeChips(
                widths = placeables.map { it.width },
                availableWidth = viewportWidth - 2 * padding,
                spacing = chipSpacing.roundToPx(),
                maxRows = MAX_CHIP_ROWS
            )
            val rowCount = placements.maxOfOrNull { it.row + 1 } ?: 0
            val rowHeights = (0 until rowCount).map { row ->
                placements.indices.filter { placements[it].row == row }.maxOf { placeables[it].height }
            }
            val rowTops = rowHeights.runningFold(0) { top, height -> top + height }
            placements.lastOrNull()?.let {
                lastChip.start = padding + it.x
                lastChip.end = padding + it.x + placeables.last().width
            }
            lastChip.measuredCount = placements.size
            val width = placements.indices.maxOfOrNull { placements[it].x + placeables[it].width } ?: 0
            layout(width, rowTops.last()) {
                placeables.forEachIndexed { index, placeable ->
                    val placement = placements[index]
                    val top = rowTops[placement.row] + (rowHeights[placement.row] - placeable.height) / 2
                    placeable.placeRelative(placement.x, top)
                }
            }
        }
    }
}

/**
 * Where the last chip was placed, measured from the start of the scrolling content, and how many chips were measured
 * with it.
 */
private class ChipBounds {
    var start = 0
    var end = 0
    var measuredCount by mutableIntStateOf(0)
}

/**
 * The scroll position that shows [chip] with [margin] room on both sides, moving as little as possible.
 */
private fun scrollTargetFor(chip: ChipBounds, scroll: Int, viewportWidth: Int, margin: Int): Int =
    when {
        chip.start - margin < scroll -> chip.start - margin
        chip.end + margin > scroll + viewportWidth -> chip.end + margin - viewportWidth
        else -> scroll
    }

/**
 * Runs [scrollToChip] once a chip is added to [count].
 */
@Composable
private fun ScrollToAddedChip(count: Int, scrollToChip: suspend () -> Unit) {
    var previousCount by remember { mutableIntStateOf(count) }
    LaunchedEffect(count) {
        if (count > previousCount) {
            scrollToChip()
        }
        previousCount = count
    }
}

internal data class ChipPlacement(val row: Int, val x: Int)

/**
 * Places chips of the given [widths] in up to [maxRows] rows: each goes to the first row it still fits into within
 * [availableWidth], otherwise into a new row, and once there are [maxRows] rows into the shortest one.
 */
internal fun placeChips(widths: List<Int>, availableWidth: Int, spacing: Int, maxRows: Int): List<ChipPlacement> {
    val rowWidths = mutableListOf<Int>()
    return widths.map { width ->
        var row = rowWidths.indexOfFirst { it + spacing + width <= availableWidth }
        if (row < 0) {
            if (rowWidths.size < maxRows) {
                rowWidths += -spacing
                row = rowWidths.lastIndex
            } else {
                row = rowWidths.indices.minBy { rowWidths[it] }
            }
        }
        val x = rowWidths[row] + spacing
        rowWidths[row] = x + width
        ChipPlacement(row, x)
    }
}

/**
 * Fades out the content at the start and end edges it can be scrolled towards.
 */
private fun Modifier.fadingEdges(scrollState: ScrollableState): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            val fadeWidth = fadeLength.toPx().coerceAtMost(size.width / 2)
            val isRtl = layoutDirection == LayoutDirection.Rtl
            val fadeLeft = if (isRtl) scrollState.canScrollForward else scrollState.canScrollBackward
            val fadeRight = if (isRtl) scrollState.canScrollBackward else scrollState.canScrollForward
            if (fadeLeft) {
                drawRect(
                    brush = Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, endX = fadeWidth),
                    size = Size(fadeWidth, size.height),
                    blendMode = BlendMode.DstIn
                )
            }
            if (fadeRight) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Black,
                        1f to Color.Transparent,
                        startX = size.width - fadeWidth,
                        endX = size.width
                    ),
                    topLeft = Offset(size.width - fadeWidth, 0f),
                    size = Size(fadeWidth, size.height),
                    blendMode = BlendMode.DstIn
                )
            }
        }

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

/**
 * Bottom bar confirming the selection. It stays above the soft keyboard.
 */
@Composable
fun ConfirmSelectionBar(change: SelectionChange, enabled: Boolean, onConfirm: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            ConfirmSelectionButton(change, enabled, onConfirm)
        }
    }
}

/**
 * Confirms the selection, naming how many participants were added. Once participants were removed, it just saves.
 */
@Composable
fun ConfirmSelectionButton(
    change: SelectionChange,
    enabled: Boolean,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(onClick = onConfirm, enabled = enabled, modifier = modifier) {
        Text(
            text = when {
                change.removed > 0 -> stringResource(R.string.save)
                change.added == 0 -> stringResource(R.string.nc_contacts_done)
                else -> pluralStringResource(R.plurals.nc_add_participants_count, change.added, change.added)
            }
        )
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
                ParticipantSearchField(
                    initialQuery = "Ali",
                    onQueryChange = {},
                    takeInitialFocus = { false },
                    modifier = Modifier.padding(16.dp)
                )
                SelectedParticipantsChips(
                    participants = listOf("Alice Anderson", "Bob", "Carol Christensen", "Dave", "Eve", "Frank")
                        .map { AutocompleteUserDto(it.lowercase(), it, "users") } +
                        AutocompleteUserDto("admin", "Administrators", "groups") +
                        AutocompleteUserDto("leon@example.com", "leon@example.com", "emails"),
                    avatarUrl = { "" },
                    onRemove = {}
                )
                ConfirmSelectionBar(change = SelectionChange(added = 3, removed = 0), enabled = true, onConfirm = {})
            }
        }
    }
}
