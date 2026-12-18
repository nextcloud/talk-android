/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.shareditems.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.nextcloud.talk.shareditems.model.SharedItemType
import com.nextcloud.talk.shareditems.model.SharedItems
import com.nextcloud.talk.shareditems.model.SharedOtherItem
import com.nextcloud.talk.shareditems.viewmodels.SharedItemsViewModel
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class SharedItemsScreenScrollTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val types = setOf(SharedItemType.FILE, SharedItemType.POLL)
    private val loadedItems = mapOf(
        SharedItemType.FILE to items(SharedItemType.FILE, "file"),
        SharedItemType.POLL to items(SharedItemType.POLL, "poll")
    )

    @Test
    fun tabSelectedAgainKeepsItsScrollPosition() {
        var viewState by mutableStateOf(loadedState(SharedItemType.FILE))
        composeRule.setContent {
            SharedItemsScreen(
                title = "Room",
                viewState = viewState,
                loadedItems = loadedItems,
                isDownloading = { flowOf(false) },
                snackbarHostState = SnackbarHostState(),
                callbacks = SharedItemsScreenCallbacks(
                    onTypeSelected = { viewState = loadedState(it) },
                    onRetry = {},
                    onLoadMore = {},
                    onItemClick = {},
                    onGoToMessage = {},
                    onUnpinClick = null
                )
            )
        }
        composeRule.onNode(verticalList).performScrollToIndex(SCROLLED_INDEX)
        composeRule.onNodeWithText("file $SCROLLED_ITEM").assertIsDisplayed()

        composeRule.onNode(pager).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("poll $FIRST_ITEM").assertIsDisplayed()

        composeRule.onNode(pager).performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("file $SCROLLED_ITEM").assertIsDisplayed()
        composeRule.onNodeWithText("file $FIRST_ITEM").assertDoesNotExist()
    }

    private val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    private val pager = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and
        hasScrollToIndexAction()

    private fun loadedState(type: SharedItemType) =
        SharedItemsViewModel.LoadedState(types, type, loadedItems.getValue(type))

    private fun items(type: SharedItemType, prefix: String) =
        SharedItems(
            (FIRST_ITEM..ITEM_COUNT).map {
                SharedOtherItem("$prefix-$it", "$prefix $it", "actor", "Actor", "", 0L, it.toLong())
            },
            type,
            lastSeenId = null,
            moreItemsExisting = false
        )

    companion object {
        private const val FIRST_ITEM = 1
        private const val ITEM_COUNT = 100
        private const val SCROLLED_INDEX = 60
        private const val SCROLLED_ITEM = 62
    }
}
