/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.conversationlist.ui

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextcloud.talk.R

/**
 * Top-level wrapper rendered by the empty_state_compose_view ComposeView.
 * Shows either the no-archived view, the no-meetings view, the generic empty view, or nothing.
 */
@Composable
fun ConversationsEmptyStateView(
    isListEmpty: Boolean,
    showNoArchivedView: Boolean,
    showLogo: Boolean,
    onCreateNewConversation: () -> Unit,
    showNoMeetingsView: Boolean = false
) {
    when {
        showNoArchivedView && isListEmpty -> NoArchivedConversationsView()
        showNoMeetingsView && isListEmpty -> NoMeetingsView()
        isListEmpty -> EmptyConversationsView(showLogo = showLogo, onCreateNewConversation = onCreateNewConversation)
    }
}

@Composable
fun EmptyConversationsView(showLogo: Boolean, onCreateNewConversation: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCreateNewConversation() }
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (showLogo) {
            Image(
                painter = painterResource(R.drawable.ic_logo),
                contentDescription = stringResource(R.string.nc_app_product_name),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp),
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(colorResource(R.color.grey_600), BlendMode.SrcIn)
            )
        }

        Text(
            text = stringResource(R.string.nc_conversations_empty),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 8.dp),
            color = colorResource(R.color.conversation_item_header),
            fontSize = 22.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            text = stringResource(R.string.nc_conversations_empty_details),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            color = colorResource(R.color.textColorMaxContrast),
            fontSize = 16.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun NoArchivedConversationsView() {
    NoFilteredConversationsView(R.drawable.outline_archive_24, R.string.no_conversations_archived)
}

/** Shown when the "Meetings" filter finds no conversation. */
@Composable
fun NoMeetingsView() {
    NoFilteredConversationsView(R.drawable.ic_event_24px, R.string.no_meetings)
}

/** Shown when a filter finds no conversation: the [iconRes] of the filter above the [textRes] explaining it. */
@Composable
private fun NoFilteredConversationsView(@DrawableRes iconRes: Int, @StringRes textRes: Int) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = stringResource(R.string.nc_app_product_name),
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(colorResource(R.color.grey_600), BlendMode.SrcIn)
        )

        Text(
            text = stringResource(textRes),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 8.dp),
            color = colorResource(R.color.high_emphasis_text),
            fontSize = 22.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SearchNoResultsView() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.ic_search_24px),
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(colorResource(R.color.grey_600), BlendMode.SrcIn)
        )

        Text(
            text = stringResource(R.string.nc_no_search_results_headline),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 8.dp),
            color = colorResource(R.color.conversation_item_header),
            fontSize = 22.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            text = stringResource(R.string.nc_no_search_results_text),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            color = colorResource(R.color.textColorMaxContrast),
            fontSize = 16.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Preview(name = "No search results · Light")
@Preview(name = "No search results · Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SearchNoResultsPreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            SearchNoResultsView()
        }
    }
}

@Preview(name = "No search results · RTL / Arabic", locale = "ar")
@Composable
private fun SearchNoResultsRtlPreview() {
    MaterialTheme(colorScheme = lightColorScheme()) {
        Surface {
            SearchNoResultsView()
        }
    }
}

@Preview(name = "Empty – with logo · Light")
@Preview(name = "Empty – with logo · Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EmptyConversationsWithLogoPreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            EmptyConversationsView(showLogo = true, onCreateNewConversation = {})
        }
    }
}

@Preview(name = "Empty – with logo · RTL / Arabic", locale = "ar")
@Composable
private fun EmptyConversationsWithLogoRtlPreview() {
    MaterialTheme(colorScheme = lightColorScheme()) {
        Surface {
            EmptyConversationsView(showLogo = true, onCreateNewConversation = {})
        }
    }
}

@Preview(name = "Empty – no logo · Light")
@Preview(name = "Empty – no logo · Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EmptyConversationsNoLogoPreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            EmptyConversationsView(showLogo = false, onCreateNewConversation = {})
        }
    }
}

@Preview(name = "Empty – no logo · RTL / Arabic", locale = "ar")
@Composable
private fun EmptyConversationsNoLogoRtlPreview() {
    MaterialTheme(colorScheme = lightColorScheme()) {
        Surface {
            EmptyConversationsView(showLogo = false, onCreateNewConversation = {})
        }
    }
}

@Preview(name = "No archived conversations · Light")
@Preview(name = "No archived conversations · Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoArchivedConversationsPreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            NoArchivedConversationsView()
        }
    }
}

@Preview(name = "No meetings · Light")
@Preview(name = "No meetings · Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoMeetingsPreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            NoMeetingsView()
        }
    }
}

@Preview(name = "No archived conversations · RTL / Arabic", locale = "ar")
@Composable
private fun NoArchivedConversationsRtlPreview() {
    MaterialTheme(colorScheme = lightColorScheme()) {
        Surface {
            NoArchivedConversationsView()
        }
    }
}
