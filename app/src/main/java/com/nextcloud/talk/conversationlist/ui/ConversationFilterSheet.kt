/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.conversationlist.ui

import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SortByAlpha
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.nextcloud.talk.R
import com.nextcloud.talk.conversationlist.data.ConversationListOrder

/**
 * Bottom sheet content to filter and order the conversation list: filter chips that combine, and, when [listOrder]
 * is not null, the sort order and grouping of the list.
 *
 * @param filterState the active filters by their [ConversationFilter] keys
 * @param showArchived whether the server can archive conversations, which offers the "Archived" filter
 * @param onFilterChange called with a [ConversationFilter] key and whether it is now active
 * @param onListOrderChange called with [ConversationListOrder.SORT_ORDER_KEY] or [ConversationListOrder.GROUP_MODE_KEY]
 * and the chosen value
 */
@Composable
fun ConversationFilterSheetContent(
    filterState: Map<String, Boolean>,
    showArchived: Boolean,
    listOrder: ConversationListOrder?,
    onFilterChange: (String, Boolean) -> Unit,
    onListOrderChange: (String, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = dimensionResource(R.dimen.standard_half_padding))
    ) {
        FilterChips(filterState, showArchived, onFilterChange)
        listOrder?.let { OrderOptions(it, onListOrderChange) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterChips(
    filterState: Map<String, Boolean>,
    showArchived: Boolean,
    onFilterChange: (String, Boolean) -> Unit
) {
    val padding = dimensionResource(R.dimen.standard_dialog_padding)
    SheetHeading(stringResource(R.string.nc_filter))
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = padding),
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.standard_half_padding))
    ) {
        val filters = listOfNotNull(
            ConversationFilter.UNREAD to R.string.unread,
            ConversationFilter.MENTION to R.string.mentioned,
            ConversationFilter.EVENT to R.string.meetings,
            (ConversationFilter.ARCHIVE to R.string.archived).takeIf { showArchived }
        )
        filters.forEach { (key, label) ->
            val selected = filterState[key] == true
            FilterChip(
                selected = selected,
                onClick = { onFilterChange(key, !selected) },
                label = { Text(stringResource(label)) },
                leadingIcon = if (selected) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize)
                        )
                    }
                } else {
                    null
                }
            )
        }
    }
}

@Composable
private fun OrderOptions(order: ConversationListOrder, onListOrderChange: (String, String) -> Unit) {
    val padding = dimensionResource(R.dimen.standard_dialog_padding)
    HorizontalDivider(modifier = Modifier.padding(top = dimensionResource(R.dimen.standard_half_padding)))
    SheetHeading(stringResource(R.string.sort_conversations))
    Column(modifier = Modifier.selectableGroup()) {
        OrderOption(Icons.Outlined.Schedule, R.string.sort_by_activity, !order.isAlphabetical()) {
            onListOrderChange(ConversationListOrder.SORT_ORDER_KEY, ConversationListOrder.SORT_ACTIVITY)
        }
        OrderOption(Icons.Outlined.SortByAlpha, R.string.sort_alphabetically, order.isAlphabetical()) {
            onListOrderChange(ConversationListOrder.SORT_ORDER_KEY, ConversationListOrder.SORT_ALPHABETICAL)
        }
    }
    HorizontalDivider(modifier = Modifier.padding(horizontal = padding))
    Column(modifier = Modifier.selectableGroup()) {
        listOf(
            Triple(Icons.AutoMirrored.Outlined.List, R.string.group_none, ConversationListOrder.GROUP_NONE),
            Triple(
                Icons.Outlined.Person,
                R.string.group_private_first,
                ConversationListOrder.GROUP_PRIVATE_FIRST
            ),
            Triple(Icons.Outlined.Groups, R.string.group_group_first, ConversationListOrder.GROUP_GROUP_FIRST)
        ).forEach { (icon, label, groupMode) ->
            OrderOption(icon, label, order.effectiveGroupMode() == groupMode) {
                onListOrderChange(ConversationListOrder.GROUP_MODE_KEY, groupMode)
            }
        }
    }
}

private fun ConversationListOrder.isAlphabetical() = sortOrder == ConversationListOrder.SORT_ALPHABETICAL

private fun ConversationListOrder.effectiveGroupMode() =
    groupMode.takeIf {
        it == ConversationListOrder.GROUP_PRIVATE_FIRST || it == ConversationListOrder.GROUP_GROUP_FIRST
    } ?: ConversationListOrder.GROUP_NONE

@Composable
private fun SheetHeading(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = dimensionResource(R.dimen.standard_dialog_padding),
                vertical = dimensionResource(R.dimen.standard_half_padding)
            ),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun OrderOption(icon: ImageVector, label: Int, selected: Boolean, onClick: () -> Unit) {
    val padding = dimensionResource(R.dimen.standard_dialog_padding)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(dimensionResource(R.dimen.bottom_sheet_item_height))
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = padding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.width(padding))
        Text(
            text = stringResource(label),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (selected) {
            Icon(imageVector = Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Preview(showBackground = true, name = "Light")
@Preview(showBackground = true, name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(showBackground = true, name = "RTL Arabic", locale = "ar")
@Composable
private fun ConversationFilterSheetPreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            ConversationFilterSheetContent(
                filterState = mapOf(ConversationFilter.UNREAD to true),
                showArchived = true,
                listOrder = ConversationListOrder(groupMode = ConversationListOrder.GROUP_PRIVATE_FIRST),
                onFilterChange = { _, _ -> },
                onListOrderChange = { _, _ -> }
            )
        }
    }
}
