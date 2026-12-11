/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2017-2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.conversationlist

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.SQLException
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AlertDialog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import androidx.work.Data
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import autodagger.AutoInjector
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.Gson
import com.nextcloud.android.common.core.utils.AccountNameUtils
import com.nextcloud.android.common.core.utils.ecosystem.AccountReceiverCallback
import com.nextcloud.android.common.core.utils.ecosystem.EcosystemManager
import com.nextcloud.talk.R
import com.nextcloud.talk.account.BrowserLoginActivity
import com.nextcloud.talk.account.ServerSelectionActivity
import com.nextcloud.talk.activities.BaseActivity
import com.nextcloud.talk.activities.CallActivity
import com.nextcloud.talk.activities.DeepLinkActivity
import com.nextcloud.talk.activities.DeepLinkRouting
import com.nextcloud.talk.activities.DeepLinkRoutingViewModel
import com.nextcloud.talk.activities.collectWhileUnlocked
import com.nextcloud.talk.api.NcApiCoroutines
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.chat.ChatActivity
import com.nextcloud.talk.chat.audio.ChatAudioKey
import com.nextcloud.talk.chat.audio.ChatAudioPlayer
import com.nextcloud.talk.chat.audio.ChatAudioSpeeds
import com.nextcloud.talk.chat.audio.ChatAudioStore
import com.nextcloud.talk.chat.audio.openMessageIntent
import com.nextcloud.talk.contacts.ContactsActivity
import com.nextcloud.talk.contacts.ContactsViewModel
import com.nextcloud.talk.conversation.RenameConversationDialogFragment
import com.nextcloud.talk.conversationlist.ui.ConversationOpsAction
import com.nextcloud.talk.conversationlist.ui.ConversationsListScreen
import com.nextcloud.talk.conversationlist.ui.ConversationsListScreenCallbacks
import com.nextcloud.talk.conversationlist.ui.ConversationsListScreenState
import com.nextcloud.talk.conversationlist.viewmodels.ConversationsListViewModel
import com.nextcloud.talk.conversationtags.viewmodels.ConversationTagsViewModel
import com.nextcloud.talk.dagger.modules.assistedViewModels
import com.nextcloud.talk.data.network.NetworkMonitor
import com.nextcloud.talk.data.network.ServerConnectionInterceptor
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.events.ConversationsListFetchDataEvent
import com.nextcloud.talk.events.EventStatus
import com.nextcloud.talk.invitation.InvitationsActivity
import com.nextcloud.talk.jobs.AccountRemovalWorker
import com.nextcloud.talk.jobs.ContactAddressBookWorker.Companion.run
import com.nextcloud.talk.jobs.DeleteConversationWorker
import com.nextcloud.talk.jobs.LeaveConversationWorker
import com.nextcloud.talk.jobs.RemoteWipeSuccessWorker
import com.nextcloud.talk.jobs.ShareOperationWorker
import com.nextcloud.talk.mediaviewer.model.PendingFileForward
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.domain.SearchMessageEntry
import com.nextcloud.talk.models.json.conversations.ConversationEnums
import com.nextcloud.talk.settings.SettingsActivity
import com.nextcloud.talk.threadsoverview.ThreadsOverviewActivity
import com.nextcloud.talk.ui.chat.ChatAudioPlayerHost
import com.nextcloud.talk.ui.chat.chatAudioPlayerCallbacks
import com.nextcloud.talk.ui.chooseaccount.ChooseAccountShareToDialogFragment
import com.nextcloud.talk.ui.dialog.FilterConversationFragment
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.ARCHIVE
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.MENTION
import com.nextcloud.talk.ui.dialog.FilterConversationFragment.Companion.UNREAD
import com.nextcloud.talk.utils.AccountUtils
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.AppTasks
import com.nextcloud.talk.utils.BrandingUtils
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.CapabilitiesUtil.hasSpreedFeatureCapability
import com.nextcloud.talk.utils.CapabilitiesUtil.isServerEOL
import com.nextcloud.talk.utils.ClosedInterfaceImpl
import com.nextcloud.talk.utils.ConversationUtils
import com.nextcloud.talk.utils.ConversationUtils.checkIfVoiceRoom
import com.nextcloud.talk.utils.DeepLinkHandler
import com.nextcloud.talk.utils.FileUtils
import com.nextcloud.talk.utils.InternalEntryPoint
import com.nextcloud.talk.utils.NotificationUtils
import com.nextcloud.talk.utils.ParticipantPermissions
import com.nextcloud.talk.utils.RemoteWipeHandler
import com.nextcloud.talk.utils.SecurityUtils
import com.nextcloud.talk.utils.ShareUtils
import com.nextcloud.talk.utils.SharedFileCopies
import com.nextcloud.talk.utils.ShortcutManagerHelper
import com.nextcloud.talk.utils.SpreedFeatures
import com.nextcloud.talk.utils.UnifiedPushUtils
import com.nextcloud.talk.utils.UserIdUtils
import com.nextcloud.talk.utils.bundle.BundleKeys
import com.nextcloud.talk.utils.bundle.BundleKeys.ADD_ADDITIONAL_ACCOUNT
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CALL_VOICE_ONLY
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_CONVERSATION_NAME
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_FORWARD_FILE_KEY
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_FORWARD_HIDE_SOURCE_ROOM
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_FORWARD_MSG_FLAG
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_FORWARD_MSG_TEXT
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_FORWARD_MSG_TEXTS
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_INTERNAL_USER_ID
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_IS_BREAKOUT_ROOM
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_IS_MODERATOR
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_RECORDING_STATE
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_SCROLL_TO_NOTIFICATION_CATEGORY
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_SHARED_TEXT
import com.nextcloud.talk.utils.permissions.LocalNetworkPermission
import com.nextcloud.talk.utils.permissions.PlatformPermissionUtil
import com.nextcloud.talk.utils.power.PowerManagerUtils
import com.nextcloud.talk.utils.setExpeditedIfSupported
import com.nextcloud.talk.utils.singletons.ApplicationWideCurrentRoomHolder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import retrofit2.HttpException

@SuppressLint("StringFormatInvalid")
@AutoInjector(NextcloudTalkApplication::class)
@Suppress("LargeClass", "TooManyFunctions", "NestedBlockDepth")
class ConversationsListActivity : BaseActivity() {

    // Started without an account on app start, when sharing from other apps and after login.
    override val allowsDefaultAccount = true

    @Inject
    lateinit var viewModelFactory: ViewModelProvider.Factory

    @Inject
    lateinit var ncApiCoroutines: NcApiCoroutines

    @Inject
    lateinit var platformPermissionUtil: PlatformPermissionUtil

    @Inject
    lateinit var conversationsListViewModelFactory: ConversationsListViewModel.Factory

    @Inject
    lateinit var conversationTagsViewModelFactory: ConversationTagsViewModel.Factory

    @Inject
    lateinit var networkMonitor: NetworkMonitor

    @Inject
    lateinit var contactsViewModelFactory: ContactsViewModel.Factory

    @Inject
    lateinit var remoteWipeHandler: RemoteWipeHandler

    val contactsViewModel: ContactsViewModel by assistedViewModels { contactsViewModelFactory.build(currentUser) }

    @Inject
    lateinit var chatAudioStore: ChatAudioStore

    @Inject
    lateinit var chatAudioSpeeds: ChatAudioSpeeds

    private lateinit var chatAudioPlayer: ChatAudioPlayer

    val conversationsListViewModel: ConversationsListViewModel by assistedViewModels {
        conversationsListViewModelFactory.build(currentUser)
    }

    val conversationTagsViewModel: ConversationTagsViewModel by assistedViewModels {
        conversationTagsViewModelFactory.build(currentUser)
    }

    private lateinit var currentUser: User
    private val localNetworkPermission = LocalNetworkPermission(this, { viewThemeUtils })

    // checked when the list is created, not again when it is recreated, e.g. after a rotation
    private var isLocalNetworkCheckDue = false
    private val snackbarHostState = SnackbarHostState()
    private val showUnreadBubbleState = MutableStateFlow(false)
    private val isFabVisibleState = MutableStateFlow(true)
    private val showNotificationWarningState = MutableStateFlow(false)
    private val showEcosystemState = MutableStateFlow(false)
    private val isRefreshingState = MutableStateFlow(false)
    private val showAccountDialogState = MutableStateFlow(false)

    // Lazy list state – set from inside setContent, read from onPause
    private var conversationListLazyListState: androidx.compose.foundation.lazy.LazyListState? = null

    // restored once per activity lifetime; a late scrollToItem on resume would jump the rendered list
    private var scrollPositionRestored = false

    private var nextUnreadConversationScrollPosition = 0
    private var credentials: String? = null
    private val showShareToScreenState = MutableStateFlow(false)
    private val forwardMessageState = MutableStateFlow(false)
    private val hasMultipleAccountsState = MutableStateFlow(false)
    private val showShareToScreen get() = showShareToScreenState.value
    private val forwardMessage get() = forwardMessageState.value
    private val isPickingConversation get() = forwardMessage || isShare(intent)
    private var filesToShare: ArrayList<String>? = null
    private var selectedConversation: ConversationModel? = null
    private var textToPaste: String? = ""
    private var selectedMessageId: String? = null
    private var pendingShortcutToken: String? = null

    // set when the list is shown again, see switchToDefaultAccountIfChanged
    private var isDefaultAccountCheckDue = false

    private var unauthorizedDialog: AlertDialog? = null
    private var unauthorizedHandling: Job? = null

    // The list syncs again on every resume, e.g. after the unauthorized dialog was closed, while the server answers
    // only 10 wipe checks per 5 minutes from an IP and further ones with 429. So the server is asked once per list.
    private var isWipeChecked = false

    // From starting to remove the account of this list until that ended. Meanwhile the account is not to be
    // reauthorized or removed again.
    private var isRemovingAccount = false

    lateinit var ecosystemManager: EcosystemManager

    private val onBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (forwardMessage) {
                cancelForwarding()
            } else {
                finishAffinity()
            }
        }
    }

    // The source chat finished itself when forwarding started and this list may be the one below it, so finishing
    // here would leave the app. Instead leave the forward mode and return to the source chat.
    private fun cancelForwarding() {
        val sourceRoomToken = intent.getStringExtra(KEY_FORWARD_HIDE_SOURCE_ROOM)
        endForwarding()
        if (sourceRoomToken != null) {
            startActivity(ChatActivity.createIntent(context, currentUser.id!!, sourceRoomToken))
        }
    }

    // the extras are removed as well, so that a recreation or the next resume doesn't bring back the forward mode or
    // keep hiding the source chat
    private fun endForwarding() {
        intent.removeExtra(KEY_FORWARD_MSG_FLAG)
        intent.removeExtra(KEY_FORWARD_MSG_TEXT)
        intent.removeExtra(KEY_FORWARD_MSG_TEXTS)
        intent.removeExtra(KEY_FORWARD_HIDE_SOURCE_ROOM)
        forwardMessageState.value = false
        conversationsListViewModel.setHideRoomToken(null)
        conversationsListViewModel.setIsSearchActive(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // before super.onCreate(), it switches from the launch theme to postSplashScreenTheme
        val splashScreen = installSplashScreen()
        // before BaseActivity reads the account
        removeExtrasOfApp(intent)
        super.onCreate(savedInstanceState)
        NextcloudTalkApplication.sharedApplication!!.componentApplication.inject(this)
        if (isLauncherTapOnAppTask() || finishIfNotShown()) {
            // finishIfNotShown() finished the list already
            if (!isFinishing) finish()
            return
        }
        currentUser = setUpBoundUserOrFinish() ?: return
        // kept for a recreation, which would otherwise remove the account from the intent again
        intent = intentOfAccount(this, intent, currentUser.id)
        if (savedInstanceState == null) {
            AppTasks.removeTasksLeftInRecents(this)
        }
        setUpOncePerProcess()
        ecosystemManager = EcosystemManager(this@ConversationsListActivity)
        chatAudioPlayer = ChatAudioPlayer(this, chatAudioStore, lifecycleScope)
        lifecycle.addObserver(chatAudioPlayer)

        if (!currentUser.current) {
            // The shown account becomes the last used one, which the account switcher and status views rely on.
            lifecycleScope.launch { userManager.setUserAsActive(currentUser) }
        }

        startForegroundRefreshLoop()

        setSupportActionBar(null)
        forwardMessageState.value = intent.getBooleanExtra(KEY_FORWARD_MSG_FLAG, false)
        savedInstanceState?.let(::restoreState)
        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)

        val audioPlayerCallbacks = chatAudioPlayerCallbacks(
            player = chatAudioPlayer,
            speeds = chatAudioSpeeds,
            scope = lifecycleScope,
            onOpenMessage = { key, threadId -> openAudioMessage(key, threadId) }
        )
        setContent {
            ConversationsListScreen(
                viewModel = conversationsListViewModel,
                tagsViewModel = conversationTagsViewModel,
                state = buildScreenState(),
                callbacks = buildScreenCallbacks(),
                audioPlayer = {
                    val audioState by chatAudioPlayer.state.collectAsStateWithLifecycle()
                    ChatAudioPlayerHost(state = audioState, callbacks = audioPlayerCallbacks)
                }
            )
        }

        intent?.let {
            handleEcoSystemIntent(it)
        }
        initObservers()

        val deepLinkRoutingViewModel = ViewModelProvider(this, viewModelFactory)[DeepLinkRoutingViewModel::class.java]
        deepLinkRouting = DeepLinkRouting(this, deepLinkRoutingViewModel) { currentUser.id }
        deepLinkRouting.start(intent, savedInstanceState)
        // a deep link that starts the app shows the launch screen until its chat covers the list or it asks first
        splashScreen.setKeepOnScreenCondition { deepLinkRouting.keepsLaunchScreen }
    }

    /**
     * Whether the launcher started this list on top of a task of the app it isn't the root of, e.g. one a notification
     * or a deep link started: the launcher only brings a task to the front whose root has its intent, so it adds a list
     * to any other one, while finishing this list just shows that task.
     */
    private fun isLauncherTapOnAppTask(): Boolean =
        !isTaskRoot &&
            intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER) &&
            AppTasks.isRunningAppTask(this, taskId)

    /**
     * Passes the intent of another app on, finishes this list and returns true if it is not shown for its intent.
     * Without an account, setUpBoundUserOrFinish opens the login.
     */
    private fun finishIfNotShown(): Boolean {
        val isViewOfOtherApp = isViewOfOtherApp(intent)
        val otherIntent = when {
            isShareOfOtherApp(intent) -> InternalEntryPoint.createForwardIntent(this, intent, ShareActivity::class.java)
            isViewOfOtherApp -> createDeepLinkForwardIntent(intent)
            else -> null
        } ?: return false
        startActivity(otherIntent)
        // a task of its own is removed before DeepLinkActivity passes the intent on, so it doesn't end up there
        if (isViewOfOtherApp && isTaskRoot) finishAndRemoveTask() else finish()
        return true
    }

    private fun setUpOncePerProcess() {
        if (isAppStartSetUpDone) return
        isAppStartSetUpDone = true
        setUpPushRegistration()
        // a key that became invalid, e.g. after the lock screen of the device was reset, is created anew when it is
        // checked
        if (appPreferences.isScreenLocked) {
            SecurityUtils.createKey(appPreferences.screenLockTimeout)
        }
    }

    /** Registers for push messages, as the app was started. */
    private fun setUpPushRegistration() {
        if (appPreferences.useUnifiedPush) {
            UnifiedPushUtils.setPeriodicPushRegistrationWorker(context)
        } else {
            ClosedInterfaceImpl().setUpPushTokenRegistration()
        }
    }

    private fun createDeepLinkForwardIntent(intent: Intent): Intent =
        InternalEntryPoint.createForwardIntent(
            this,
            intent,
            DeepLinkActivity::class.java,
            Intent.FLAG_ACTIVITY_NEW_TASK
        )

    private fun restoreState(savedInstanceState: Bundle) {
        showAccountDialogState.value = savedInstanceState.getBoolean(KEY_ACCOUNT_DIALOG_VISIBLE, false)
        // the conversation of a shortcut that wasn't opened yet; the one of the intent was taken already, which the
        // intent restored after the process was killed has again
        pendingShortcutToken = savedInstanceState.getString(KEY_PENDING_SHORTCUT_TOKEN)
        intent.removeExtra(KEY_ROOM_TOKEN)
        intent.removeExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_ACCOUNT_DIALOG_VISIBLE, showAccountDialogState.value)
        // Only for a recreated list: the conversation of a shortcut isn't opened anymore once the list is left, and
        // before Android 9 the state is saved before the list is stopped, which would restore the one the user left
        if (isChangingConfigurations) outState.putString(KEY_PENDING_SHORTCUT_TOKEN, pendingShortcutToken)
        if (::deepLinkRouting.isInitialized) deepLinkRouting.onSaveInstanceState(outState)
    }

    // the routing of the deep links and contact chats DeepLinkActivity passes on to this list
    private lateinit var deepLinkRouting: DeepLinkRouting

    // Set once this list is replaced by one for another account. onRestart and onNewIntent can both trigger that when
    // the list is brought back with an intent for another account, which must only relaunch it once.
    private var isRelaunching = false

    // set once the shared content was passed on to the chat that was picked for it
    private var isSharePassedOn = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        isDefaultAccountCheckDue = false
        removeExtrasOfApp(intent)
        val newUserId = intent.getLongExtra(KEY_INTERNAL_USER_ID, 0L)
        when {
            isShareOfOtherApp(intent) ->
                startActivity(InternalEntryPoint.createForwardIntent(this, intent, ShareActivity::class.java))
            isViewOfOtherApp(intent) -> startActivity(createDeepLinkForwardIntent(intent))
            // a list that finished in onCreate has no account or routing; the system doesn't pass intents to a
            // finishing activity, so this only guards against reading them uninitialized
            !::deepLinkRouting.isInitialized -> Unit
            // the list stays for its account and only routes the deep link
            deepLinkRouting.onNewIntent(intent) -> Unit
            // while relaunching, relaunchForAccount ignores the intent
            isRelaunching || newUserId != 0L && newUserId != currentUser.id -> relaunchForAccount(newUserId, intent)
            else -> showNewIntent(intent)
        }
    }

    private fun showNewIntent(intent: Intent) {
        setIntent(intentOfAccount(this, intent, currentUser.id))
        forwardMessageState.value = intent.getBooleanExtra(KEY_FORWARD_MSG_FLAG, false)
        // a search left open would hide that a conversation is to be picked now
        if (isPickingConversation) {
            conversationsListViewModel.setIsSearchActive(false)
        }
        conversationsListViewModel.setHideRoomToken(intent.getStringExtra(KEY_FORWARD_HIDE_SOURCE_ROOM))
        handleEcoSystemIntent(intent)
    }

    private fun buildScreenState() =
        ConversationsListScreenState(
            currentUser = currentUser,
            credentials = credentials ?: "",
            showLogo = BrandingUtils.isOriginalNextcloudClient(applicationContext),
            viewThemeUtils = viewThemeUtils,
            showEcosystemFlow = showEcosystemState,
            snackbarHostState = snackbarHostState,
            isOnlineFlow = networkMonitor.isOnline,
            showUnreadBubbleFlow = showUnreadBubbleState,
            isFabVisibleFlow = isFabVisibleState,
            showNotificationWarningFlow = showNotificationWarningState,
            isRefreshingFlow = isRefreshingState,
            showShareToFlow = showShareToScreenState,
            forwardMessageFlow = forwardMessageState,
            hasMultipleAccountsFlow = hasMultipleAccountsState,
            showAccountDialogFlow = showAccountDialogState,
            selectedConversationForOpsFlow = conversationsListViewModel.selectedConversationForOps
        )

    @Suppress("LongMethod")
    private fun buildScreenCallbacks() =
        ConversationsListScreenCallbacks(
            onLazyListStateAvailable = { listState -> conversationListLazyListState = listState },
            onScrollChanged = { isFabVisibleState.value = !it },
            onScrollStopped = { checkToShowUnreadBubble(it) },
            onConversationClick = { handleConversation(it) },
            onConversationLongClick = { handleConversationLongClick(it) },
            onMessageResultClick = { showContextChatForMessage(it) },
            onContactClick = { contactsViewModel.createRoom(ROOM_TYPE_ONE_ONE, null, it.actorId!!, null) },
            onLoadMoreClick = { conversationsListViewModel.loadMoreMessages(context) },
            onRefresh = {
                isRefreshingState.value = true
                appPreferences.setConversationListPositionAndOffset(0, 0)
                fetchRooms(forceFullSync = true)
                fetchPendingInvitations()
            },
            onFabClick = {
                run(context)
                showNewConversationsScreen()
            },
            onUnreadBubbleClick = {
                lifecycleScope.launch {
                    val listState = conversationListLazyListState ?: return@launch
                    val viewportHeight = listState.layoutInfo.viewportEndOffset
                    val avgItemHeight = listState.layoutInfo.visibleItemsInfo
                        .map { it.size }
                        .average()
                        .takeIf { it.isFinite() }
                        ?.toInt() ?: 0
                    val scrollOffset = -(viewportHeight / 2) + (avgItemHeight / 2)
                    listState.scrollToItem(nextUnreadConversationScrollPosition, scrollOffset)
                    val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    checkToShowUnreadBubble(lastVisible)
                }
            },
            onNotificationWarningNotNow = {
                appPreferences.setNotificationWarningLastPostponedDate(System.currentTimeMillis())
                showNotificationWarningState.value = false
            },
            onNotificationWarningShowSettings = {
                val bundle = Bundle()
                bundle.putBoolean(KEY_SCROLL_TO_NOTIFICATION_CATEGORY, true)
                val settingsIntent = Intent(context, SettingsActivity::class.java)
                settingsIntent.putExtras(bundle)
                settingsIntent.putExtra(KEY_INTERNAL_USER_ID, currentUser.id)
                startActivity(settingsIntent)
            },
            onFederationHintClick = {
                val intent = Intent(context, InvitationsActivity::class.java)
                intent.putExtra(KEY_INTERNAL_USER_ID, currentUser.id)
                startActivity(intent)
            },
            onFilterClick = {
                FilterConversationFragment
                    .newInstance(
                        conversationsListViewModel.filterStateFlow.value.toMutableMap(),
                        conversationsListViewModel.currentUser
                    )
                    .show(supportFragmentManager, FilterConversationFragment.TAG)
            },
            onThreadsClick = { openFollowedThreadsOverview() },
            onAvatarClick = {
                if (resources.getBoolean(R.bool.multiaccount_support)) {
                    showChooseAccountDialog()
                } else {
                    val settingsIntent = Intent(context, SettingsActivity::class.java)
                    settingsIntent.putExtra(KEY_INTERNAL_USER_ID, currentUser.id)
                    startActivity(settingsIntent)
                }
            },
            onNavigateBack = { onBackPressedDispatcher.onBackPressed() },
            onAccountChooserClick = {
                ChooseAccountShareToDialogFragment.newInstance(currentUser)
                    .show(supportFragmentManager, ChooseAccountShareToDialogFragment.TAG)
            },
            onNewConversation = { showNewConversationsScreen() },
            onAccountDialogDismiss = { showAccountDialogState.value = false },
            onConversationOpsDismiss = { conversationsListViewModel.setSelectedConversationForOps(null) },
            onConversationOpsAction = { action, conversation -> handleConversationOpsAction(action, conversation) }
        )

    private fun handleEcoSystemIntent(intent: Intent) {
        ecosystemManager.receiveAccount(
            intent,
            object : AccountReceiverCallback {
                override fun onAccountReceived(accountName: String) {
                    lifecycleScope.launch {
                        val user = AccountUtils.findUserForFilesAccount(context, accountName, userManager.getUsers())
                        if (user != null && userManager.setUserAsActive(user)) {
                            startActivity(createInPlaceAccountSwitchIntent(context, user.id!!))
                        } else {
                            showSnackbar(getString(R.string.nc_no_account_found))
                        }
                    }
                    Log.d(TAG, AccountNameUtils.getUserPart(accountName))
                }

                override fun onAccountError(reason: String) {
                    Log.d(TAG, "handleEcosystemIntent: $reason")
                }
            }
        )
    }

    @SuppressLint("InlinedApi")
    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        isLocalNetworkCheckDue = savedInstanceState == null

        // handle notification permission on API level >= 33
        if (needsPostNotificationsPermission()) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_POST_NOTIFICATIONS_PERMISSION
            )
        } else {
            checkLocalNetworkPermission()
        }
    }

    // Accounts added before the local network permission existed, or a server that only resolves to the local
    // network at home, never went through the check on server selection. The chat also connects to the signaling
    // server of a high-performance backend, which can be on the local network behind a public server.
    private fun checkLocalNetworkPermission() {
        if (isLocalNetworkCheckDue && ::currentUser.isInitialized) {
            isLocalNetworkCheckDue = false
            localNetworkPermission.ensure(
                listOf(currentUser.baseUrl, currentUser.externalSignalingServer?.externalSignalingServer)
            )
        }
    }

    private fun needsPostNotificationsPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (platformPermissionUtil.isPostNotificationsPermissionGranted()) return false
        val usesPush = ClosedInterfaceImpl().isGooglePlayServicesAvailable ||
            appPreferences.useUnifiedPush ||
            UnifiedPushUtils.hasEmbeddedDistributor(context)
        return usesPush
    }

    /**
     * The list shows the default account. If another account became the default while the list was in the background
     * (e.g. by joining a call for it), switch to that account. Not while forwarding or sharing, which would lose the
     * pending message. The new list gets a plain intent: the list's own one may hold a deep link it already routed,
     * which would be routed again, or a contact uri it may not grant.
     */
    private fun switchToDefaultAccountIfChanged() {
        if (isRelaunching) return
        val defaultUserId = defaultAccountProvider.getDefaultUserBlocking()?.id ?: return
        if (defaultUserId != currentUser.id && !isPickingConversation) {
            relaunchForAccount(defaultUserId, createIntent(this))
        }
    }

    override fun onResume() {
        super.onResume()
        // Not while the lock screen covers the list: the list of the default account would start above it and open
        // a lock screen of its own. The check stays due for the resume after unlocking.
        if (isDefaultAccountCheckDue && !isCoveredByLockScreen) {
            isDefaultAccountCheckDue = false
            switchToDefaultAccountIfChanged()
            // the list of the default account loads its own data
            if (isRelaunching) return
        }

        showNotificationWarningState.value = shouldShowNotificationWarning()
        // may have been changed in the settings meanwhile
        val isBrandedClient = resources.getBoolean(R.bool.is_branded_client)
        showEcosystemState.value = appPreferences.isShowEcosystem && !isBrandedClient
        showShareToScreenState.value = isShare(intent)

        takeConversationOfShortcut()

        if (!eventBus.isRegistered(this)) {
            eventBus.register(this)
        }

        if (isServerEOL(currentUser.serverVersion?.major)) {
            showServerEOLDialog()
            return
        }
        credentials = ApiUtils.getCredentials(currentUser.username, currentUser.token)

        if (currentUser.id != appPreferences.getConversationListLastUserId()) {
            appPreferences.setConversationListPositionAndOffset(0, 0)
        }

        lifecycleScope.launch {
            val users = userManager.getUsers()
            hasMultipleAccountsState.value = users.size > 1
            if (!areShortcutsOfEarlierVersionsUpdated) {
                // reset if they couldn't be updated, so a later list tries again
                areShortcutsOfEarlierVersionsUpdated = true
                var isUpdated = false
                try {
                    isUpdated = withContext(Dispatchers.IO) {
                        ShortcutManagerHelper.updateShortcutsOfEarlierVersions(context, users)
                    }
                } finally {
                    areShortcutsOfEarlierVersionsUpdated = isUpdated
                }
            }
        }
        conversationsListViewModel.setHideRoomToken(intent.getStringExtra(KEY_FORWARD_HIDE_SOURCE_ROOM))
        openConversationOfShortcutAfter(fetchRooms())
        fetchPendingInvitations()

        conversationsListViewModel.checkIfThreadsExist()
        conversationsListViewModel.reloadFilterFromStorage(UserIdUtils.getIdForUser(currentUser))
        conversationTagsViewModel.loadConversationTags()
    }

    /** Takes the conversation of the shortcut that started the list from its intent, see [pendingShortcutToken]. */
    private fun takeConversationOfShortcut() {
        // Shortcut tap, e.g. on the home screen or of a notification: the shortcut uses ACTION_VIEW with
        // KEY_ROOM_TOKEN to open the conversation directly without showing the share picker. It is opened once, not
        // again when the list is shown again, e.g. by going back from the conversation or from the recents.
        if (Intent.ACTION_VIEW == intent.action && !AppTasks.isRelaunchedFromRecents(intent)) {
            intent.getStringExtra(KEY_ROOM_TOKEN)?.takeIf(DeepLinkHandler::isValidToken)?.let {
                pendingShortcutToken = it
            }
            intent.removeExtra(KEY_ROOM_TOKEN)
        }

        // Share sheet shortcut tap: Android delivers ACTION_SEND with EXTRA_SHORTCUT_ID, before Android 10 through
        // ChooserTargetServiceCompat. Extract the room token from the shortcut ID so we can pre-select the
        // conversation.
        if (isShare(intent)) {
            val target = intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
                ?.let(ShortcutManagerHelper::conversationOfShortcutId)
            if (target != null && target.first != currentUser.id) {
                // a target of an account shown before, which the system keeps cached: shared with that account
                val share = Intent(intent)
                lifecycleScope.launch {
                    if (userManager.getUserWithInternalId(target.first) != null) {
                        relaunchForAccount(target.first, share)
                    }
                }
            } else if (target != null) {
                pendingShortcutToken = target.second
            }
            // preselected once, like the conversation of a shortcut above
            intent.removeExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
        }
    }

    override fun onStop() {
        super.onStop()
        // checked when the list is shown again, unless onNewIntent() gets an intent, which chooses its account itself
        isDefaultAccountCheckDue = true
        // The conversation of a shortcut that isn't in the list yet isn't opened anymore once the list is left. Not
        // when it is only paused, e.g. below the request for the notification permission.
        if (!isCoveredByLockScreen && !isChangingConfigurations) pendingShortcutToken = null
    }

    override fun onPause() {
        super.onPause()
        conversationListLazyListState?.let { state ->
            val firstOffset = state.layoutInfo.visibleItemsInfo.firstOrNull()?.offset ?: 0
            appPreferences.setConversationListPositionAndOffset(state.firstVisibleItemIndex, firstOffset)
        }
        appPreferences.setConversationListLastUserId(currentUser.id ?: -1L)
    }

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    private fun initObservers() {
        conversationsListViewModel.getRoomsViewState.observe(this) { state ->
            when (state) {
                is ConversationsListViewModel.GetRoomsErrorState -> {
                    isRefreshingState.value = false
                    handleHttpExceptions(state.throwable)
                }

                else -> {}
            }
        }

        lifecycleScope.launch {
            conversationsListViewModel.isLoadingRooms.collect { isLoading ->
                if (!isLoading) {
                    isRefreshingState.value = false
                }
            }
        }

        lifecycleScope.launch {
            conversationsListViewModel.getRoomsFlow
                .onEach { list ->
                    // Add app shortcut for note to self
                    val noteToSelf = list
                        .firstOrNull { ConversationUtils.isNoteToSelfConversation(it) }
                    val isNoteToSelfAvailable = noteToSelf != null
                    handleNoteToSelfShortcut(isNoteToSelfAvailable, noteToSelf?.token ?: "")

                    // Update Direct Share targets
                    lifecycleScope.launch {
                        DirectShareHelper.publishShareTargetShortcuts(this@ConversationsListActivity, currentUser, list)
                    }

                    // Update dynamic shortcuts for frequent/favorite conversations
                    ShortcutManagerHelper.updateDynamicShortcuts(context, list, currentUser)

                    if (!scrollPositionRestored) {
                        scrollPositionRestored = true
                        val pair = appPreferences.conversationListPositionAndOffset
                        lifecycleScope.launch {
                            conversationListLazyListState?.scrollToItem(pair.first, pair.second)
                        }
                    }
                }.collect()
        }

        // Direct Share: the conversation of a share sheet or home screen shortcut, also after unlocking, as soon as the
        // list has it. One that isn't stored yet, e.g. a new one, opens once the sync has added it, at the latest when
        // the sync ends, see openConversationOfShortcutAfter. The shared room list isn't queried again on every resume.
        collectWhileUnlocked(conversationsListViewModel.getRoomsStateFlow) { list ->
            val token = pendingShortcutToken
            val conversation = list.firstOrNull { it.token == token }
            if (conversation != null) {
                pendingShortcutToken = null
                handleConversation(conversation)
            }
        }

        // the conversation of a shortcut doesn't open over a search the user started meanwhile
        lifecycleScope.launch {
            conversationsListViewModel.isSearchActiveFlow.collect { isSearchActive ->
                if (isSearchActive) pendingShortcutToken = null
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                contactsViewModel.roomViewState.collect { state ->
                    if (state is ContactsViewModel.RoomUiState.Success) {
                        state.conversation?.token?.let { token ->
                            val chatIntent = ChatActivity.createIntent(context, state.userId, token)
                            chatIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            startActivity(chatIntent)
                        }
                        contactsViewModel.clearRoomState()
                    }
                }
            }
        }

        lifecycleScope.launch {
            conversationsListViewModel.filterStateFlow.collect { filterState ->
                if (filterState[ARCHIVE] == true) showUnreadBubbleState.value = false
            }
        }

        lifecycleScope.launch {
            conversationsListViewModel.readUnreadState.collect { state ->
                when (state) {
                    is ConversationsListViewModel.ConversationReadUnreadUiState.Success -> {
                        conversationsListViewModel.resetReadUnreadState()
                    }
                    is ConversationsListViewModel.ConversationReadUnreadUiState.Error -> {
                        logger.e(TAG, "Failed to mark conversation as read/unread")
                        showSnackbar(resources.getString(R.string.nc_common_error_sorry))
                        conversationsListViewModel.resetReadUnreadState()
                    }
                    ConversationsListViewModel.ConversationReadUnreadUiState.None -> { /* no-op */ }
                }
            }
        }

        lifecycleScope.launch {
            conversationsListViewModel.favoriteState.collect { state ->
                when (state) {
                    is ConversationsListViewModel.FavoriteUiState.Success -> {
                        conversationsListViewModel.resetFavoriteState()
                    }
                    is ConversationsListViewModel.FavoriteUiState.Error -> {
                        logger.e(TAG, "Failed to toggle conversation favorite state")
                        showSnackbar(resources.getString(R.string.nc_common_error_sorry))
                        conversationsListViewModel.resetFavoriteState()
                    }
                    ConversationsListViewModel.FavoriteUiState.None -> { /* no-op */ }
                }
            }
        }

        lifecycleScope.launch {
            conversationsListViewModel.archiveState.collect { state ->
                when (state) {
                    is ConversationsListViewModel.ArchiveUiState.Success -> {
                        val messageRes = if (state.archived) {
                            R.string.archived_conversation
                        } else {
                            R.string.unarchived_conversation
                        }
                        showSnackbar(String.format(resources.getString(messageRes), state.conversationDisplayName))
                        conversationsListViewModel.resetArchiveState()
                    }
                    is ConversationsListViewModel.ArchiveUiState.Error -> {
                        logger.e(TAG, "Failed to toggle conversation archive state")
                        showSnackbar(resources.getString(R.string.nc_common_error_sorry))
                        conversationsListViewModel.resetArchiveState()
                    }
                    ConversationsListViewModel.ArchiveUiState.None -> { /* no-op */ }
                }
            }
        }
    }

    private fun handleNoteToSelfShortcut(noteToSelfAvailable: Boolean, noteToSelfToken: String) {
        if (noteToSelfAvailable) {
            // through the list like the other conversation shortcuts, so the chat opens in the task of the app
            val intent = ShortcutManagerHelper.createConversationIntent(context, noteToSelfToken, currentUser) ?: return
            val openNotesString = resources.getString(R.string.open_notes)

            val shortcut = ShortcutInfoCompat.Builder(context, NOTE_TO_SELF_SHORTCUT_ID)
                .setShortLabel(openNotesString)
                .setLongLabel(openNotesString)
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_pencil_grey600_24dp))
                .setIntent(intent)
                .build()

            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
        } else {
            ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(NOTE_TO_SELF_SHORTCUT_ID))
        }
    }

    fun showOnlyNearFutureEvents() {
        // Reset all filters so the ViewModel's default view (non-archived, non-future-events) is shown
        conversationsListViewModel.applyFilter(
            mapOf(
                MENTION to false,
                UNREAD to false,
                ARCHIVE to false,
                FilterConversationFragment.DEFAULT to true
            )
        )
    }

    private fun handleConversationLongClick(model: ConversationModel) {
        if (!isPickingConversation && networkMonitor.isOnline.value) {
            conversationsListViewModel.setSelectedConversationForOps(model)
        }
    }

    private fun showContextChatForMessage(result: SearchMessageEntry) {
        val messageId = result.messageId?.toLongOrNull()?.takeIf { it > 0L }
        if (messageId == null) {
            logger.e(TAG, "message id could not be parsed from search result")
            showSnackbar(getString(R.string.nc_common_error_sorry))
            return
        }
        val threadId = result.threadId?.toLongOrNull()?.takeIf { it > 0L }
        val intent = ChatActivity.createIntent(context, currentUser.id!!, result.conversationToken).apply {
            putExtra(BundleKeys.KEY_MESSAGE_ID, messageId)
            putExtra(BundleKeys.KEY_SEARCH_QUERY, result.searchTerm)
            threadId?.let { putExtra(BundleKeys.KEY_THREAD_ID, it) }
        }
        startActivity(intent)
    }

    /**
     * Opens the chat of an audio message at the message, in its thread if it has one, also of another account: its
     * conversation list follows on back.
     */
    private fun openAudioMessage(key: ChatAudioKey, threadId: Long?) {
        startActivity(key.openMessageIntent(this, threadId))
    }

    fun filterConversation() {
        conversationsListViewModel.reloadFilterFromStorage(UserIdUtils.getIdForUser(currentUser))
    }

    private fun showChooseAccountDialog() {
        showAccountDialogState.value = true
    }

    /**
     * Replaces this list by a new one for the account with the internal id [userId], e.g. for an intent for another
     * account or to continue a pending share with another account.
     *
     * The list is bound to its account, so it is not recreated, which would keep the account and its view models.
     * The new list gets the action, data and extras of [source], including shared content and the read access to
     * shared files, which ends with this activity. The activity is exported, so [source] can come from another app:
     * the new intent only targets this activity and takes over no other flags.
     */
    fun relaunchForAccount(userId: Long, source: Intent = intent) {
        if (isRelaunching) return
        isRelaunching = true
        val accountIntent = createIntent(this).apply {
            action = source.action
            setDataAndType(source.data, source.type)
            source.extras?.let { putExtras(it) }
            clipData = source.clipData
            putExtra(KEY_INTERNAL_USER_ID, userId)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // a share stays out of the recents, see ShareActivity
            addFlags(source.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        }
        startActivity(accountIntent)
        finish()
    }

    fun showSnackbar(text: String) {
        lifecycleScope.launch { snackbarHostState.showSnackbar(text) }
    }

    /**
     * Starts a loop that refreshes the conversation list every
     * [FOREGROUND_REFRESH_INTERVAL_MILLIS] milliseconds while this screen is resumed, waiting one
     * interval before the first refresh.
     */
    private fun startForegroundRefreshLoop() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive) {
                    delay(FOREGROUND_REFRESH_INTERVAL_MILLIS)
                    currentUser?.let { conversationsListViewModel.refreshRoomsIfIdle(it) }
                }
            }
        }
    }

    fun fetchRooms(forceFullSync: Boolean = false): Job =
        conversationsListViewModel.getRooms(currentUser, forceFullSync)

    /**
     * Opens the conversation of the pending shortcut once [sync] stored the conversations, if the list didn't show it
     * before, or tells that it wasn't found. While the lock screen covers the list, it waits for the resume after
     * unlocking, which waits for a sync of its own.
     */
    private fun openConversationOfShortcutAfter(sync: Job) {
        val token = pendingShortcutToken ?: return
        lifecycleScope.launch {
            sync.join()
            // also one the list doesn't show yet
            val conversation = conversationsListViewModel.storedRooms().firstOrNull { it.token == token }
            withResumed {
                if (pendingShortcutToken == token && !isCoveredByLockScreen) {
                    pendingShortcutToken = null
                    if (conversation != null) {
                        handleConversation(conversation)
                    } else {
                        showSnackbar(getString(R.string.nc_shortcut_conversation_not_found))
                    }
                }
            }
        }
    }

    private fun fetchPendingInvitations() {
        if (hasSpreedFeatureCapability(currentUser.capabilities?.spreedCapability, SpreedFeatures.FEDERATION_V1)) {
            conversationsListViewModel.getFederationInvitations()
        }
    }

    private fun handleHttpExceptions(throwable: Throwable) {
        if (!networkMonitor.isOnline.value) return

        if (throwable is HttpException) {
            when (throwable.code()) {
                HTTP_UNAUTHORIZED -> handleUnauthorized()
                HTTP_CLIENT_UPGRADE_REQUIRED -> showOutdatedClientDialog()
                // The status banner of BaseActivity shows the maintenance mode.
                HTTP_SERVICE_UNAVAILABLE -> if (!isMaintenanceMode(throwable)) showErrorDialog()
                else -> {
                    Log.e(TAG, "Http Exception in ConversationListActivity", throwable)
                    showErrorDialog()
                }
            }
        } else {
            Log.e(TAG, "Exception in ConversationListActivity", throwable)
            showErrorDialog()
        }
    }

    private fun showErrorDialog() {
        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setIcon(
                viewThemeUtils.dialog.colorMaterialAlertDialogIcon(
                    context,
                    R.drawable.ic_baseline_error_outline_24dp
                )
            )
            .setTitle(R.string.error_loading_chats)
            .setCancelable(false)
            .setNegativeButton(R.string.close, null)

        if (resources!!.getBoolean(R.bool.multiaccount_support) && runBlocking { userManager.getUsers() }.size > 1) {
            dialogBuilder.setPositiveButton(R.string.nc_switch_account) { _, _ ->
                showChooseAccountDialog()
            }
        }

        if (resources!!.getBoolean(R.bool.multiaccount_support)) {
            dialogBuilder.setNeutralButton(R.string.nc_account_chooser_add_account) { _, _ ->
                val intent = Intent(this, ServerSelectionActivity::class.java)
                intent.putExtra(ADD_ADDITIONAL_ACCOUNT, true)
                startActivity(intent)
            }
        }

        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
        val dialog = dialogBuilder.show()
        viewThemeUtils.platform.colorTextButtons(
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE),
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        )
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun checkToShowUnreadBubble(lastVisibleIndex: Int) {
        if (conversationsListViewModel.isSearchActiveFlow.value) {
            nextUnreadConversationScrollPosition = 0
            showUnreadBubbleState.value = false
            return
        }
        try {
            val entries = conversationsListViewModel.conversationListEntriesFlow.value
            val firstUnreadPosition = findFirstOffscreenUnreadPosition(entries, lastVisibleIndex)
            if (firstUnreadPosition != null) {
                nextUnreadConversationScrollPosition = firstUnreadPosition
                showUnreadBubbleState.value = true
            } else {
                nextUnreadConversationScrollPosition = 0
                showUnreadBubbleState.value = false
            }
        } catch (e: Exception) {
            Log.d(TAG, "Exception in checkToShowUnreadBubble", e)
        }
    }

    private fun findFirstOffscreenUnreadPosition(
        entries: List<com.nextcloud.talk.conversationlist.ui.ConversationListEntry>,
        lastVisibleIndex: Int
    ): Int? {
        entries.forEachIndexed { index, entry ->
            if (index > lastVisibleIndex &&
                entry is com.nextcloud.talk.conversationlist.ui.ConversationListEntry.ConversationEntry
            ) {
                val model = entry.model
                if (model.unreadMention ||
                    (
                        model.unreadMessages > 0 &&
                            model.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL
                        )
                ) {
                    return index
                }
            }
        }
        return null
    }

    private fun showNewConversationsScreen() {
        val intent = Intent(context, ContactsActivity::class.java)
        intent.putExtra(KEY_INTERNAL_USER_ID, currentUser.id)
        startActivity(intent)
    }

    public override fun onDestroy() {
        super.onDestroy()
        // a share left in the list removes its copies, unless they were passed on to the chat or the list of another
        // account, see SharedFileCopies
        // only a share of ShareActivity, not one of another app that the list only passed on to it
        val isShareOfApp = isShare(intent) && !isShareOfOtherApp(intent)
        if (isFinishing && isShareOfApp && !isSharePassedOn && !isRelaunching) {
            SharedFileCopies.removeSharesLater(ShareListIntentFactory.sharedUrisOf(intent))
        }
    }

    @Suppress("Detekt.ComplexMethod")
    private fun handleConversation(conversation: ConversationModel?) {
        selectedConversation = conversation
        if (selectedConversation != null) {
            val hasChatPermission = ParticipantPermissions(
                currentUser.capabilities?.spreedCapability,
                selectedConversation!!
            )
                .hasChatPermission()
            if (showShareToScreen) {
                if (hasChatPermission &&
                    !isReadOnlyConversation(selectedConversation!!) &&
                    !shouldShowLobby(selectedConversation!!)
                ) {
                    handleSharedData()
                } else {
                    showSnackbar(getString(R.string.send_to_forbidden))
                }
            } else if (forwardMessage) {
                val forwardFileKey = intent.getStringExtra(KEY_FORWARD_FILE_KEY)
                if (hasChatPermission &&
                    !isReadOnlyConversation(selectedConversation!!) &&
                    !shouldShowLobby(selectedConversation!!) &&
                    forwardFileKey != null
                ) {
                    confirmForwardFile(forwardFileKey)
                } else if (hasChatPermission &&
                    !isReadOnlyConversation(selectedConversation!!) &&
                    !shouldShowLobby(selectedConversation!!)
                ) {
                    if (openConversation(
                            intent.getStringExtra(KEY_FORWARD_MSG_TEXT),
                            intent.getStringArrayListExtra(KEY_FORWARD_MSG_TEXTS)
                        )
                    ) {
                        endForwarding()
                    }
                } else {
                    showSnackbar(getString(R.string.send_to_forbidden))
                }
            } else if (conversation.checkIfVoiceRoom()) {
                showStartCallDialog()
            } else {
                openConversation()
            }
        }
    }

    /**
     * Forwarding a file: after the confirmation the file is shared to the chosen conversation, with the share step the
     * upload of attachments ends with. Nothing is uploaded again. The file comes from [PendingFileForward] by the key
     * of the intent, never from the intent itself (this activity is exported); without an entry nothing is forwarded.
     */
    private fun confirmForwardFile(key: String) {
        val conversation = selectedConversation ?: return
        val entry = PendingFileForward.peek(key)
        if (entry == null || entry.userId != currentUser.id) {
            forwardMessageState.value = false
            intent.removeExtra(KEY_FORWARD_FILE_KEY)
            showSnackbar(getString(R.string.nc_common_error_sorry))
            return
        }
        val title = String.format(resources.getString(R.string.nc_upload_confirm_send_single), conversation.displayName)
        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(entry.remotePath.substringAfterLast('/'))
            .setPositiveButton(R.string.nc_yes) { _, _ ->
                // taken only now: until then a rotation (which drops the dialog) must not lose the file
                val confirmed = PendingFileForward.take(key) ?: return@setPositiveButton
                val caption = confirmed.caption
                val metaData = if (caption.isNotEmpty()) Gson().toJson(mapOf("caption" to caption)) else null
                ShareOperationWorker.shareFile(conversation.token, currentUser, confirmed.remotePath, metaData)
                intent.removeExtra(KEY_FORWARD_FILE_KEY)
                forwardMessageState.value = false
                openConversation()
            }
            .setNegativeButton(R.string.nc_no, null)
        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
        val dialog = dialogBuilder.show()
        viewThemeUtils.platform.colorTextButtons(
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        )
    }

    private fun shouldShowLobby(conversation: ConversationModel): Boolean {
        val participantPermissions = ParticipantPermissions(
            currentUser.capabilities?.spreedCapability,
            selectedConversation!!
        )
        return conversation.lobbyState == ConversationEnums.LobbyState.LOBBY_STATE_MODERATORS_ONLY &&
            !ConversationUtils.canModerate(conversation, currentUser.capabilities?.spreedCapability) &&
            !participantPermissions.canIgnoreLobby()
    }

    private fun isReadOnlyConversation(conversation: ConversationModel): Boolean =
        conversation.conversationReadOnlyState ===
            ConversationEnums.ConversationReadOnlyState.CONVERSATION_READ_ONLY

    private fun handleSharedData() {
        collectDataFromIntent()
        if (textToPaste!!.isNotEmpty()) {
            openConversation(textToPaste)
        } else if (filesToShare != null && filesToShare!!.isNotEmpty()) {
            // the attachment preview of the chat shows the files and asks before uploading them; they are copies in
            // the app (see SharedFileCopies), so reading them needs no permission
            openConversation()
        } else {
            logger.e(TAG, "no text or files to share")
            showSnackbar(context.resources.getString(R.string.nc_common_error_sorry))
        }
    }

    private fun clearIntentAction() {
        intent.action = ""
    }

    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun collectDataFromIntent() {
        filesToShare = ArrayList()
        textToPaste = ""
        if (!isShare(intent)) return
        try {
            // ShareActivity only passes the text of a shared text on, without its files, see ShareListIntentFactory
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (sharedText != null) {
                textToPaste = sharedText
            } else {
                extractFilesFromClipData()
            }
            if (filesToShare!!.isEmpty() && textToPaste!!.isEmpty()) {
                logger.e(TAG, "failed to get data from intent")
                showSnackbar(context.resources.getString(R.string.nc_common_error_sorry))
            }
        } catch (e: Exception) {
            logger.e(TAG, "Something went wrong when extracting data from intent", e)
            showSnackbar(context.resources.getString(R.string.nc_common_error_sorry))
        }
    }

    private fun extractFilesFromClipData() {
        val clipData = intent.clipData
        if (clipData != null) {
            for (i in 0 until clipData.itemCount) {
                val item = clipData.getItemAt(i)
                // all files, so none of the copies ShareActivity made is left behind, and the first text
                when {
                    item.uri != null -> addFileToShareIfTrusted(item.uri)
                    item.text != null -> if (textToPaste!!.isEmpty()) textToPaste = item.text.toString()
                    else -> Log.w(TAG, "datatype not yet implemented for share-to")
                }
            }
        } else {
            addFileToShareIfTrusted(intent.data)
        }
    }

    private fun addFileToShareIfTrusted(uri: Uri?) {
        if (FileUtils.isTrustedShareUri(uri, this)) {
            filesToShare!!.add(uri.toString())
        } else {
            Log.w(TAG, "Rejecting untrusted uri from share intent.")
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        when (requestCode) {
            REQUEST_POST_NOTIFICATIONS_PERMISSION -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    Log.d(TAG, "Notification permission was granted")

                    if (!PowerManagerUtils().isIgnoringBatteryOptimizations() &&
                        ClosedInterfaceImpl().isGooglePlayServicesAvailable
                    ) {
                        val dialogText = String.format(
                            context.resources.getString(R.string.nc_ignore_battery_optimization_dialog_text),
                            context.resources.getString(R.string.nc_app_name)
                        )

                        val dialogBuilder = MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.nc_ignore_battery_optimization_dialog_title)
                            .setMessage(dialogText)
                            .setPositiveButton(R.string.nc_ok) { _, _ ->
                                startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                )
                            }
                            .setNegativeButton(R.string.nc_common_dismiss, null)
                        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
                        val dialog = dialogBuilder.show()
                        viewThemeUtils.platform.colorTextButtons(
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
                            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                        )
                    }
                } else {
                    Log.d(
                        TAG,
                        "Notification permission is denied. Either because user denied it when being asked. " +
                            "Or permission is already denied and android decided to not offer the dialog."
                    )
                }
                checkLocalNetworkPermission()
            }
        }
    }

    private fun shouldShowNotificationWarning(): Boolean {
        fun shouldShowWarningIfDateTooOld(date1: Long): Boolean {
            val currentTimeMillis = System.currentTimeMillis()
            val differenceMillis = currentTimeMillis - date1
            val daysForWarningInMillis = TimeUnit.DAYS.toMillis(DAYS_FOR_NOTIFICATION_WARNING)
            return differenceMillis > daysForWarningInMillis
        }

        fun shouldShowNotificationWarningByUserChoice(): Boolean {
            if (appPreferences.showRegularNotificationWarning) {
                val lastWarningDate = appPreferences.getNotificationWarningLastPostponedDate()
                return if (lastWarningDate == NOTIFICATION_WARNING_DATE_NOT_SET) {
                    true
                } else {
                    shouldShowWarningIfDateTooOld(lastWarningDate)
                }
            } else {
                return false
            }
        }

        val notificationPermissionNotGranted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !platformPermissionUtil.isPostNotificationsPermissionGranted()
        val batteryOptimizationNotIgnored = !PowerManagerUtils().isIgnoringBatteryOptimizations()
        val fullScreenIntentNotGranted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            !getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

        val messagesChannelNotEnabled = !NotificationUtils.isMessagesNotificationChannelEnabled(this)
        val callsChannelNotEnabled = !NotificationUtils.isCallsNotificationChannelEnabled(this)

        val serverNotificationAppInstalled =
            currentUser.capabilities?.notificationsCapability?.features?.isNotEmpty() == true

        val settingsOfUserAreWrong = notificationPermissionNotGranted ||
            batteryOptimizationNotIgnored ||
            fullScreenIntentNotGranted ||
            messagesChannelNotEnabled ||
            callsChannelNotEnabled ||
            !serverNotificationAppInstalled

        return settingsOfUserAreWrong &&
            shouldShowNotificationWarningByUserChoice() &&
            ClosedInterfaceImpl().isGooglePlayServicesAvailable
    }

    fun isOneToOneConversation() =
        selectedConversation != null &&
            selectedConversation?.type != null &&
            selectedConversation?.type == ConversationEnums.ConversationType.ROOM_TYPE_ONE_TO_ONE_CALL

    private fun getIntentForCall(isVoiceOnlyCall: Boolean, callWithoutNotification: Boolean): Intent? {
        selectedConversation?.let {
            val pp = ParticipantPermissions(currentUser.capabilities?.spreedCapability, it)

            val bundle = Bundle()
            bundle.putString(KEY_ROOM_TOKEN, it.token)
            bundle.putLong(KEY_INTERNAL_USER_ID, currentUser.id!!)
            bundle.putString(BundleKeys.KEY_CONVERSATION_PASSWORD, "")
            bundle.putString(BundleKeys.KEY_MODIFIED_BASE_URL, currentUser.baseUrl!!)
            bundle.putString(KEY_CONVERSATION_NAME, it.displayName)
            bundle.putInt(KEY_RECORDING_STATE, it.callRecording)
            bundle.putBoolean(KEY_IS_MODERATOR, ConversationUtils.isParticipantOwnerOrModerator(it))
            bundle.putBoolean(
                BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_AUDIO,
                pp.canPublishAudio()
            )
            bundle.putBoolean(BundleKeys.KEY_ROOM_ONE_TO_ONE, isOneToOneConversation())
            bundle.putBoolean(
                BundleKeys.KEY_PARTICIPANT_PERMISSION_CAN_PUBLISH_VIDEO,
                pp.canPublishVideo()
            )

            if (isVoiceOnlyCall) {
                bundle.putBoolean(KEY_CALL_VOICE_ONLY, true)
            }
            if (callWithoutNotification) {
                bundle.putBoolean(BundleKeys.KEY_CALL_WITHOUT_NOTIFICATION, true)
            }

            if (it.objectType == ConversationEnums.ObjectType.ROOM) {
                bundle.putBoolean(KEY_IS_BREAKOUT_ROOM, true)
            }

            val callIntent = Intent(this, CallActivity::class.java)
            callIntent.putExtras(bundle)
            return callIntent
        }

        return null
    }

    private fun startACall(isVoiceOnlyCall: Boolean, callWithoutNotification: Boolean) {
        selectedConversation?.let {
            val bundle = Bundle()
            bundle.putString(KEY_SHARED_TEXT, textToPaste)
            if (selectedMessageId != null) {
                bundle.putString(BundleKeys.KEY_MESSAGE_ID, selectedMessageId)
                selectedMessageId = null
            }

            val chatIntent = ChatActivity.createIntent(context, currentUser.id!!, it.token, bundle)

            val pp = ParticipantPermissions(currentUser.capabilities?.spreedCapability, it)
            if (!pp.canStartCall() && selectedConversation?.hasCall == false) {
                Log.e(TAG, "Error starting call from conversations list: call is forbidden")
            } else {
                ApplicationWideCurrentRoomHolder.getInstance().isDialing = true
                val callIntent = getIntentForCall(isVoiceOnlyCall, callWithoutNotification)
                if (callIntent != null) {
                    startActivities(arrayOf(chatIntent, callIntent))
                }
            }
        }
    }

    /** Opens the selected conversation, returning false if it can't be opened during the current call. */
    private fun openConversation(textToPaste: String? = "", messagesToSend: ArrayList<String>? = null): Boolean {
        if (CallActivity.active &&
            !ApplicationWideCurrentRoomHolder.getInstance().isCurrentRoom(selectedConversation!!.token, currentUser.id)
        ) {
            showSnackbar(context.getString(R.string.restrict_join_other_room_while_call))
            return false
        }

        val bundle = Bundle()
        bundle.putString(KEY_SHARED_TEXT, textToPaste)
        if (!messagesToSend.isNullOrEmpty()) {
            bundle.putStringArrayList(BundleKeys.KEY_SHARED_MSG_TEXTS, messagesToSend)
        }
        if (!filesToShare.isNullOrEmpty()) {
            bundle.putStringArrayList(BundleKeys.KEY_SHARED_FILE_PATHS, filesToShare)
        }
        if (selectedMessageId != null) {
            bundle.putString(BundleKeys.KEY_MESSAGE_ID, selectedMessageId)
            selectedMessageId = null
        }

        if (isShare(intent)) {
            openSharedConversationInAppTask(bundle)
        } else {
            startActivity(ChatActivity.createIntent(context, currentUser.id!!, selectedConversation!!.token, bundle))
        }

        clearIntentAction()
        return true
    }

    /**
     * Opens the chat with the content shared by another app, given in [extras], in the task of the app, and closes
     * this list. Back from the chat opens the list of its account, see ChatActivity.
     *
     * The share sheet starts a share in a task of its own (see [ShareActivity]), which is removed then.
     */
    private fun openSharedConversationInAppTask(extras: Bundle) {
        val chatIntent = ChatActivity.createIntent(context, currentUser.id!!, selectedConversation!!.token, extras)
        // in the task of the app: a plain start could land in the task of this share instead
        AppTasks.openChatInAppTask(this, chatIntent)
        isSharePassedOn = true
        if (isTaskRoot) finishAndRemoveTask() else finish()
    }

    @Subscribe(sticky = true, threadMode = ThreadMode.BACKGROUND)
    fun onMessageEvent(eventStatus: EventStatus) {
        if (eventStatus.userId == currentUser.id) {
            when (eventStatus.eventType) {
                EventStatus.EventType.CONVERSATION_UPDATE -> if (eventStatus.isAllGood && !isRefreshingState.value) {
                    fetchRooms()
                }

                else -> {}
            }
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onMessageEvent(conversationsListFetchDataEvent: ConversationsListFetchDataEvent?) {
        fetchRooms()
        conversationsListViewModel.clearSelectedConversationForOpsWithDelay(BOTTOM_SHEET_DELAY)
    }

    private fun handleConversationOpsAction(action: ConversationOpsAction, conversation: ConversationModel) {
        when (action) {
            is ConversationOpsAction.AddToFavorites -> addConversationToFavorites(conversation)
            is ConversationOpsAction.RemoveFromFavorites -> removeConversationFromFavorites(conversation)
            is ConversationOpsAction.MarkAsRead -> markConversationAsRead(conversation)
            is ConversationOpsAction.MarkAsUnread -> markConversationAsUnread(conversation)
            is ConversationOpsAction.ShareLink -> shareConversationLink(conversation)
            is ConversationOpsAction.Rename -> renameConversation(conversation)
            is ConversationOpsAction.ToggleArchive -> handleArchiving(conversation)
            is ConversationOpsAction.AddToHomeScreen -> addConversationToHomeScreen(conversation)
            is ConversationOpsAction.Leave -> showLeaveConversationSnackbar(conversation)
            is ConversationOpsAction.Delete -> showDeleteConversationDialog(conversation)
            is ConversationOpsAction.ManageTags -> conversationTagsViewModel.setConversationForTagAssignment(
                conversation
            )
        }
    }

    private fun shareConversationLink(conversation: ConversationModel) {
        val canGeneratePrettyURL = CapabilitiesUtil.canGeneratePrettyURL(currentUser)
        ShareUtils.shareConversationLink(
            this,
            currentUser.baseUrl,
            conversation.token,
            canGeneratePrettyURL
        )
    }

    private fun addConversationToHomeScreen(conversation: ConversationModel) {
        val success = ShortcutManagerHelper.requestPinShortcut(this, conversation, currentUser)
        if (success) {
            showSnackbar(resources.getString(R.string.nc_shortcut_created))
        } else {
            logger.e(TAG, "failed to pin conversation shortcut to home screen")
            showSnackbar(resources.getString(R.string.nc_common_error_sorry))
        }
    }

    @Suppress("Detekt.TooGenericExceptionCaught", "TooGenericExceptionCaught")
    private fun handleArchiving(conversation: ConversationModel) {
        conversationsListViewModel.toggleConversationArchive(conversation)
    }
    private fun addConversationToFavorites(conversation: ConversationModel) {
        conversationsListViewModel.addConversationToFavorites(conversation)
    }

    private fun removeConversationFromFavorites(conversation: ConversationModel) {
        conversationsListViewModel.removeConversationFromFavorites(conversation)
    }

    private fun markConversationAsUnread(conversation: ConversationModel) {
        conversationsListViewModel.markConversationAsUnread(conversation)
    }

    private fun markConversationAsRead(conversation: ConversationModel) {
        conversationsListViewModel.markConversationAsRead(conversation)
    }

    private fun renameConversation(conversation: ConversationModel) {
        if (!TextUtils.isEmpty(conversation.token)) {
            RenameConversationDialogFragment
                .newInstance(currentUser, conversation.token!!, conversation.displayName!!)
                .show(supportFragmentManager, RenameConversationDialogFragment::class.simpleName)
        }
    }

    /**
     * Rather than blocking with a confirmation dialog, hide the conversation immediately and offer
     * an "Undo" snackbar. The actual leave-conversation network call is deferred until the snackbar
     * goes away without being undone, so a room only needs to be rejoined if the user missed the
     * undo window.
     */
    @SuppressLint("StringFormatInvalid")
    private fun showLeaveConversationSnackbar(conversation: ConversationModel) {
        val token = conversation.token ?: return
        conversationsListViewModel.markConversationPendingRemoval(token)
        lifecycleScope.launch {
            val result = snackbarHostState.showSnackbar(
                message = String.format(resources.getString(R.string.left_conversation), conversation.displayName),
                actionLabel = getString(R.string.nc_undo),
                duration = SnackbarDuration.Long
            )
            when (result) {
                SnackbarResult.ActionPerformed -> conversationsListViewModel.clearConversationPendingRemoval(token)
                SnackbarResult.Dismissed -> leaveConversation(conversation)
            }
        }
    }

    private fun leaveConversation(conversation: ConversationModel) {
        val token = conversation.token ?: return
        val data = Data.Builder()
            .putString(KEY_ROOM_TOKEN, token)
            .putLong(KEY_INTERNAL_USER_ID, currentUser.id!!)
            .build()
        val worker = OneTimeWorkRequest.Builder(LeaveConversationWorker::class.java)
            .setInputData(data)
            .setExpeditedIfSupported()
            .build()
        WorkManager.getInstance().enqueue(worker)
        WorkManager.getInstance(this).getWorkInfoByIdLiveData(worker.id).observeForever { workInfo ->
            when (workInfo?.state) {
                WorkInfo.State.SUCCEEDED -> {
                    currentUser.id?.let { userId ->
                        ShortcutManagerHelper.disableConversationShortcut(
                            this,
                            token,
                            userId,
                            resources.getString(R.string.nc_shortcut_conversation_deleted)
                        )
                    }
                    conversationsListViewModel.onConversationRemoved(currentUser, token)
                }
                WorkInfo.State.FAILED -> {
                    logger.e(TAG, "LeaveConversationWorker failed for token $token")
                    conversationsListViewModel.clearConversationPendingRemoval(token)
                    showSnackbar(resources.getString(R.string.nc_common_error_sorry))
                }
                else -> {}
            }
        }
    }

    fun showDeleteConversationDialog(conversation: ConversationModel) {
        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setIcon(
                viewThemeUtils.dialog
                    .colorMaterialAlertDialogIcon(context, R.drawable.ic_delete_black_24dp)
            )
            .setTitle(R.string.nc_delete_call)
            .setMessage(R.string.nc_delete_conversation_more)
            .setPositiveButton(R.string.nc_delete) { _, _ ->
                conversation.token?.let { conversationsListViewModel.markConversationPendingRemoval(it) }
                deleteConversation(conversation)
            }
            .setNegativeButton(R.string.nc_cancel) { _, _ ->
            }

        viewThemeUtils.dialog
            .colorMaterialAlertDialogBackground(this, dialogBuilder)
        val dialog = dialogBuilder.show()
        viewThemeUtils.platform.colorTextButtons(
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        )
    }

    fun showStartCallDialog() {
        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setIcon(viewThemeUtils.dialog.colorMaterialAlertDialogIcon(context, R.drawable.ic_call_black_24dp))
            .setTitle(R.string.join_call)
            .setPositiveButton(R.string.video_call) { _, _ ->
                startACall(isVoiceOnlyCall = false, callWithoutNotification = false)
            }
            .setNegativeButton(R.string.audio_call) { _, _ ->
                startACall(isVoiceOnlyCall = true, callWithoutNotification = false)
            }
            .setNeutralButton(R.string.nc_cancel) { _, _ -> }

        viewThemeUtils.dialog
            .colorMaterialAlertDialogBackground(this, dialogBuilder)
        val dialog = dialogBuilder.show()
        viewThemeUtils.platform.colorTextButtons(
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE),
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        )
    }

    /**
     * The server rejected the credentials of the account, which it also does once it requested a wipe of it. So the
     * account is wiped if so, and otherwise the user can reauthorize or remove it.
     */
    private fun handleUnauthorized() {
        if (isRemovingAccount || unauthorizedHandling?.isActive == true || unauthorizedDialog?.isShowing == true) {
            return
        }

        unauthorizedHandling = lifecycleScope.launch {
            val isWipeRequested = !isWipeChecked && remoteWipeHandler.isWipeRequested(currentUser)
            isWipeChecked = true
            if (isWipeRequested) {
                removeAccountAndRestartApp(wipeToken = currentUser.token)
            } else {
                showUnauthorizedDialog()
            }
        }
    }

    private fun showUnauthorizedDialog() {
        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setIcon(
                viewThemeUtils.dialog.colorMaterialAlertDialogIcon(
                    context,
                    R.drawable.ic_delete_black_24dp
                )
            )
            .setTitle(R.string.nc_dialog_invalid_password)
            .setMessage(R.string.nc_dialog_reauth_or_delete)
            .setCancelable(false)
            .setPositiveButton(R.string.nc_settings_remove_account) { _, _ ->
                removeAccountAndRestartApp()
            }
            .setNegativeButton(R.string.nc_settings_reauthorize) { _, _ ->
                val intent = Intent(context, BrowserLoginActivity::class.java)
                val bundle = Bundle()
                bundle.putString(BundleKeys.KEY_BASE_URL, currentUser.baseUrl!!)
                bundle.putBoolean(BundleKeys.KEY_REAUTHORIZE_ACCOUNT, true)
                bundle.putLong(KEY_INTERNAL_USER_ID, currentUser.id!!)
                intent.putExtras(bundle)
                startActivity(intent)
            }

        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
        val dialog = dialogBuilder.show()
        unauthorizedDialog = dialog
        viewThemeUtils.platform.colorTextButtons(
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        )
    }

    /**
     * Removes the account of this list and restarts the app once it is removed. With [wipeToken], the account is
     * removed because its server requested a wipe, which is reported to the server with that token afterwards.
     */
    private fun removeAccountAndRestartApp(wipeToken: String? = null) {
        isRemovingAccount = true
        lifecycleScope.launch {
            val accountRemovalWork = OneTimeWorkRequest.Builder(AccountRemovalWorker::class.java)
                .setExpeditedIfSupported()
                .build()
            try {
                userManager.scheduleUserForDeletionWithId(currentUser.id!!)
                val removal = WorkManager.getInstance(applicationContext).beginWith(accountRemovalWork)
                if (wipeToken == null) {
                    removal.enqueue()
                } else {
                    removal.then(RemoteWipeSuccessWorker.workRequest(currentUser.baseUrl!!, wipeToken)).enqueue()
                }
            } catch (e: SQLException) {
                showAccountRemovalFailed(e)
                return@launch
            } catch (e: IllegalStateException) {
                showAccountRemovalFailed(e)
                return@launch
            }

            WorkManager.getInstance(context).getWorkInfoByIdLiveData(accountRemovalWork.id)
                .observeForever { workInfo: WorkInfo? ->

                    when (workInfo?.state) {
                        WorkInfo.State.SUCCEEDED -> {
                            val text = if (wipeToken == null) {
                                String.format(
                                    context.resources.getString(R.string.nc_deleted_user),
                                    currentUser.displayName
                                )
                            } else {
                                context.resources.getString(R.string.nc_remote_wipe_logged_out)
                            }
                            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
                            restartApp()
                        }

                        WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                            isRemovingAccount = false
                            logger.e(TAG, "something went wrong when deleting user with id " + currentUser.userId)

                            Toast.makeText(
                                context,
                                context.resources.getString(R.string.nc_common_error_sorry),
                                Toast.LENGTH_LONG
                            ).show()
                            restartApp()
                        }

                        else -> {}
                    }
                }
        }
    }

    private fun showAccountRemovalFailed(e: Exception) {
        isRemovingAccount = false
        logger.e(TAG, "Failed to remove user with id " + currentUser.userId, e)
        Toast.makeText(context, R.string.nc_common_error_sorry, Toast.LENGTH_LONG).show()
    }

    private fun restartApp() {
        startActivity(AppTasks.createRestartIntent(context))
    }

    private fun showOutdatedClientDialog() {
        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setIcon(
                viewThemeUtils.dialog.colorMaterialAlertDialogIcon(
                    context,
                    R.drawable.ic_info_white_24dp
                )
            )
            .setTitle(R.string.nc_dialog_outdated_client)
            .setMessage(R.string.nc_dialog_outdated_client_description)
            .setCancelable(false)
            .setPositiveButton(R.string.nc_dialog_outdated_client_option_update) { _, _ ->
                try {
                    startActivity(
                        Intent(Intent.ACTION_VIEW, (CLIENT_UPGRADE_MARKET_LINK + packageName).toUri())
                    )
                } catch (e: ActivityNotFoundException) {
                    logger.w(TAG, "Play Store app not found, falling back to browser link", e)
                    startActivity(
                        Intent(Intent.ACTION_VIEW, (CLIENT_UPGRADE_GPLAY_LINK + packageName).toUri())
                    )
                }
            }

        if (resources!!.getBoolean(R.bool.multiaccount_support) && runBlocking { userManager.getUsers() }.size > 1) {
            dialogBuilder.setNegativeButton(R.string.nc_switch_account) { _, _ ->
                showChooseAccountDialog()
            }
        }

        if (resources!!.getBoolean(R.bool.multiaccount_support)) {
            dialogBuilder.setNeutralButton(R.string.nc_account_chooser_add_account) { _, _ ->
                val intent = Intent(this, ServerSelectionActivity::class.java)
                intent.putExtra(ADD_ADDITIONAL_ACCOUNT, true)
                startActivity(intent)
            }
        }

        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
        val dialog = dialogBuilder.show()
        viewThemeUtils.platform.colorTextButtons(
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE),
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        )
    }

    private fun isMaintenanceMode(httpException: HttpException): Boolean =
        ServerConnectionInterceptor.isMaintenanceMode(httpException.code(), httpException.response()?.headers())

    private fun showServerEOLDialog() {
        val dialogBuilder = MaterialAlertDialogBuilder(this)
            .setIcon(viewThemeUtils.dialog.colorMaterialAlertDialogIcon(context, R.drawable.ic_warning_white))
            .setTitle(R.string.nc_settings_server_eol_title)
            .setMessage(R.string.nc_settings_server_eol)
            .setCancelable(false)
            .setPositiveButton(R.string.nc_settings_remove_account) { _, _ ->
                removeAccountAndRestartApp()
            }

        if (resources!!.getBoolean(R.bool.multiaccount_support) && runBlocking { userManager.getUsers() }.size > 1) {
            dialogBuilder.setNegativeButton(R.string.nc_switch_account) { _, _ ->
                showChooseAccountDialog()
            }
        }

        if (resources!!.getBoolean(R.bool.multiaccount_support)) {
            dialogBuilder.setNeutralButton(R.string.nc_account_chooser_add_account) { _, _ ->
                val intent = Intent(this, ServerSelectionActivity::class.java)
                intent.putExtra(ADD_ADDITIONAL_ACCOUNT, true)
                startActivity(intent)
            }
        }

        viewThemeUtils.dialog.colorMaterialAlertDialogBackground(this, dialogBuilder)
        val dialog = dialogBuilder.show()
        viewThemeUtils.platform.colorTextButtons(
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE),
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        )
    }

    private fun deleteConversation(conversation: ConversationModel) {
        val data = Data.Builder()
        data.putLong(
            KEY_INTERNAL_USER_ID,
            currentUser.id!!
        )
        data.putString(KEY_ROOM_TOKEN, conversation.token)

        val deleteConversationWorker =
            OneTimeWorkRequest.Builder(DeleteConversationWorker::class.java)
                .setInputData(data.build())
                .setExpeditedIfSupported()
                .build()
        WorkManager.getInstance().enqueue(deleteConversationWorker)

        WorkManager.getInstance(context).getWorkInfoByIdLiveData(deleteConversationWorker.id)
            .observeForever { workInfo: WorkInfo? ->
                when (workInfo?.state) {
                    WorkInfo.State.SUCCEEDED -> {
                        currentUser.id?.let { userId ->
                            ShortcutManagerHelper.disableConversationShortcut(
                                context,
                                conversation.token,
                                userId,
                                context.resources.getString(R.string.nc_shortcut_conversation_deleted)
                            )
                        }
                        // the worker only deletes the room on the server, so the entry has to stay
                        // hidden until the full sync that drops it locally has landed
                        conversation.token?.let { conversationsListViewModel.onConversationRemoved(currentUser, it) }
                        showSnackbar(
                            String.format(
                                context.resources.getString(R.string.deleted_conversation),
                                conversation.displayName
                            )
                        )
                    }

                    WorkInfo.State.FAILED -> {
                        logger.e(TAG, "DeleteConversationWorker failed for token ${conversation.token}")
                        conversation.token?.let { conversationsListViewModel.clearConversationPendingRemoval(it) }
                        showSnackbar(context.resources.getString(R.string.nc_common_error_sorry))
                    }

                    WorkInfo.State.CANCELLED -> {
                        // nothing was deleted, so the entry must not stay hidden
                        conversation.token?.let { conversationsListViewModel.clearConversationPendingRemoval(it) }
                    }

                    else -> {
                    }
                }
            }
    }

    fun openFollowedThreadsOverview() {
        val threadsUrl = ApiUtils.getUrlForSubscribedThreads(
            version = 1,
            baseUrl = currentUser.baseUrl
        )

        val bundle = Bundle()
        bundle.putString(ThreadsOverviewActivity.KEY_APPBAR_TITLE, getString(R.string.threads))
        bundle.putString(ThreadsOverviewActivity.KEY_THREADS_SOURCE_URL, threadsUrl)
        val threadsOverviewIntent = Intent(context, ThreadsOverviewActivity::class.java)
        threadsOverviewIntent.putExtras(bundle)
        threadsOverviewIntent.putExtra(KEY_INTERNAL_USER_ID, currentUser.id)
        startActivity(threadsOverviewIntent)
    }

    companion object {
        private val TAG = ConversationsListActivity::class.java.simpleName

        // once per process, after they could be updated: the shortcuts of earlier versions don't change while the app
        // runs
        private var areShortcutsOfEarlierVersionsUpdated = false

        // once per process, not per list: the app starts lists also in further tasks, e.g. for a notification, a
        // share or another account
        private var isAppStartSetUpDone = false

        /**
         * Creates an intent for this activity through its non-exported alias, so that it takes the account
         * [BundleKeys.KEY_INTERNAL_USER_ID] and the conversation [BundleKeys.KEY_ROOM_TOKEN] from it.
         */
        fun createIntent(context: Context): Intent =
            InternalEntryPoint.createIntent(context, ConversationsListActivity::class.java)

        /**
         * Creates an intent that shows the conversation list of the account with the internal id [userId].
         * A conversation list already in the task is recreated for that account and all screens above it are
         * closed, so no screen of a previously shown account stays in the back stack.
         *
         * FLAG_ACTIVITY_NEW_TASK must not be used here: activities have an empty task affinity, so it would start
         * a second task instead of reusing the current one.
         */
        fun createAccountSwitchIntent(context: Context, userId: Long): Intent =
            createIntent(context).apply {
                putExtra(KEY_INTERNAL_USER_ID, userId)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }

        /**
         * Creates an intent that switches the conversation list in the task, shown or below the screen that starts
         * it, to the account [userId]: the list closes the screens above it and starts the list of that account in
         * its place, see [relaunchForAccount]. Unlike [createAccountSwitchIntent], the list at the root of the task
         * isn't replaced by a new one, which Android shows with the color of the splash screen.
         */
        fun createInPlaceAccountSwitchIntent(context: Context, userId: Long): Intent =
            createAccountSwitchIntent(context, userId).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)

        /**
         * The intents that open [screen] of the account [userId] from outside the app, e.g. from a notification, as a
         * new back stack in the task of the app, with the conversation list of the account below [screen]. Only
         * [screen] is created, and the list when going back, so [screen] removes the tasks of the app that are only
         * left in the recents, see [BundleKeys.KEY_TOP_OF_NEW_BACK_STACK].
         */
        fun createBackStack(context: Context, userId: Long, screen: Intent): Array<Intent> =
            arrayOf(
                createAccountSwitchIntent(context, userId),
                screen.putExtra(BundleKeys.KEY_TOP_OF_NEW_BACK_STACK, true)
            )

        /** Like [createBackStack], for the chat [roomToken] of [userId] with [extras]. */
        fun createChatBackStack(
            context: Context,
            userId: Long,
            roomToken: String,
            extras: Bundle? = null
        ): Array<Intent> {
            val chatIntent = ChatActivity.createIntent(context, userId, roomToken, extras)
            return createBackStack(context, userId, chatIntent)
        }

        /**
         * Removes the extras that only the app itself may set, the account, the conversation to open and a message to
         * forward with the conversation it came from, from an intent that was not started through its
         * [InternalEntryPoint]. The activity is exported, so it could come from any app.
         */
        @VisibleForTesting
        internal fun removeExtrasOfApp(intent: Intent) {
            if (!InternalEntryPoint.isStartedThrough(intent, ConversationsListActivity::class.java)) {
                intent.removeExtra(KEY_INTERNAL_USER_ID)
                intent.removeExtra(KEY_ROOM_TOKEN)
                intent.removeExtra(KEY_FORWARD_MSG_FLAG)
                intent.removeExtra(KEY_FORWARD_MSG_TEXT)
                intent.removeExtra(KEY_FORWARD_MSG_TEXTS)
                intent.removeExtra(KEY_FORWARD_HIDE_SOURCE_ROOM)
            }
        }

        /**
         * The new [intent], whose extras of the app were removed, as the app itself started it for the account
         * [userId]: kept for a recreation of the activity, which would otherwise remove the account again. The uri of
         * a VIEW intent of another app is removed, as the list would take it as a deep link of the app: one that is
         * shown is a task relaunched from the recents, whose link was taken already, see [isViewOfOtherApp].
         */
        @VisibleForTesting
        internal fun intentOfAccount(context: Context, intent: Intent, userId: Long?): Intent {
            val isOfOtherApp = !InternalEntryPoint.isStartedThrough(intent, ConversationsListActivity::class.java)
            return Intent(intent)
                .setClassName(context, InternalEntryPoint.nameOf(ConversationsListActivity::class.java))
                .apply {
                    if (isOfOtherApp && action == Intent.ACTION_VIEW) setDataAndType(null, type)
                    userId?.let { putExtra(KEY_INTERNAL_USER_ID, it) }
                }
        }

        /**
         * Whether [intent] is a VIEW intent of another app with a uri, e.g. of a pinned shortcut that targets the
         * launcher activity, which is taken through [DeepLinkActivity]. Not when a task is relaunched from the recents
         * with the intent it was started with, whose link was taken already: before Android 10, that intent names the
         * target of the alias it was started through, so a task of a deep link that DeepLinkActivity passed on would
         * look like one of another app, and passing it on again would route its link again.
         */
        @VisibleForTesting
        internal fun isViewOfOtherApp(intent: Intent): Boolean =
            !InternalEntryPoint.isStartedThrough(intent, ConversationsListActivity::class.java) &&
                intent.action == Intent.ACTION_VIEW &&
                intent.data != null &&
                !AppTasks.isRelaunchedFromRecents(intent)

        /** Whether [intent] shares content of another app, which is taken through [ShareActivity]. */
        @VisibleForTesting
        internal fun isShareOfOtherApp(intent: Intent): Boolean =
            !InternalEntryPoint.isStartedThrough(intent, ConversationsListActivity::class.java) && isShare(intent)

        private fun isShare(intent: Intent): Boolean =
            Intent.ACTION_SEND == intent.action || Intent.ACTION_SEND_MULTIPLE == intent.action

        private const val FOREGROUND_REFRESH_INTERVAL_MILLIS = 30_000L
        const val BOTTOM_SHEET_DELAY: Long = 2500
        const val SEARCH_DEBOUNCE_INTERVAL_MS = 300
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_CLIENT_UPGRADE_REQUIRED = 426
        const val CLIENT_UPGRADE_MARKET_LINK = "market://details?id="
        const val CLIENT_UPGRADE_GPLAY_LINK = "https://play.google.com/store/apps/details?id="
        const val HTTP_SERVICE_UNAVAILABLE = 503
        const val REQUEST_POST_NOTIFICATIONS_PERMISSION = 111
        const val DAYS_FOR_NOTIFICATION_WARNING = 5L
        const val NOTIFICATION_WARNING_DATE_NOT_SET = 0L
        const val ROOM_TYPE_ONE_ONE = "1"
        private const val NOTE_TO_SELF_SHORTCUT_ID = "NOTE_TO_SELF_SHORTCUT_ID"
        private const val KEY_ACCOUNT_DIALOG_VISIBLE = "account_dialog_visible"
        private const val KEY_PENDING_SHORTCUT_TOKEN = "pending_shortcut_token"
    }
}
