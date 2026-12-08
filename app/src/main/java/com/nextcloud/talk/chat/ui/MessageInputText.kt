/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.chat.ui

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import com.nextcloud.talk.models.json.chat.ChatUtils
import com.nextcloud.talk.models.json.mention.MentionDto
import com.nextcloud.talk.ui.chat.MentionChipModel
import java.text.BreakIterator

/**
 * A mention picked from the [suggestion], shown in the input as [text] from [start] until [end] and sent with [id].
 * It is shown as [chip] if there is one.
 */
data class InputMention(
    val start: Int,
    val end: Int,
    val id: String,
    val text: String,
    val chip: MentionChipModel? = null,
    val suggestion: MentionDto? = null
)

/** The "@…" the user is typing at the cursor, from [start] until [end], to look up mentions for. */
data class MentionQuery(val start: Int, val end: Int, val text: String) {
    /** The text after the "@" to search for. */
    val searchTerm: String
        get() = if (text.length > 1) text.substring(1) else ""
}

/**
 * Text of the message input together with the mentions picked for it. A mention is kept while its text is unchanged
 * and dropped as soon as the text inside it is edited, so it is then sent as typed.
 */
class MessageInputText {
    val state = TextFieldState()

    private var pickedMentions by mutableStateOf<List<InputMention>>(emptyList())

    /**
     * The picked mentions whose text is still in place. Undo and redo change the text without moving the mentions, so
     * a mention whose text was moved by them is left out instead of being sent over other text.
     */
    val mentions: List<InputMention>
        get() = pickedMentions.filter { mention ->
            mention.end <= state.text.length && state.text.substring(mention.start, mention.end) == mention.text
        }

    var maxLength by mutableIntStateOf(Int.MAX_VALUE)

    val text: String
        get() = state.text.toString()

    /** Limits the length and keeps the mentions in place for edits of the user. */
    val inputTransformation = InputTransformation {
        limitLength()
        updateMentions()
    }

    /**
     * Replaces the whole text, e.g. with a draft or a message to edit, together with its picked [mentions]. Text beyond
     * [maxLength] is cut off.
     */
    fun setText(text: String, cursor: Int = text.length, mentions: List<InputMention> = emptyList()) {
        val limitedText = if (text.length > maxLength) {
            text.substring(0, text.characterStartAtOrBefore(maxLength))
        } else {
            text
        }
        state.edit {
            replace(0, length, limitedText)
            selection = TextRange(cursor.coerceIn(0, length))
        }
        pickedMentions = mentions.sortedBy { it.start }
    }

    fun clear() = setText("")

    /** Inserts [insertion] in place of the selection, e.g. an emoji from the picker. */
    fun insertAtSelection(insertion: String) {
        state.edit {
            replace(selection.min, selection.max, insertion)
            limitLength()
            updateMentions()
        }
    }

    /** The "@…" at the cursor, unless the cursor is in a mention that was already picked. */
    fun mentionQuery(): MentionQuery? {
        val selection = state.selection
        return MENTION_QUERY_REGEX.findAll(state.text)
            .takeIf { selection.collapsed }
            ?.firstOrNull { selection.start in it.range.first..it.range.last + 1 }
            ?.let { MentionQuery(it.range.first, it.range.last + 1, it.value) }
            ?.takeIf { query -> mentions.none { it.start < query.end && it.end > query.start } }
    }

    /**
     * Puts the mention with [id] and [label] picked from [suggestion] in place of [query], shown as [chip] if there is
     * one. Returns false if it doesn't fit into [maxLength].
     */
    fun insertMention(
        query: MentionQuery,
        id: String,
        label: String,
        chip: MentionChipModel? = null,
        suggestion: MentionDto? = null
    ): Boolean {
        val mentionText = "@$label"
        val isQueryUnchanged =
            state.text.length >= query.end && state.text.substring(query.start, query.end) == query.text
        val fits = state.text.length - query.text.length + mentionText.length + 1 <= maxLength
        if (isQueryUnchanged && fits) {
            state.edit {
                replace(query.start, query.end, "$mentionText ")
                selection = TextRange(query.start + mentionText.length + 1)
                updateMentions()
            }
            val mention =
                InputMention(query.start, query.start + mentionText.length, id, mentionText, chip, suggestion)
            pickedMentions = (mentions + mention).sortedBy { it.start }
        }
        return !isQueryUnchanged || fits
    }

    /**
     * The text to send, with each picked mention written in the mention syntax of the server. The server only finds
     * mentions at the start or after whitespace, so a space is put in front of a mention that directly follows other
     * text, e.g. an emoji. A mention that is directly followed by text is quoted, so the text isn't taken as part of
     * its id.
     */
    fun messageText(): String {
        val builder = StringBuilder(state.text)
        mentions.sortedByDescending { it.start }
            .forEach {
                val separator = if (it.start > 0 && !builder[it.start - 1].isWhitespace()) " " else ""
                val isFollowedByText = it.end < builder.length && !builder[it.end].isWhitespace()
                val syntax = ChatUtils.mentionSyntax(it.id, forceQuotes = isFollowedByText)
                builder.replace(it.start, it.end, separator + syntax)
            }
        return builder.toString()
    }

    /**
     * Cuts inserted text that doesn't fit into [maxLength], or drops the edit if that isn't possible. Edits that don't
     * make the text longer are kept, so text beyond [maxLength] can still be deleted.
     */
    private fun TextFieldBuffer.limitLength() {
        val overflow = length - maxLength
        if (overflow <= 0 || length <= originalText.length) return
        val lastChange = changes.changeCount - 1
        val inserted = if (lastChange >= 0) changes.getRange(lastChange) else TextRange.Zero
        if (inserted.length >= overflow) {
            val cutStart = asCharSequence().characterStartAtOrBefore(inserted.end - overflow)
            delete(maxOf(cutStart, inserted.start), inserted.end)
        } else {
            revertAllChanges()
        }
    }

    /** The start of the user-perceived character at [index], so that a cut there doesn't split e.g. an emoji. */
    private fun CharSequence.characterStartAtOrBefore(index: Int): Int {
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(toString())
        return if (iterator.isBoundary(index)) index else iterator.preceding(index)
    }

    /** Moves the mentions with the text before them and drops those whose text was edited. */
    private fun TextFieldBuffer.updateMentions() {
        if (pickedMentions.isEmpty() || changes.changeCount == 0) return
        pickedMentions = mentions.mapNotNull { mention ->
            var shift = 0
            for (i in 0 until changes.changeCount) {
                val original = changes.getOriginalRange(i)
                val edited = original.min < mention.end &&
                    original.max > mention.start ||
                    original.collapsed &&
                    original.min > mention.start &&
                    original.min < mention.end
                if (edited) return@mapNotNull null
                if (original.max <= mention.start) {
                    shift += changes.getRange(i).length - original.length
                }
            }
            mention.copy(start = mention.start + shift, end = mention.end + shift)
        }
    }

    private companion object {
        val MENTION_QUERY_REGEX = Regex("@+\\S*")
    }
}
