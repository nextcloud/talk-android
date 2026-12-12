/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.conversationlist.data

import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.capabilities.SpreedCapabilityDto
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import java.text.Collator

/**
 * The order of the conversation list: the account's `sort-order` and `group-mode` preferences on the server, shared
 * with the web and iOS apps.
 */
data class ConversationListOrder(val sortOrder: String = SORT_ACTIVITY, val groupMode: String = GROUP_NONE) {

    /**
     * Orders favorites first, then one-to-one or group conversations first as [groupMode] says, then alphabetically
     * by display name or by last activity as [sortOrder] says. Unknown values order as [GROUP_NONE] and
     * [SORT_ACTIVITY].
     */
    fun comparator(): Comparator<ConversationModel> {
        val favoritesFirst = compareByDescending<ConversationModel> { it.favorite }
        val grouped = when (groupMode) {
            GROUP_PRIVATE_FIRST -> favoritesFirst.thenBy { !it.isOneToOne() }
            GROUP_GROUP_FIRST -> favoritesFirst.thenBy { it.isOneToOne() }
            else -> favoritesFirst
        }
        return if (sortOrder == SORT_ALPHABETICAL) {
            grouped.thenBy(Collator.getInstance()) { it.displayName }
        } else {
            grouped.thenByDescending { it.lastActivity }
        }
    }

    companion object {
        const val SORT_ACTIVITY = "activity"
        const val SORT_ALPHABETICAL = "alphabetical"
        const val GROUP_NONE = "none"
        const val GROUP_PRIVATE_FIRST = "private-first"
        const val GROUP_GROUP_FIRST = "group-first"

        /** Key of the sort order in the user config of the server. */
        const val SORT_ORDER_KEY = "conversations_sort_order"

        /** Key of the group mode in the user config of the server. */
        const val GROUP_MODE_KEY = "conversations_group_mode"

        private const val CONFIG_CONVERSATIONS = "conversations"
        private const val CAPABILITY_SORT_ORDER = "sort-order"
        private const val CAPABILITY_GROUP_MODE = "group-mode"

        /** The order the capabilities [spreedCapability] announce, or null when the server has no such preference. */
        fun from(spreedCapability: SpreedCapabilityDto?): ConversationListOrder? {
            val config = spreedCapability?.config?.get(CONFIG_CONVERSATIONS)
            return config?.get(CAPABILITY_SORT_ORDER)?.let { sortOrder ->
                ConversationListOrder(sortOrder.toString(), config[CAPABILITY_GROUP_MODE]?.toString() ?: GROUP_NONE)
            }
        }

        /**
         * Sets the preference [key] ([SORT_ORDER_KEY] or [GROUP_MODE_KEY]) to [value] in [spreedCapability], as the
         * next capabilities of the server will announce it.
         */
        fun store(spreedCapability: SpreedCapabilityDto?, key: String, value: String) {
            val capability = if (key == SORT_ORDER_KEY) CAPABILITY_SORT_ORDER else CAPABILITY_GROUP_MODE
            spreedCapability?.config?.get(CONFIG_CONVERSATIONS)?.put(capability, value)
        }

        private fun ConversationModel.isOneToOne(): Boolean =
            type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL ||
                type == ConversationEnums.ConversationType.FORMER_ONE_TO_ONE
    }
}
