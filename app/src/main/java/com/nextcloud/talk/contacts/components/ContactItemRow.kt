/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Sowjanya Kota <sowjanya.kch@gmail.com>
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import coil.compose.AsyncImage
import com.nextcloud.talk.R
import com.nextcloud.talk.chat.ui.PlaceholderAvatar
import com.nextcloud.talk.contacts.loadImage
import com.nextcloud.talk.conversationcreation.ParticipantSource
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

private val contactAvatarSize = 40.dp

/**
 * A search result. With [isSelected] set the row toggles a checkbox, otherwise it reacts to a plain click.
 */
@Composable
fun ContactItemRow(
    contact: AutocompleteUserDto,
    avatarUrl: (String) -> String,
    isSelected: Boolean?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clickModifier = if (isSelected == null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier.toggleable(value = isSelected, role = Role.Checkbox, onValueChange = { onClick() })
    }
    ListItem(
        modifier = modifier.then(clickModifier),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { ContactAvatar(contact, avatarUrl, contactAvatarSize) },
        headlineContent = {
            Text(text = contact.label.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = contactDetails(contact)?.let { details ->
            { Text(text = details, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        trailingContent = isSelected?.let { checked ->
            { Checkbox(checked = checked, onCheckedChange = null) }
        }
    )
}

/**
 * The detail telling apart contacts of the same name, such as their email address, if it adds to the label.
 */
internal fun contactDetails(contact: AutocompleteUserDto): String? =
    contact.shareWithDisplayNameUnique
        ?.takeIf { it.isNotBlank() && it != contact.id && contact.label?.contains(it) != true }

@Composable
fun ContactAvatar(contact: AutocompleteUserDto, avatarUrl: (String) -> String, size: Dp) {
    val avatarModifier = Modifier.size(size)
    when (contact.source) {
        ParticipantSource.GROUPS -> PlaceholderAvatar(R.drawable.ic_avatar_group_small, avatarModifier)
        ParticipantSource.CIRCLES -> PlaceholderAvatar(R.drawable.ic_avatar_team_small, avatarModifier)
        ParticipantSource.EMAILS -> PlaceholderAvatar(R.drawable.ic_avatar_mail, avatarModifier)
        else -> {
            val context = LocalContext.current
            AsyncImage(
                model = loadImage(contact.id?.let(avatarUrl), context, R.drawable.account_circle_96dp),
                contentDescription = stringResource(R.string.user_avatar),
                modifier = avatarModifier
            )
        }
    }
}

@Preview(name = "Light Mode")
@Preview(name = "Dark Mode", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "RTL / Arabic", locale = "ar")
@Composable
private fun ContactItemRowPreview() {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface {
            Column {
                ContactItemRow(
                    contact = AutocompleteUserDto("alice", "Alice", "users", "alice@example.com"),
                    avatarUrl = { "" },
                    isSelected = true,
                    onClick = {}
                )
                ContactItemRow(
                    contact = AutocompleteUserDto("admin", "Administrators", "groups"),
                    avatarUrl = { "" },
                    isSelected = false,
                    onClick = {}
                )
                ContactItemRow(
                    contact = AutocompleteUserDto("bob", "Bob", "users"),
                    avatarUrl = { "" },
                    isSelected = null,
                    onClick = {}
                )
            }
        }
    }
}
