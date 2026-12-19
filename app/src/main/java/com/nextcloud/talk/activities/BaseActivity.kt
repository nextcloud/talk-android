/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2023 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-FileCopyrightText: 2023 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-FileCopyrightText: 2017-2019 Mario Danic <mario@lovelyhq.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.activities

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.SslErrorHandler
import android.widget.EditText
import androidx.annotation.ColorInt
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import autodagger.AutoInjector
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.nextcloud.talk.BuildConfig
import com.nextcloud.talk.R
import com.nextcloud.talk.account.AccountVerificationActivity
import com.nextcloud.talk.account.BrowserLoginActivity
import com.nextcloud.talk.account.ServerSelectionActivity
import com.nextcloud.talk.account.SwitchAccountActivity
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.chat.ChatActivity
import com.nextcloud.talk.components.StatusBanner
import com.nextcloud.talk.components.StatusBannerLayout
import com.nextcloud.talk.data.network.ServerConnectionMonitor
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.events.CertificateEvent
import com.nextcloud.talk.lock.LockedActivity
import com.nextcloud.talk.logger.Logger
import com.nextcloud.talk.ui.theme.ViewThemeUtils
import com.nextcloud.talk.ui.theme.ViewThemeUtilsFactory
import com.nextcloud.talk.users.DefaultAccountProvider
import com.nextcloud.talk.users.UserManager
import com.nextcloud.talk.utils.AppTasks
import com.nextcloud.talk.utils.DisplayUtils
import com.nextcloud.talk.utils.FileViewerUtils
import com.nextcloud.talk.utils.SecurityUtils
import com.nextcloud.talk.utils.UriUtils
import com.nextcloud.talk.utils.adjustUIForAPILevel35
import com.nextcloud.talk.utils.bundle.BundleKeys
import com.nextcloud.talk.utils.message.MessageUtils
import com.nextcloud.talk.utils.preferences.AppPreferences
import com.nextcloud.talk.utils.ssl.TrustManager
import java.security.cert.CertificateParsingException
import java.security.cert.X509Certificate
import java.text.DateFormat
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode

@Suppress("TooManyFunctions")
@AutoInjector(NextcloudTalkApplication::class)
open class BaseActivity : AppCompatActivity() {

    enum class AppBarLayoutType {
        TOOLBAR,
        SEARCH_BAR,
        EMPTY
    }

    @Inject
    lateinit var eventBus: EventBus

    @Inject
    lateinit var appPreferences: AppPreferences

    @Inject
    lateinit var viewThemeUtils: ViewThemeUtils

    @Inject
    lateinit var viewThemeUtilsFactory: ViewThemeUtilsFactory

    @Inject
    lateinit var messageUtils: MessageUtils

    @Inject
    lateinit var context: Context

    @Inject
    lateinit var defaultAccountProvider: DefaultAccountProvider

    @Inject
    lateinit var userManager: UserManager

    @Inject
    lateinit var logger: Logger

    @Inject
    lateinit var serverConnectionMonitor: ServerConnectionMonitor

    /**
     * Whether this activity may be started without [BundleKeys.KEY_INTERNAL_USER_ID] and then uses the default
     * account. Only for entry points without an account context, like the conversation list on app start. For
     * all other activities a missing id is a bug.
     */
    protected open val allowsDefaultAccount: Boolean = false

    /**
     * Internal id of the account this activity was started for, taken from [BundleKeys.KEY_INTERNAL_USER_ID].
     * Without it, the default account is used and its id is written to the intent, so an activity recreated after a
     * configuration change stays on the same account. After process death the system restores the original intent,
     * so the activity uses the default account at that time. That is only intended for activities with
     * [allowsDefaultAccount]: for all others it fails in debug builds and is logged as an error in release builds.
     * Returns 0 if there is no account at all.
     */
    protected fun resolveUserIdFromIntent(): Long {
        val userId = intent.getLongExtra(BundleKeys.KEY_INTERNAL_USER_ID, 0L)
        if (userId != 0L) {
            return userId
        }
        if (!allowsDefaultAccount) {
            val message = "${javaClass.simpleName} was started without ${BundleKeys.KEY_INTERNAL_USER_ID}"
            check(!BuildConfig.DEBUG) { message }
            Log.e(TAG, "$message, using the default account")
        }
        return (defaultAccountProvider.getDefaultUserBlocking()?.id ?: 0L).also {
            intent.putExtra(BundleKeys.KEY_INTERNAL_USER_ID, it)
        }
    }

    /**
     * The account this activity was started for (see [resolveUserIdFromIntent]), or null if it doesn't exist or is
     * being removed. For activities with [allowsDefaultAccount], such an account falls back to the default account.
     * Loaded once on first access, which must be after injection.
     */
    private val boundUserLazy = lazy {
        runBlocking { userManager.getUserWithInternalId(resolveUserIdFromIntent()) }
            ?: if (allowsDefaultAccount) defaultAccountProvider.getDefaultUserBlocking() else null
    }
    private val boundUser: User? by boundUserLazy

    /**
     * Returns [boundUser], or finishes the activity and returns null if the account doesn't exist. Without an account
     * at all, an activity with [allowsDefaultAccount] opens the login.
     */
    private fun requireBoundUserOrFinish(): User? =
        boundUser ?: run {
            Log.e(TAG, "No user found for id ${resolveUserIdFromIntent()}")
            if (allowsDefaultAccount) {
                startActivity(ServerSelectionActivity.createLoginIntent(this))
            }
            finish()
            null
        }

    private var userViewThemeUtils: ViewThemeUtils? = null

    /**
     * Themes this activity, and the fragments and dialogs it hosts, with the server colors of [boundUser]. The theme
     * is created once and assigned again on every call, because the injection of a subclass also injects
     * [viewThemeUtils] and overwrites it with the theme of the default account. Reusing the instance keeps fragments
     * that already took it over on the same one.
     */
    private fun applyUserTheme() {
        val themeUtils = userViewThemeUtils
            ?: boundUser?.let { viewThemeUtilsFactory.forUser(it) }?.also { userViewThemeUtils = it }
        themeUtils?.let { viewThemeUtils = it }
    }

    /**
     * Resolves [boundUser] and applies its theme, or finishes the activity and returns null if the account doesn't
     * exist. Must be called right after injection, before anything else is set up.
     */
    protected fun setUpBoundUserOrFinish(): User? = requireBoundUserOrFinish()?.also { applyUserTheme() }

    /**
     * Whether this activity shows the [StatusBanner] above its content while the server of its account can't be used.
     * Off for screens without an account and fullscreen screens.
     */
    protected open val showsStatusBanner: Boolean = true

    private var statusBannerLayout: StatusBannerLayout? = null

    override fun setContentView(layoutResID: Int) {
        val contentFrame = statusBannerContentFrame() ?: return super.setContentView(layoutResID)
        layoutInflater.inflate(layoutResID, contentFrame, true)
        onContentChanged()
    }

    override fun setContentView(view: View?) {
        val contentFrame = statusBannerContentFrame() ?: return super.setContentView(view)
        contentFrame.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        onContentChanged()
    }

    override fun setContentView(view: View?, params: ViewGroup.LayoutParams?) {
        val contentFrame = statusBannerContentFrame() ?: return super.setContentView(view, params)
        contentFrame.addView(view, params)
        onContentChanged()
    }

    /**
     * The empty frame below the status banner to add the content of the activity to, or null if the activity shows no
     * status banner. The banner and its frame are set as content view once, and kept on later calls.
     */
    private fun statusBannerContentFrame(): ViewGroup? {
        if (!showsStatusBanner) return null
        val layout = statusBannerLayout ?: StatusBannerLayout(this) { status ->
            MaterialTheme(colorScheme = viewThemeUtils.getColorScheme(this)) {
                StatusBanner(status)
            }
        }.also { layout ->
            statusBannerLayout = layout
            super.setContentView(layout)
            layout.showStatusWhileStarted(this) {
                serverConnectionMonitor.statusFlow(withContext(Dispatchers.IO) { userOfScreen?.baseUrl })
            }
        }
        layout.contentFrame.removeAllViews()
        return layout.contentFrame
    }

    /** The account of this screen, or the default account for screens that didn't resolve one. */
    private val userOfScreen: User?
        get() = (if (boundUserLazy.isInitialized()) boundUser else null)
            ?: defaultAccountProvider.getDefaultUserBlocking()

    open val appBarLayoutType: AppBarLayoutType
        get() = AppBarLayoutType.TOOLBAR

    open val view: View?
        get() = null

    /**
     * Whether this activity started the lock screen, which covers it until it is resumed again after unlocking. A
     * screen it would open meanwhile, e.g. the chat of a deep link, would show above the lock screen.
     */
    var isCoveredByLockScreen = false
        private set

    fun lockScreenIfConditionsApply() {
        val keyguardManager = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        val isKeyguardSecure = keyguardManager.isKeyguardSecure
        val isScreenLocked = appPreferences.isScreenLocked
        Log.d(TAG, "lockScreenIfConditionsApply: isKeyguardSecure=$isKeyguardSecure isScreenLocked=$isScreenLocked")
        if (!isKeyguardSecure || !isScreenLocked) return
        try {
            val timeoutSeconds = SecurityUtils.getIntegerFromStringTimeout(appPreferences.screenLockTimeout)
            val lockTimestamp = appPreferences.lockTimestamp
            val elapsedSeconds = (System.currentTimeMillis() - lockTimestamp) / DateUtils.SECOND_IN_MILLIS
            Log.d(
                TAG,
                "lockScreenIfConditionsApply: " +
                    "timeoutSeconds=$timeoutSeconds " +
                    "lockTimestamp=$lockTimestamp " +
                    "elapsedSeconds=$elapsedSeconds"
            )
            if (timeoutSeconds == 0 || elapsedSeconds >= timeoutSeconds) {
                NextcloudTalkApplication.isLocked = true
                showLockScreen()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking screen lock conditions", e)
        }
    }

    private fun showLockScreen() {
        isCoveredByLockScreen = true
        startActivity(Intent(this, LockedActivity::class.java))
    }

    /** Whether the app lock is enabled and can be used, as the device has a secure lock screen. */
    private fun isAppLockEnabled(): Boolean =
        (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardSecure && appPreferences.isScreenLocked

    override fun onCreate(savedInstanceState: Bundle?) {
        NextcloudTalkApplication.sharedApplication!!.componentApplication.inject(this)
        logger.i(this::class.java.simpleName, "onCreate")
        // Fragments restored in super.onCreate() take over viewThemeUtils there, so apply the theme of the account
        // before. Without an account in the intent, the injected theme of the default account is the right one.
        if (intent.hasExtra(BundleKeys.KEY_INTERNAL_USER_ID)) {
            applyUserTheme()
        }
        adjustUIForAPILevel35()
        super.onCreate(savedInstanceState)

        cleanTempCertPreference()
        // e.g. a notification creates only its screen, not the conversation list below it, which would remove them
        if (savedInstanceState == null && intent.getBooleanExtra(BundleKeys.KEY_TOP_OF_NEW_BACK_STACK, false)) {
            AppTasks.removeTasksLeftInRecents(this)
        }
    }

    public override fun onStart() {
        super.onStart()
        eventBus.register(this)
    }

    public override fun onResume() {
        logger.d(this::class.java.simpleName, "onResume")
        super.onResume()
        Log.d(
            TAG,
            "onResume: " +
                "pendingLockCheck=${NextcloudTalkApplication.pendingLockCheck} " +
                "activity=${this.javaClass.simpleName}"
        )
        isCoveredByLockScreen = false
        // e.g. the app lock was turned off with the screen lock of the device
        if (NextcloudTalkApplication.isLocked && !isAppLockEnabled()) {
            NextcloudTalkApplication.isLocked = false
        }
        if (NextcloudTalkApplication.isLocked) {
            // Still locked, e.g. as the lock screen was closed by a screen opened from outside the app (a deep link, a
            // shortcut or a notification). It is unlocked only by authenticating.
            NextcloudTalkApplication.pendingLockCheck = false
            showLockScreen()
        } else if (NextcloudTalkApplication.pendingLockCheck) {
            NextcloudTalkApplication.pendingLockCheck = false
            lockScreenIfConditionsApply()
        }

        if (appPreferences.isKeyboardIncognito) {
            val viewGroup = (findViewById<View>(android.R.id.content) as ViewGroup).getChildAt(0) as ViewGroup
            disableKeyboardPersonalisedLearning(viewGroup)
        }

        if (appPreferences.isScreenSecured || appPreferences.isScreenLocked) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    public override fun onStop() {
        logger.d(this::class.java.simpleName, "onStop")
        super.onStop()
        eventBus.unregister(this)
    }

    public override fun onDestroy() {
        logger.d(this::class.java.simpleName, "onDestroy")
        super.onDestroy()
    }

    /*
     * May be aligned with android-common lib in the future: .../ui/util/extensions/AppCompatActivityExtensions.kt
     */
    fun initSystemBars() {
        // also the color of the status bar area from API level 35 on, where the decor view draws behind it
        window.setBackgroundDrawable(screenBackgroundColor().toDrawable())
        val decorView = window.decorView
        decorView.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val systemBars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            } else {
                colorizeStatusBar()
                colorizeNavigationBar()
            }
            insets
        }
        ViewCompat.requestApplyInsets(decorView)
    }

    open fun colorizeStatusBar() {
        if (resources != null) {
            if (appBarLayoutType == AppBarLayoutType.SEARCH_BAR) {
                viewThemeUtils.platform.resetStatusBar(this)
            } else {
                viewThemeUtils.platform.themeStatusBar(this)
            }
        }
    }

    fun colorizeNavigationBar() {
        if (resources != null) {
            DisplayUtils.applyColorToNavigationBar(this.window, screenBackgroundColor())
        }
    }

    /** The themed background of the screens, the same color as the app bars and the status bar. */
    @ColorInt
    private fun screenBackgroundColor(): Int = viewThemeUtils.getColorScheme(this).surface.toArgb()

    private fun disableKeyboardPersonalisedLearning(viewGroup: ViewGroup) {
        var view: View?
        var editText: EditText
        for (i in 0 until viewGroup.childCount) {
            view = viewGroup.getChildAt(i)
            if (view is EditText) {
                editText = view
                editText.imeOptions = editText.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            } else if (view is ViewGroup) {
                disableKeyboardPersonalisedLearning(view)
            }
        }
    }

    @Suppress("Detekt.NestedBlockDepth")
    private fun showCertificateDialog(
        cert: X509Certificate,
        host: String,
        trustManager: TrustManager,
        sslErrorHandler: SslErrorHandler?
    ) {
        val formatter = DateFormat.getDateInstance(DateFormat.LONG)
        val validFrom = formatter.format(cert.notBefore)
        val validUntil = formatter.format(cert.notAfter)

        val issuedBy = cert.issuerDN.toString()
        val issuedFor: String

        try {
            if (cert.subjectAlternativeNames != null) {
                val stringBuilder = StringBuilder()
                for (o in cert.subjectAlternativeNames) {
                    val list = o as List<*>
                    val type = list[0] as Int
                    if (type == 2) {
                        val name = list[1] as String
                        stringBuilder.append("[").append(type).append("]").append(name).append(" ")
                    }
                }
                issuedFor = stringBuilder.toString()
            } else {
                issuedFor = cert.subjectDN.name
            }

            @SuppressLint("StringFormatMatches")
            val dialogText = String.format(
                resources.getString(R.string.nc_certificate_dialog_text_for_host),
                host,
                issuedBy,
                issuedFor,
                validFrom,
                validUntil
            )

            val dialogBuilder = MaterialAlertDialogBuilder(this).setIcon(
                viewThemeUtils.dialog.colorMaterialAlertDialogIcon(
                    context,
                    R.drawable.ic_security_white_24dp
                )
            ).setTitle(R.string.nc_certificate_dialog_title)
                .setMessage(dialogText)
                .setPositiveButton(R.string.nc_yes) { _, _ ->
                    trustManager.addCertInTrustStore(host, cert)
                    sslErrorHandler?.proceed()
                }.setNegativeButton(R.string.nc_no) { _, _ ->
                    sslErrorHandler?.cancel()
                }

            viewThemeUtils.dialog.colorMaterialAlertDialogBackground(context, dialogBuilder)

            val dialog = dialogBuilder.show()

            viewThemeUtils.platform.colorTextButtons(
                dialog.getButton(AlertDialog.BUTTON_POSITIVE),
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            )
        } catch (e: CertificateParsingException) {
            Log.d(TAG, "Failed to parse the certificate")
        }
    }

    private fun cleanTempCertPreference() {
        val temporaryClassNames: MutableList<String> = ArrayList()
        temporaryClassNames.add(ServerSelectionActivity::class.java.name)
        temporaryClassNames.add(AccountVerificationActivity::class.java.name)
        temporaryClassNames.add(BrowserLoginActivity::class.java.name)
        temporaryClassNames.add(SwitchAccountActivity::class.java.name)
        if (!temporaryClassNames.contains(javaClass.name)) {
            appPreferences.removeTemporaryClientCertAlias()
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onMessageEvent(event: CertificateEvent) {
        showCertificateDialog(event.x509Certificate, event.host, event.trustManager, event.sslErrorHandler)
    }

    override fun startActivity(intent: Intent) {
        // Links to the own server are opened for the account of this screen. Screens without an account (boundUser
        // never loaded) use the default account, without resolving one from their intent.
        // Only implicit intents (opened links) are rewritten: an explicit intent, like the forward of another app's
        // link to DeepLinkActivity, starts the screen it names, so it can't open a chat without asking first.
        if (intent.component != null) {
            super.startActivity(intent)
            return
        }
        val user = userOfScreen
        if (intent.data != null && TextUtils.equals(intent.action, Intent.ACTION_VIEW)) {
            val uri = intent.data.toString()
            if (user?.baseUrl != null && uri.startsWith(user.baseUrl!!)) {
                if (UriUtils.isInstanceInternalFileShareUrl(user.baseUrl!!, uri)) {
                    // https://cloud.nextcloud.com/f/41
                    val fileViewerUtils = FileViewerUtils(applicationContext, user)
                    fileViewerUtils.openFileInFilesApp(uri, UriUtils.extractInstanceInternalFileShareFileId(uri))
                } else if (UriUtils.isInstanceInternalFileUrl(user.baseUrl!!, uri)) {
                    // https://cloud.nextcloud.com/apps/files/?dir=/Engineering&fileid=41
                    val fileViewerUtils = FileViewerUtils(applicationContext, user)
                    fileViewerUtils.openFileInFilesApp(uri, UriUtils.extractInstanceInternalFileFileId(uri))
                } else if (UriUtils.isInstanceInternalFileUrlNew(user.baseUrl!!, uri)) {
                    // https://cloud.nextcloud.com/apps/files/?dir=/Engineering&fileid=41
                    val fileViewerUtils = FileViewerUtils(applicationContext, user)
                    fileViewerUtils.openFileInFilesApp(uri, UriUtils.extractInstanceInternalFileFileIdNew(uri))
                } else if (UriUtils.isInstanceInternalTalkUrl(user.baseUrl!!, uri)) {
                    // https://cloud.nextcloud.com/call/123456789
                    val chatIntent = ChatActivity.createIntent(
                        context,
                        user.id!!,
                        UriUtils.extractRoomTokenFromTalkUrl(uri)
                    )
                    chatIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    startActivity(chatIntent)
                } else {
                    super.startActivity(intent)
                }
            } else {
                super.startActivity(intent)
            }
        } else {
            super.startActivity(intent)
        }
    }

    companion object {
        private val TAG = BaseActivity::class.java.simpleName
    }
}

/**
 * Collects [flow] for the screens its values open, while this activity is resumed and not covered by the lock screen it
 * started, so they don't show above the lock screen. After unlocking, the activity is resumed again and [flow]
 * collected anew, so e.g. a [StateFlow] gives the value that waited for it then.
 */
fun <T> BaseActivity.collectWhileUnlocked(flow: Flow<T>, action: suspend (T) -> Unit) {
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.RESUMED) {
            flow.collect { if (!isCoveredByLockScreen) action(it) }
        }
    }
}
