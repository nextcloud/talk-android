/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2023 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-FileCopyrightText: 2023 Ezhil Shanmugham <ezhil56x.contact@gmail.com>
 * SPDX-FileCopyrightText: 2022 Álvaro Brey <alvaro@alvarobrey.com>
 * SPDX-FileCopyrightText: 2022 Tim Krüger <t@timkrueger.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.shareditems.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import autodagger.AutoInjector
import com.nextcloud.talk.activities.BaseActivity
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.chat.ChatActivity
import com.nextcloud.talk.chat.viewmodels.ChatViewModel
import com.nextcloud.talk.components.ColoredStatusBar
import com.nextcloud.talk.dagger.modules.assistedViewModels
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.mediaviewer.activities.MediaViewerActivity
import com.nextcloud.talk.mediaviewer.model.capSeedAroundMessage
import com.nextcloud.talk.mediaviewer.model.isImageOrVideo
import com.nextcloud.talk.mediaviewer.model.toMediaViewerItem
import com.nextcloud.talk.polls.ui.PollMainDialogFragment
import com.nextcloud.talk.shareditems.model.SharedDeckCardItem
import com.nextcloud.talk.shareditems.model.SharedFileItem
import com.nextcloud.talk.shareditems.model.SharedItem
import com.nextcloud.talk.shareditems.model.SharedLocationItem
import com.nextcloud.talk.shareditems.model.SharedOtherItem
import com.nextcloud.talk.shareditems.model.SharedPinnedItem
import com.nextcloud.talk.shareditems.model.SharedPollItem
import com.nextcloud.talk.shareditems.ui.SharedItemsScreen
import com.nextcloud.talk.shareditems.ui.SharedItemsScreenCallbacks
import com.nextcloud.talk.shareditems.viewmodels.SharedItemsViewModel
import com.nextcloud.talk.ui.LocalImageAuthHeader
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.FileViewerUtils
import com.nextcloud.talk.utils.Mimetype
import com.nextcloud.talk.utils.bundle.BundleKeys
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CONVERSATION_NAME
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_THREAD_ID
import javax.inject.Inject

@AutoInjector(NextcloudTalkApplication::class)
class SharedItemsActivity : BaseActivity() {

    @Inject
    lateinit var viewModelFactory: ViewModelProvider.Factory

    @Inject
    lateinit var chatViewModelFactory: ChatViewModel.ChatViewModelFactory

    private lateinit var conversationUser: User

    private val roomToken: String by lazy {
        intent.getStringExtra(KEY_ROOM_TOKEN)
            ?: error("roomToken missing")
    }

    private val conversationThreadId: Long? by lazy {
        if (intent.hasExtra(KEY_THREAD_ID)) {
            intent.getLongExtra(KEY_THREAD_ID, 0L)
        } else {
            null
        }
    }

    private val isUserConversationOwnerOrModerator: Boolean by lazy {
        intent.getBooleanExtra(KEY_USER_IS_OWNER_OR_MODERATOR, false)
    }

    private val canUnpin: Boolean by lazy {
        intent.getBooleanExtra(KEY_IS_ONE_2_ONE, false) || isUserConversationOwnerOrModerator
    }

    private val chatViewModel: ChatViewModel by assistedViewModels {
        chatViewModelFactory.build(
            conversationUser,
            roomToken,
            conversationThreadId
        )
    }

    private val viewModel: SharedItemsViewModel by viewModels { viewModelFactory }

    /** Ids of the files being downloaded before they are opened. */
    private val downloadingFileIds = mutableStateOf(listOf<String>())

    private val openWhenDownloaded = mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NextcloudTalkApplication.sharedApplication!!.componentApplication.inject(this)
        conversationUser = setUpBoundUserOrFinish() ?: return
        val conversationName = intent.getStringExtra(KEY_CONVERSATION_NAME).orEmpty()

        viewModel.initialize(conversationUser, roomToken)

        val colorScheme = viewThemeUtils.getColorScheme(this)
        val callbacks = SharedItemsScreenCallbacks(
            onTypeSelected = viewModel::initialLoadItems,
            onRetry = viewModel::retry,
            onLoadMore = viewModel::loadNextItems,
            onItemClick = ::openItem,
            onUnpinClick = ::unpinMessage
        )

        setContent {
            val viewState by viewModel.viewState.collectAsStateWithLifecycle()
            MaterialTheme(colorScheme = colorScheme) {
                ColoredStatusBar()
                CompositionLocalProvider(LocalImageAuthHeader provides conversationUser.getCredentials()) {
                    SharedItemsScreen(
                        title = conversationName,
                        viewState = viewState,
                        downloadingFileIds = downloadingFileIds.value,
                        canUnpin = canUnpin,
                        callbacks = callbacks
                    )
                }
            }
        }
    }

    private fun openItem(item: SharedItem) {
        when (item) {
            is SharedFileItem -> openFile(item)
            is SharedPollItem -> showPoll(item)
            is SharedLocationItem -> openUri(item.geoUri)
            is SharedDeckCardItem -> openUri(item.link)
            is SharedPinnedItem -> item.id.toLongOrNull()?.let(::openMessageInChat)
            is SharedOtherItem -> Unit
        }
    }

    private fun openFile(item: SharedFileItem) {
        when {
            item.isImageOrVideo() -> openMediaViewer(item)
            item.mimeType.startsWith(Mimetype.AUDIO_PREFIX) -> openMessageInChat(item.messageId)
            else -> FileViewerUtils(this, conversationUser).openFile(
                FileViewerUtils.FileInfo(item.id, item.name, item.fileSize, item.path, item.link, item.mimeType),
                openWhenDownloaded,
                downloadingFileIds
            )
        }
    }

    /**
     * Seeds the swipeable viewer with every image and video loaded on this screen, so swiping crosses between them
     * the same way it does from the chat. The items are shown newest first, while the viewer expects them oldest
     * first.
     */
    private fun openMediaViewer(item: SharedFileItem) {
        val loadedItems = (viewModel.viewState.value as? SharedItemsViewModel.LoadedState)?.items?.items.orEmpty()
        val seedItems = loadedItems
            .filterIsInstance<SharedFileItem>()
            .filter { it.isImageOrVideo() }
            .sortedBy { it.messageId }
            .map { it.toMediaViewerItem() }
            .capSeedAroundMessage(item.messageId)
        startActivity(
            MediaViewerActivity.newIntent(this, conversationUser.id!!, roomToken, seedItems, item.messageId)
        )
    }

    private fun openMessageInChat(messageId: Long) {
        val intent = ChatActivity.createIntent(this, conversationUser.id!!, roomToken).apply {
            putExtra(BundleKeys.KEY_MESSAGE_ID, messageId)
        }
        startActivity(intent)
    }

    private fun openUri(uri: Uri) {
        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun showPoll(item: SharedPollItem) {
        PollMainDialogFragment.newInstance(
            conversationUser,
            roomToken,
            isUserConversationOwnerOrModerator,
            item.id,
            item.name
        ).show(supportFragmentManager, TAG)
    }

    private fun unpinMessage(item: SharedPinnedItem) {
        if (!canUnpin) return
        val credentials = ApiUtils.getCredentials(conversationUser.username, conversationUser.token) ?: return
        val url = ApiUtils.getUrlForChatMessagePinning(1, conversationUser.baseUrl, roomToken, item.id)
        chatViewModel.unPinMessage(credentials, url, item.id.toLongOrNull() ?: 0L)
        viewModel.removeItem(item)
    }

    companion object {
        private val TAG = SharedItemsActivity::class.simpleName

        const val KEY_USER_IS_OWNER_OR_MODERATOR = "userIsOwnerOrModerator"
        const val KEY_IS_ONE_2_ONE = "KEY_IS_ONE_2_ONE"
    }
}
