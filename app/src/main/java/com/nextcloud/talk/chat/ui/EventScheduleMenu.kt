/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.nextcloud.talk.R

/**
 * The schedule of an event conversation, shown over the top start corner of its parent. Without [onDelete] there is no
 * delete action, and without [isArchived] there is no archive action.
 */
@Composable
fun EventScheduleMenu(
    meetingStatus: String,
    isArchived: Boolean?,
    onDelete: (() -> Unit)?,
    onToggleArchived: () -> Unit,
    onDismiss: () -> Unit
) {
    Popup(
        alignment = Alignment.TopStart,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        EventScheduleContent(meetingStatus, isArchived, onDelete, onToggleArchived)
    }
}

@Composable
private fun EventScheduleContent(
    meetingStatus: String,
    isArchived: Boolean?,
    onDelete: (() -> Unit)?,
    onToggleArchived: () -> Unit
) {
    Column(
        modifier = Modifier
            .background(colorResource(R.color.bg_bottom_sheet))
            .padding(16.dp)
    ) {
        Text(
            text = stringResource(R.string.nc_event_schedule),
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(text = meetingStatus, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onDelete != null) {
            MenuAction(
                text = stringResource(R.string.nc_delete_call),
                color = colorResource(android.R.color.holo_red_dark),
                onClick = onDelete
            )
        }
        if (isArchived != null) {
            MenuAction(
                text = stringResource(
                    if (isArchived) R.string.unarchive_conversation else R.string.archive_conversation
                ),
                onClick = onToggleArchived
            )
        }
    }
}

@Composable
private fun MenuAction(text: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 18.sp,
        color = color,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(top = 24.dp)
    )
}

@Preview
@Composable
private fun EventScheduleContentPreview() {
    EventScheduleContent(
        meetingStatus = "Meeting ended",
        isArchived = false,
        onDelete = {},
        onToggleArchived = {}
    )
}
