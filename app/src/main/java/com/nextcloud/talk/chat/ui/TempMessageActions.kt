/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nextcloud.talk.R

/** Entries of the context menu of a message that is not sent yet, or failed to be sent. */
@Suppress("LongParameterList")
@Composable
internal fun tempMessageMenuEntries(
    showResend: Boolean,
    showEdit: Boolean,
    showDelete: Boolean,
    onResend: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit
): List<MessageMenuEntry> =
    buildList {
        if (showResend) {
            add(
                MessageMenuEntry(
                    "resend",
                    R.drawable.ic_send_24px,
                    stringResource(R.string.resend_message),
                    onClick = onResend
                )
            )
        }
        add(
            MessageMenuEntry(
                "copy",
                R.drawable.ic_content_copy,
                stringResource(R.string.nc_copy_message),
                onClick = onCopy
            )
        )
        if (showEdit) {
            add(
                MessageMenuEntry(
                    "edit",
                    R.drawable.ic_edit_24,
                    stringResource(R.string.nc_edit_message),
                    onClick = onEdit
                )
            )
        }
        if (showDelete) {
            add(
                MessageMenuEntry(
                    key = "delete",
                    iconRes = R.drawable.ic_delete,
                    text = stringResource(R.string.nc_delete_message),
                    isDestructive = true,
                    onClick = onDelete
                )
            )
        }
    }
