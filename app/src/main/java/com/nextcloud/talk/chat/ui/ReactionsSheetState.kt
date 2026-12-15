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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.transformLatest

/**
 * A tab of the reactions sheet: everyone who reacted with [emoji], or everyone at all if [emoji] is null.
 */
data class ReactionTab(val emoji: String?, val count: Int)

/**
 * What the reactions sheet of [message] shows. The tabs follow the message's local reactions right away,
 * [voters] are null until they were loaded once, and [loadFailed] tells that no load succeeded yet.
 * [refreshFailed] tells that the last reload failed, so [voters] may be outdated.
 */
data class ReactionsSheetUiState(
    val message: ChatMessage,
    val tabs: List<ReactionTab>,
    val voters: List<ReactionVoter>?,
    val loadFailed: Boolean = false,
    val refreshFailed: Boolean = false
) {
    val isEmpty: Boolean
        get() = tabs.all { it.count == 0 }

    fun votersFor(tab: ReactionTab): List<ReactionVoter>? =
        if (tab.emoji == null) voters else voters?.filter { it.emoji == tab.emoji }
}

/**
 * The account looking at the sheet, whose reactions it can remove.
 */
data class ReactionsSheetSelf(val actorId: String?, val displayName: String?)

/**
 * The state of the reactions sheet for the message emitted by [message], which is expected to emit again on
 * every local change of it.
 *
 * The own reactions are taken from the message, which already reflects an add or removal before the server
 * confirms it, so [loadVoters] is only called again when the reactions of others changed or on [retries].
 * A failed load is passed to [onLoadFailed].
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun reactionsSheetState(
    message: Flow<ChatMessage>,
    self: ReactionsSheetSelf,
    retries: Flow<Unit>,
    onLoadFailed: (Exception) -> Unit = {},
    loadVoters: suspend () -> List<ReactionVoter>
): Flow<ReactionsSheetUiState> {
    val messages = message
        .map { it to ReactionCounts.of(it) }
        .distinctUntilChangedBy { it.second }

    val othersChanged = messages.map { it.second.others }.distinctUntilChanged()
    val attempts = retries.scan(0) { attempt, _ -> attempt + 1 }

    val loads = flow {
        var latest: List<ReactionVoter>? = null
        val requests = combine(othersChanged, attempts) { _, _ -> }
        emitAll(
            requests.transformLatest {
                emit(VoterLoad(latest, failed = false))
                val loaded = loadOrNull(loadVoters, onLoadFailed)
                if (loaded != null) latest = loaded
                emit(VoterLoad(latest, failed = loaded == null))
            }
        )
    }

    return combine(messages, loads) { (chatMessage, counts), load ->
        ReactionsSheetUiState(
            message = chatMessage,
            tabs = listOf(ReactionTab(null, counts.all.values.sum())) +
                counts.all.map { (emoji, count) -> ReactionTab(emoji, count) },
            voters = load.voters?.let { reconcileVoters(it, counts, self) },
            loadFailed = load.failed && load.voters == null,
            refreshFailed = load.failed && load.voters != null
        )
    }
}

@Suppress("TooGenericExceptionCaught")
private suspend fun loadOrNull(
    loadVoters: suspend () -> List<ReactionVoter>,
    onLoadFailed: (Exception) -> Unit
): List<ReactionVoter>? =
    try {
        loadVoters()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onLoadFailed(e)
        null
    }

/**
 * The [fetched] voters with the own reactions replaced by the ones of [counts], and voters of emojis
 * that are gone dropped, ordered as the sheet lists them.
 */
internal fun reconcileVoters(
    fetched: List<ReactionVoter>,
    counts: ReactionCounts,
    self: ReactionsSheetSelf
): List<ReactionVoter> {
    fun ReactionVoter.isSelf() = actorType == ReactionActorType.USERS && actorId == self.actorId

    val others = fetched.filter { !it.isSelf() && it.emoji in counts.all }
    val own = counts.self.filter { it in counts.all }.map { emoji ->
        fetched.firstOrNull { it.isSelf() && it.emoji == emoji }?.copy(isSelf = true)
            ?: ReactionVoter(
                emoji = emoji,
                actorType = ReactionActorType.USERS,
                actorId = self.actorId,
                displayName = self.displayName,
                timestamp = Long.MAX_VALUE,
                isSelf = true
            )
    }
    return (own + others).sortedWith(VOTER_ORDER)
}

/**
 * The voters with a key unique in the list. The server reports actors that are gone, like deleted users,
 * under one shared id, so their keys are numbered.
 */
internal fun List<ReactionVoter>.withUniqueKeys(): List<Pair<String, ReactionVoter>> {
    val occurrences = mutableMapOf<String, Int>()
    return map { voter ->
        val key = "${voter.emoji}:${voter.actorType}:${voter.actorId}"
        val occurrence = occurrences.getOrDefault(key, 0)
        occurrences[key] = occurrence + 1
        (if (occurrence == 0) key else "$key#$occurrence") to voter
    }
}

/** Own reactions first, then the most recent ones. */
private val VOTER_ORDER = compareByDescending<ReactionVoter> { it.isSelf }
    .thenByDescending { it.timestamp }
    .thenBy { it.displayName?.lowercase() }
    .thenBy { it.actorId }

/**
 * The reaction counts of a message, [all] of them in the message's order and the emojis of the own ones.
 */
internal data class ReactionCounts(val all: Map<String, Int>, val self: Set<String>) {
    /** The counts without the own reactions, which change only when someone else reacts. */
    val others: Map<String, Int>
        get() = all.mapValues { (emoji, count) -> if (emoji in self) count - 1 else count }.filterValues { it > 0 }

    companion object {
        fun of(message: ChatMessage) =
            ReactionCounts(
                all = message.reactions.orEmpty().filterValues { it > 0 },
                self = message.reactionsSelf.orEmpty().toSet()
            )
    }
}

private data class VoterLoad(val voters: List<ReactionVoter>?, val failed: Boolean)
