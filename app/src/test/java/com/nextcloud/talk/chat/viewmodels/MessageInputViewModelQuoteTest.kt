/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.viewmodels

import com.nextcloud.talk.models.MessageDraft
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageInputViewModelQuoteTest {

    @Test
    fun `the quote of a draft is added to the text typed so far`() {
        val viewModel = MessageInputViewModel()
        viewModel.updateMessageText("hi")

        viewModel.quoteFromDraft(
            MessageDraft(
                messageText = "older draft",
                quotedJsonId = 7,
                quotedDisplayName = "Alice",
                quotedMessageText = "Who wants to trade lunch?",
                quotedConversationToken = "source",
                quotedConversationName = "Class"
            )
        )

        val draft = viewModel.toDraft()
        assertEquals("hi", draft.messageText)
        assertEquals(7, draft.quotedJsonId)
        assertEquals("Alice", draft.quotedDisplayName)
        assertEquals("Who wants to trade lunch?", draft.quotedMessageText)
        assertEquals("source", draft.quotedConversationToken)
        assertEquals("Class", draft.quotedConversationName)
    }
}
