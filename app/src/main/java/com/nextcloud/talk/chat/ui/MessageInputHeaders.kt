/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.nextcloud.talk.R

@Composable
internal fun EditHeader(editedMessageText: String, onCancelEdit: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(R.drawable.ic_edit_24),
            contentDescription = stringResource(R.string.nc_edit_icon),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(iconPadding)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.nc_edit_message_text),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = editedMessageText,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        InputIconButton(
            iconRes = R.drawable.ic_clear_24,
            contentDescription = stringResource(R.string.nc_clear_edit_button),
            tint = MaterialTheme.colorScheme.primary,
            onClick = onCancelEdit
        )
    }
}

@Composable
internal fun ThreadHeader(threadTitle: TextFieldState, onCancelThread: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextField(
            state = threadTitle,
            label = { Text(stringResource(R.string.thread_title)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent
            ),
            modifier = Modifier
                .weight(1f)
                .padding(start = halfMargin)
        )
        InputIconButton(
            iconRes = R.drawable.ic_clear_24,
            contentDescription = stringResource(R.string.thread_cancel),
            tint = MaterialTheme.colorScheme.primary,
            onClick = onCancelThread
        )
    }
}

@Composable
internal fun QuotedMessage(quoted: QuotedMessageUi, imageAuthorization: String?, onCancelReply: () -> Unit) {
    val lineColor = MaterialTheme.colorScheme.primary
    val backgroundColor = colorResource(R.color.reply_background)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = quoteMargin, top = quoteMargin, end = quoteMargin, bottom = halfMargin)
            .drawBehind { drawQuoteBackground(lineColor, backgroundColor) }
            .padding(start = 12.dp, top = 4.dp, end = 4.dp, bottom = 4.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = quoted.author,
                color = colorResource(R.color.no_emphasis_text),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(QUOTE_AUTHOR_ALPHA)
            )
            quoted.imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
                val context = LocalContext.current
                val request = remember(url, imageAuthorization) {
                    ImageRequest.Builder(context)
                        .data(url)
                        .apply { imageAuthorization?.let { addHeader("Authorization", it) } }
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .heightIn(max = quoteImageMaxHeight)
                )
            }
            quoted.text?.let {
                Text(
                    text = it,
                    color = colorResource(R.color.high_emphasis_text),
                    fontSize = 14.sp,
                    lineHeight = 14.sp * LINE_SPACING,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
        IconButton(onClick = onCancelReply, modifier = Modifier.size(minClickableArea)) {
            Icon(
                painter = painterResource(R.drawable.ic_cancel_black_24dp),
                contentDescription = stringResource(R.string.nc_message_quote_cancel_reply),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

private fun DrawScope.drawQuoteBackground(lineColor: Color, background: Color) {
    val barWidth = quoteBarWidth.toPx()
    val radius = CornerRadius(quoteCornerRadius.toPx())
    drawPath(
        Path().apply {
            addRoundRect(
                RoundRect(
                    left = 0f,
                    top = 0f,
                    right = barWidth,
                    bottom = size.height,
                    topLeftCornerRadius = radius,
                    bottomLeftCornerRadius = radius
                )
            )
        },
        lineColor
    )
    drawPath(
        Path().apply {
            addRoundRect(
                RoundRect(
                    left = barWidth,
                    top = 0f,
                    right = size.width,
                    bottom = size.height,
                    topRightCornerRadius = radius,
                    bottomRightCornerRadius = radius
                )
            )
        },
        background
    )
}

private val iconPadding = 12.dp
private val quoteBarWidth = 4.dp
private val quoteCornerRadius = 8.dp
private val quoteImageMaxHeight = 96.dp
private val quoteMargin = 10.dp
private const val QUOTE_AUTHOR_ALPHA = 0.6f
