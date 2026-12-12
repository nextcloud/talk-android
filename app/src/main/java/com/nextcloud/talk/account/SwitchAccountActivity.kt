/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2017-2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.account

import android.accounts.Account
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import autodagger.AutoInjector
import com.nextcloud.talk.R
import com.nextcloud.talk.activities.BaseActivity
import com.nextcloud.talk.adapters.items.AdvancedUserItem
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.application.NextcloudTalkApplication.Companion.sharedApplication
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.databinding.ActivitySwitchAccountBinding
import com.nextcloud.talk.models.ImportAccount
import com.nextcloud.talk.models.json.participants.ParticipantDto
import com.nextcloud.talk.conversationlist.ConversationsListActivity
import com.nextcloud.talk.conversationlist.DirectShareHelper
import com.nextcloud.talk.utils.AccountUtils.findAvailableAccountsOnDevice
import com.nextcloud.talk.utils.AccountUtils.getInformationFromAccount
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_BASE_URL
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_IS_ACCOUNT_IMPORT
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_TOKEN
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_USERNAME
import kotlinx.coroutines.launch
import java.net.CookieManager
import javax.inject.Inject

/**
 * Parts related to account import were either copied from or inspired by the great work done by David Luhmer at:
 * https://github.com/nextcloud/ownCloud-Account-Importer
 */
@AutoInjector(NextcloudTalkApplication::class)
class SwitchAccountActivity : BaseActivity() {

    override val showsStatusBanner: Boolean
        get() = false
    private lateinit var binding: ActivitySwitchAccountBinding

    @Inject
    lateinit var cookieManager: CookieManager

    private var adapter: AccountItemAdapter? = null
    private val userItems: MutableList<AdvancedUserItem> = ArrayList()
    private var isAccountImport = false

    @SuppressLint("SourceLockedOrientationActivity")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sharedApplication!!.componentApplication.inject(this)
        binding = ActivitySwitchAccountBinding.inflate(layoutInflater)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setContentView(binding.root)
        setupActionBar()
        initSystemBars()

        handleIntent()
    }

    private fun handleIntent() {
        intent.extras?.let {
            if (it.containsKey(KEY_IS_ACCOUNT_IMPORT)) {
                isAccountImport = true
            }
        }
    }

    private fun setupActionBar() {
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setDisplayShowHomeEnabled(true)
        supportActionBar?.setIcon(resources!!.getColor(R.color.transparent, null).toDrawable())
        supportActionBar?.title = resources!!.getString(R.string.nc_select_an_account)
        viewThemeUtils.material.themeToolbar(binding.toolbar)
    }

    private fun switchToAccount(user: User) {
        lifecycleScope.launch {
            if (userManager.setUserAsActive(user)) {
                DirectShareHelper.removeAllShareTargetShortcuts(this@SwitchAccountActivity)
                cookieManager.cookieStore.removeAll()
                val context = this@SwitchAccountActivity
                startActivity(ConversationsListActivity.createInPlaceAccountSwitchIntent(context, user.id!!))
                finish()
            }
        }
    }

    @Suppress("Detekt.NestedBlockDepth")
    override fun onResume() {
        super.onResume()

        if (adapter == null) {
            adapter = AccountItemAdapter { item ->
                if (isAccountImport) {
                    reauthorizeFromImport(item.account)
                } else {
                    switchToAccount(item.user!!)
                }
            }

            lifecycleScope.launch {
                var participant: ParticipantDto

                if (!isAccountImport) {
                    for (user in userManager.getUsers()) {
                        if (!user.current) {
                            val userId: String? = if (user.userId != null) {
                                user.userId
                            } else {
                                user.username
                            }
                            participant = ParticipantDto()
                            participant.actorType = ParticipantDto.ActorType.USERS
                            participant.actorId = userId
                            participant.displayName = user.displayName
                            userItems.add(AdvancedUserItem(participant, user, null, 0))
                        }
                    }
                } else {
                    var account: Account
                    var importAccount: ImportAccount
                    var user: User
                    for (accountObject in findAvailableAccountsOnDevice(userManager.getUsers())) {
                        account = accountObject
                        importAccount = getInformationFromAccount(account)
                        participant = ParticipantDto()
                        participant.actorType = ParticipantDto.ActorType.USERS
                        participant.actorId = importAccount.getUsername()
                        participant.displayName = importAccount.getUsername()
                        user = User()
                        user.baseUrl = importAccount.getBaseUrl()
                        userItems.add(AdvancedUserItem(participant, user, account, 0))
                    }
                }
                adapter!!.submitList(userItems)
                prepareViews()
            }
        } else {
            prepareViews()
        }
    }

    private fun prepareViews() {
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.setHasFixedSize(true)
        binding.recyclerView.adapter = adapter
    }

    private fun reauthorizeFromImport(account: Account?) {
        val importAccount = getInformationFromAccount(account!!)
        val bundle = Bundle()
        bundle.putString(KEY_BASE_URL, importAccount.getBaseUrl())
        bundle.putString(KEY_USERNAME, importAccount.getUsername())
        bundle.putString(KEY_TOKEN, importAccount.getToken())
        bundle.putBoolean(KEY_IS_ACCOUNT_IMPORT, true)

        val intent = Intent(context, AccountVerificationActivity::class.java)
        intent.putExtras(bundle)
        startActivity(intent)
    }
}
