/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.R
import com.nextcloud.talk.contacts.key
import com.nextcloud.talk.contacts.sortedByLabel
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto

private val sheetAvatarSize = 40.dp

/**
 * All selected participants by name, each with a button removing it. The sheet closes once none is left.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectedParticipantsSheet(
    participants: List<AutocompleteUserDto>,
    avatarUrl: (String) -> String,
    onRemove: (AutocompleteUserDto) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    LaunchedEffect(participants.isEmpty()) {
        if (participants.isEmpty()) {
            onDismiss()
        }
    }
    val sorted = remember(participants) { participants.sortedByLabel() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = pluralStringResource(R.plurals.nc_selected_participants_title, sorted.size, sorted.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClearAll) {
                Text(stringResource(R.string.nc_clear_selection))
            }
        }
        LazyColumn {
            items(sorted, key = { it.key().toString() }) { participant ->
                SelectedParticipantRow(participant, avatarUrl, onRemove)
            }
        }
    }
}

@Composable
private fun SelectedParticipantRow(
    participant: AutocompleteUserDto,
    avatarUrl: (String) -> String,
    onRemove: (AutocompleteUserDto) -> Unit
) {
    val label = participant.label.orEmpty()
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { ContactAvatar(participant, avatarUrl, sheetAvatarSize) },
        headlineContent = { Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = contactDetails(participant)?.let { details ->
            { Text(text = details, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        trailingContent = {
            IconButton(onClick = { onRemove(participant) }) {
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_close_search),
                    contentDescription = stringResource(R.string.nc_remove_participant_named, label)
                )
            }
        }
    )
}
