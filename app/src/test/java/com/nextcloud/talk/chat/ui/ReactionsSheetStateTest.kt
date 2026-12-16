/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.chat.ui

import com.nextcloud.talk.chat.data.model.ChatMessage
import com.nextcloud.talk.models.json.reactions.ReactionVoterDto.ReactionActorType
import com.nextcloud.talk.repositories.reactions.ReactionVoter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ReactionsSheetStateTest {

    private val self = ReactionsSheetSelf(actorId = "alice", displayName = "Alice")

    @Test
    fun `tabs list all reactions first and then each emoji in the message's order`() =
        runTest {
            val message = MutableStateFlow(message(linkedMapOf("👍" to 2, "❤️" to 1, "😂" to 0)))
            val states = collect(message) { emptyList() }

            assertEquals(
                listOf(ReactionTab(null, 3), ReactionTab("👍", 2), ReactionTab("❤️", 1)),
                states.last().tabs
            )
        }

    @Test
    fun `voters stay null and loading is not reported failed before the first load answered`() =
        runTest {
            val answer = CompletableDeferred<List<ReactionVoter>>()
            val states = collect(MutableStateFlow(message(linkedMapOf("👍" to 1)))) { answer.await() }

            assertNull(states.last().voters)
            assertFalse(states.last().loadFailed)

            answer.complete(listOf(voter("👍", "bob")))
            runCurrent()

            assertEquals(listOf(voter("👍", "bob")), states.last().voters)
        }

    @Test
    fun `a failed load is reported and a retry loads again`() =
        runTest {
            val retries = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
            var calls = 0
            val states = collect(MutableStateFlow(message(linkedMapOf("👍" to 1))), retries) {
                calls++
                if (calls == 1) throw IOException("offline") else listOf(voter("👍", "bob"))
            }

            assertTrue(states.last().loadFailed)

            retries.emit(Unit)
            runCurrent()

            assertFalse(states.last().loadFailed)
            assertEquals(listOf(voter("👍", "bob")), states.last().voters)
        }

    @Test
    fun `removing an own reaction updates the voters without loading them again`() =
        runTest {
            val message = MutableStateFlow(message(linkedMapOf("👍" to 2), self = listOf("👍")))
            var calls = 0
            val states = collect(message) {
                calls++
                listOf(voter("👍", "alice", timestamp = 1), voter("👍", "bob", timestamp = 2))
            }
            assertEquals(listOf("alice", "bob"), states.last().voters?.map { it.actorId })
            assertTrue(states.last().voters!!.first().isSelf)

            message.value = message(linkedMapOf("👍" to 1), self = emptyList())
            runCurrent()

            assertEquals(1, calls)
            assertEquals(listOf("bob"), states.last().voters?.map { it.actorId })
            assertEquals(listOf(ReactionTab(null, 1), ReactionTab("👍", 1)), states.last().tabs)
        }

    @Test
    fun `a reaction of someone else loads the voters again`() =
        runTest {
            val message = MutableStateFlow(message(linkedMapOf("👍" to 1)))
            var calls = 0
            collect(message) {
                calls++
                emptyList()
            }

            message.value = message(linkedMapOf("👍" to 2))
            runCurrent()

            assertEquals(2, calls)
        }

    @Test
    fun `an own reaction the server does not list yet is shown`() {
        val voters = reconcileVoters(
            fetched = listOf(voter("👍", "bob")),
            counts = ReactionCounts(all = linkedMapOf("👍" to 1, "❤️" to 1), self = setOf("❤️")),
            self = self
        )

        assertEquals(listOf("❤️" to "alice", "👍" to "bob"), voters.map { it.emoji to it.actorId })
        assertEquals("Alice", voters.first().displayName)
    }

    @Test
    fun `own reactions come first, then the most recent ones`() {
        val voters = reconcileVoters(
            fetched = listOf(
                voter("👍", "bob", timestamp = 1),
                voter("❤️", "carol", timestamp = 3),
                voter("👍", "alice", timestamp = 0),
                voter("❤️", "dave", timestamp = 2)
            ),
            counts = ReactionCounts(all = linkedMapOf("👍" to 2, "❤️" to 2), self = setOf("👍")),
            self = self
        )

        assertEquals(listOf("alice", "carol", "dave", "bob"), voters.map { it.actorId })
    }

    @Test
    fun `a failed reload keeps the voters and reports them as possibly outdated`() =
        runTest {
            val message = MutableStateFlow(message(linkedMapOf("👍" to 1)))
            var calls = 0
            val states = collect(message) {
                calls++
                if (calls == 1) listOf(voter("👍", "bob")) else throw IOException("offline")
            }

            message.value = message(linkedMapOf("👍" to 2))
            runCurrent()

            assertEquals(listOf(voter("👍", "bob")), states.last().voters)
            assertTrue(states.last().refreshFailed)
            assertFalse(states.last().loadFailed)
        }

    @Test
    fun `voters sharing an id get distinct keys`() {
        val deleted = voter("👍", "deleted_users").copy(actorType = ReactionActorType.DUMMY)

        val keys = listOf(deleted, deleted, voter("👍", "bob")).withUniqueKeys().map { it.first }

        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `the voters of a tab are those of its emoji`() {
        val state = ReactionsSheetUiState(
            message = ChatMessage(),
            tabs = emptyList(),
            voters = listOf(voter("👍", "bob"), voter("❤️", "carol"))
        )

        assertEquals(2, state.votersFor(ReactionTab(null, 2))?.size)
        assertEquals(listOf("carol"), state.votersFor(ReactionTab("❤️", 1))?.map { it.actorId })
    }

    private fun TestScope.collect(
        message: MutableStateFlow<ChatMessage>,
        retries: MutableSharedFlow<Unit> = MutableSharedFlow(),
        loadVoters: suspend () -> List<ReactionVoter>
    ): List<ReactionsSheetUiState> {
        val states = mutableListOf<ReactionsSheetUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            reactionsSheetState(message, self, retries, loadVoters = loadVoters).collect { states.add(it) }
        }
        runCurrent()
        return states
    }

    private fun message(reactions: LinkedHashMap<String, Int>, self: List<String> = emptyList()) =
        ChatMessage(jsonMessageId = 1, reactions = reactions, reactionsSelf = ArrayList(self))

    private fun voter(emoji: String, actorId: String, timestamp: Long = 0) =
        ReactionVoter(
            emoji = emoji,
            actorType = ReactionActorType.USERS,
            actorId = actorId,
            displayName = actorId.replaceFirstChar { it.uppercase() },
            timestamp = timestamp,
            isSelf = actorId == self.actorId
        )
}
