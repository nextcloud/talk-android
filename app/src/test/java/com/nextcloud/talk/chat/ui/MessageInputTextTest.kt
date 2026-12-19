/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.chat.ui

import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.delete
import androidx.compose.ui.text.TextRange
import com.nextcloud.talk.models.json.chat.ChatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("TooManyFunctions")
class MessageInputTextTest {

    private val input = MessageInputText()

    /** Edits the text like the user does in the text field, which applies the input transformation. */
    private fun type(edit: TextFieldBuffer.() -> Unit) {
        input.state.edit {
            edit()
            with(input.inputTransformation) { transformInput() }
        }
    }

    private fun typeAtCursor(text: String) = type { replace(selection.min, selection.max, text) }

    private fun pickMention(id: String, label: String) {
        input.insertMention(input.mentionQuery()!!, id, label)
    }

    @Test
    fun queryIsTheWordAfterTheAtAtTheCursor() {
        input.setText("hello @ad")

        val query = input.mentionQuery()!!

        assertEquals(MentionQuery(6, 9, "@ad"), query)
        assertEquals("ad", query.searchTerm)
    }

    @Test
    fun noQueryWithoutAt() {
        input.setText("hello ad")

        assertNull(input.mentionQuery())
    }

    @Test
    fun pickedMentionIsSentInMentionSyntax() {
        input.setText("hi @ad")

        pickMention("admin", "Administrator")

        assertEquals("hi @Administrator ", input.text)
        assertEquals("hi ${ChatUtils.mentionSyntax("admin")} ", input.messageText())
        assertEquals(TextRange(input.text.length), input.state.selection)
    }

    @Test
    fun noQueryInsidePickedMention() {
        input.setText("@ad")
        pickMention("admin", "Administrator")

        input.state.edit { selection = TextRange(3) }

        assertNull(input.mentionQuery())
    }

    @Test
    fun mentionMovesWithTextTypedBeforeIt() {
        input.setText("@ad")
        pickMention("admin", "Administrator")

        type {
            selection = TextRange(0)
            replace(0, 0, "hey ")
        }

        assertEquals(listOf(InputMention(4, 18, "admin", "@Administrator")), input.mentions)
        assertEquals("hey ${ChatUtils.mentionSyntax("admin")} ", input.messageText())
    }

    @Test
    fun mentionStaysForTextTypedAfterIt() {
        input.setText("@ad")
        pickMention("admin", "Administrator")

        typeAtCursor("there")

        assertEquals(listOf(InputMention(0, 14, "admin", "@Administrator")), input.mentions)
    }

    @Test
    fun editedMentionIsDroppedAndSentAsTyped() {
        input.setText("@ad")
        pickMention("admin", "Administrator")

        type { delete(13, 14) }

        assertTrue(input.mentions.isEmpty())
        assertEquals("@Administrato ", input.messageText())
    }

    @Test
    fun textIsReplacedWithoutMentions() {
        input.setText("@ad")
        pickMention("admin", "Administrator")

        input.setText("draft")

        assertTrue(input.mentions.isEmpty())
        assertEquals("draft", input.messageText())
    }

    @Test
    fun insertionIsCutAtMaxLength() {
        input.maxLength = 5
        input.setText("abc")

        typeAtCursor("defg")

        assertEquals("abcde", input.text)
    }

    @Test
    fun mentionDirectlyAfterEmojiIsSentWithSpaceBefore() {
        input.setText("\uD83D\uDE00@ad")

        pickMention("admin", "Administrator")

        assertEquals("\uD83D\uDE00 ${ChatUtils.mentionSyntax("admin")} ", input.messageText())
    }

    @Test
    fun mentionDirectlyFollowedByTextIsQuoted() {
        input.setText("@ad")
        pickMention("admin", "Administrator")

        type { delete(length - 1, length) }
        typeAtCursor("'s")

        assertEquals("@\"admin\"'s", input.messageText())
    }

    @Test
    fun mentionMovedWithoutBeingUpdatedIsDropped() {
        input.setText("hey @ad")
        pickMention("admin", "Administrator")

        // like undo, which changes the text without the input transformation
        input.state.edit { delete(0, 4) }

        assertTrue(input.mentions.isEmpty())
        assertEquals("@Administrator ", input.messageText())
    }

    @Test
    fun setTextIsCutAtMaxLength() {
        input.maxLength = 5

        input.setText("abcdefg")

        assertEquals("abcde", input.text)
    }

    @Test
    fun textBeyondMaxLengthCanBeDeleted() {
        input.setText("abcdefg")
        input.maxLength = 5

        type { delete(length - 1, length) }

        assertEquals("abcdef", input.text)
    }

    @Test
    fun textBeyondMaxLengthCannotGrow() {
        input.setText("abcdefg")
        input.maxLength = 5

        typeAtCursor("h")

        assertEquals("abcdefg", input.text)
    }

    @Test
    fun emojiIsNotSplitAtMaxLength() {
        input.maxLength = 4
        input.setText("abc")

        typeAtCursor("\uD83D\uDE00")

        assertEquals("abc", input.text)
    }

    @Test
    fun setTextDoesNotSplitEmojiAtMaxLength() {
        input.maxLength = 4

        input.setText("abc\uD83D\uDE00")

        assertEquals("abc", input.text)
    }

    @Test
    fun mentionThatDoesNotFitIsNotPicked() {
        input.maxLength = 10
        input.setText("@ad")

        val picked = input.insertMention(input.mentionQuery()!!, "admin", "Administrator")

        assertFalse(picked)
        assertEquals("@ad", input.text)
        assertTrue(input.mentions.isEmpty())
    }

    @Test
    fun mentionsGivenWithTextAreSentInMentionSyntax() {
        input.setText("hi @Administrator ", mentions = listOf(InputMention(3, 17, "admin", "@Administrator")))

        assertEquals("hi ${ChatUtils.mentionSyntax("admin")} ", input.messageText())
    }

    @Test
    fun mentionsGivenWithTextThatDoesNotMatchAreDropped() {
        input.setText("hi @Admin ", mentions = listOf(InputMention(3, 17, "admin", "@Administrator")))

        assertTrue(input.mentions.isEmpty())
        assertEquals("hi @Admin ", input.messageText())
    }
}
