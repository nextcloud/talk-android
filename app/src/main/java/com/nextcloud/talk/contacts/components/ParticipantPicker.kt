/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts.components

import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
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

/**
 * Search input of the participant picker, focused when it is first shown.
 */
@Composable
fun ParticipantSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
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
                IconButton(onClick = { onQueryChange("") }) {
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
 * The selected participants as chips. Clicking a chip removes the participant. The row scrolls to a newly added one.
 */
@Composable
fun SelectedParticipantsRow(
    participants: List<AutocompleteUserDto>,
    avatarUrl: (String) -> String,
    onRemove: (AutocompleteUserDto) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    var previousCount by remember { mutableIntStateOf(participants.size) }
    LaunchedEffect(participants.size) {
        if (participants.size > previousCount) {
            listState.animateScrollToItem(participants.lastIndex)
        }
        previousCount = participants.size
    }

    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(participants, key = { it.key().toString() }) { participant ->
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
                ParticipantSearchField(query = "Ali", onQueryChange = {}, modifier = Modifier.padding(16.dp))
                SelectedParticipantsRow(
                    participants = listOf(
                        AutocompleteUserDto("alice", "Alice Anderson", "users"),
                        AutocompleteUserDto("admin", "Administrators", "groups"),
                        AutocompleteUserDto("leon@example.com", "leon@example.com", "emails")
                    ),
                    avatarUrl = { "" },
                    onRemove = {}
                )
                ConfirmSelectionBar(selectedCount = 3, enabled = true, onConfirm = {})
            }
        }
    }
}
