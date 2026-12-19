/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nextcloud.talk.R
import com.nextcloud.talk.threadsoverview.components.ThreadsIcon

/** The "Recent threads" section of the chat's overflow menu, to be placed inside a DropdownMenu. */
@Composable
fun RecentThreadsMenuSection(
    threads: List<RecentThreadMenuItem>,
    onThreadClick: (Long) -> Unit,
    onShowAll: () -> Unit
) {
    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
    Text(
        text = stringResource(R.string.recent_threads),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
    )
    threads.forEach { thread ->
        DropdownMenuItem(
            text = {
                Column {
                    Text(text = thread.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (thread.subtitle.isNotEmpty()) {
                        Text(
                            text = thread.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            onClick = { onThreadClick(thread.threadId) },
            leadingIcon = { ThreadsIcon(title = thread.title, size = 32.dp) }
        )
    }
    DropdownMenuItem(
        text = { Text(stringResource(R.string.show_all_threads)) },
        onClick = onShowAll
    )
}
