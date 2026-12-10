/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Sowjanya Kota <sowjanya.kch@gmail.com>
 * SPDX-FileCopyrightText: 2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.nextcloud.talk.contacts

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.core.os.BundleCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import autodagger.AutoInjector
import com.nextcloud.talk.activities.BaseActivity
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.chat.ChatActivity
import com.nextcloud.talk.components.ColoredStatusBar
import com.nextcloud.talk.contacts.CompanionClass.Companion.KEY_HIDE_ALREADY_EXISTING_PARTICIPANTS
import com.nextcloud.talk.contacts.CompanionClass.Companion.KEY_PICKED_PARTICIPANTS
import com.nextcloud.talk.contacts.CompanionClass.Companion.KEY_SELECTED_PARTICIPANTS
import com.nextcloud.talk.dagger.modules.assistedViewModels
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.extensions.getParcelableArrayListExtraProvider
import com.nextcloud.talk.models.json.autocomplete.AutocompleteUserDto
import com.nextcloud.talk.utils.bundle.BundleKeys
import kotlinx.coroutines.launch
import javax.inject.Inject

@AutoInjector(NextcloudTalkApplication::class)
class ContactsActivity : BaseActivity() {

    @Inject
    lateinit var viewModelFactory: ContactsViewModel.Factory

    private lateinit var user: User

    private val contactsViewModel: ContactsViewModel by assistedViewModels { viewModelFactory.build(user) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NextcloudTalkApplication.sharedApplication!!.componentApplication.inject(this)
        user = setUpBoundUserOrFinish() ?: return
        contactsViewModel.start(
            ContactsViewModel.ContactsConfig(
                isAddParticipants = intent.getBooleanExtra(BundleKeys.KEY_ADD_PARTICIPANTS, false),
                onlyLocal = intent.getBooleanExtra(BundleKeys.KEY_ONLY_LOCAL_PARTICIPANTS, false),
                participants = intent.getParcelableArrayListExtraProvider<AutocompleteUserDto>(
                    KEY_SELECTED_PARTICIPANTS
                ).orEmpty(),
                hideParticipants = intent.getBooleanExtra(KEY_HIDE_ALREADY_EXISTING_PARTICIPANTS, false),
                restoredSelection = savedInstanceState?.let {
                    BundleCompat.getParcelableArrayList(it, KEY_PICKED_PARTICIPANTS, AutocompleteUserDto::class.java)
                }
            )
        )
        observeCreatedRoom()
        setContent {
            val colorScheme = viewThemeUtils.getColorScheme(this)
            MaterialTheme(
                colorScheme = colorScheme
            ) {
                ColoredStatusBar()
                ContactsScreen(
                    contactsViewModel = contactsViewModel,
                    onConfirmSelection = ::finishWithSelection,
                    onDiscardSelection = ::finish
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelableArrayList(
            KEY_PICKED_PARTICIPANTS,
            ArrayList(contactsViewModel.selectedParticipants.value)
        )
    }

    private fun finishWithSelection() {
        val resultIntent = Intent().apply {
            putParcelableArrayListExtra(KEY_SELECTED_PARTICIPANTS, ArrayList(contactsViewModel.participantsResult()))
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    private fun observeCreatedRoom() {
        lifecycleScope.launch {
            // Only while visible: a conversation created meanwhile is still opened when the screen is started again.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                contactsViewModel.roomViewState.collect { state ->
                    if (state is ContactsViewModel.RoomUiState.Success) {
                        state.conversation?.token?.let { token ->
                            val chatIntent = ChatActivity.createIntent(this@ContactsActivity, state.userId, token)
                            chatIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            startActivity(chatIntent)
                        }
                        contactsViewModel.clearRoomState()
                    }
                }
            }
        }
    }
}

class CompanionClass {
    companion object {
        internal val TAG = ContactsActivity::class.simpleName
        internal const val ROOM_TYPE_ONE_ONE = "1"
        const val KEY_HIDE_ALREADY_EXISTING_PARTICIPANTS: String = "KEY_HIDE_ALREADY_EXISTING_PARTICIPANTS"
        const val KEY_SELECTED_PARTICIPANTS: String = "selectedParticipants"
        internal const val KEY_PICKED_PARTICIPANTS: String = "pickedParticipants"
    }
}
