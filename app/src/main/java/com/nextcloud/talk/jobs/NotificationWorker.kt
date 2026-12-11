/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2021-2025 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-FileCopyrightText: 2022 Andy Scherzinger <info@andy-scherzinger.de>
 * SPDX-FileCopyrightText: 2017-2018 Mario Danic <mario@lovelyhq.com>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.jobs

import android.Manifest
import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.telecom.DisconnectCause
import android.text.TextUtils
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.app.TaskStackBuilder
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import androidx.emoji2.text.EmojiCompat
import androidx.work.Data
import androidx.work.Worker
import androidx.work.WorkerParameters
import autodagger.AutoInjector
import coil.executeBlocking
import coil.imageLoader
import coil.request.ImageRequest
import com.bluelinelabs.logansquare.LoganSquare
import com.nextcloud.talk.BuildConfig
import com.nextcloud.talk.R
import com.nextcloud.talk.activities.CallActivity
import com.nextcloud.talk.api.NcApi
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.application.NextcloudTalkApplication.Companion.sharedApplication
import com.nextcloud.talk.arbitrarystorage.ArbitraryStorageManager
import com.nextcloud.talk.call.TelecomManager
import com.nextcloud.talk.callnotification.CallNotificationActivity
import com.nextcloud.talk.chat.ChatActivity
import com.nextcloud.talk.chat.data.network.ChatNetworkDataSource
import com.nextcloud.talk.conversationlist.ConversationsListActivity
import com.nextcloud.talk.conversationlist.DirectShareHelper
import com.nextcloud.talk.data.database.dao.ConversationsDao
import com.nextcloud.talk.data.database.mappers.toDomainModel
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.invitation.InvitationsActivity
import com.nextcloud.talk.logger.Logger
import com.nextcloud.talk.models.domain.ConversationModel
import com.nextcloud.talk.models.json.chat.ChatUtils.Companion.getParsedMessage
import com.nextcloud.talk.models.json.notifications.NotificationOverall
import com.nextcloud.talk.models.json.participants.ParticipantDto
import com.nextcloud.talk.models.json.participants.ParticipantsOverall
import com.nextcloud.talk.models.json.push.DecryptedPushMessageDto
import com.nextcloud.talk.models.json.push.NotificationUserDto
import com.nextcloud.talk.receivers.DeclineCallReceiver
import com.nextcloud.talk.receivers.DirectReplyReceiver
import com.nextcloud.talk.receivers.DismissRecordingAvailableReceiver
import com.nextcloud.talk.receivers.MarkAsReadReceiver
import com.nextcloud.talk.receivers.ShareRecordingToChatReceiver
import com.nextcloud.talk.users.UserManager
import com.nextcloud.talk.utils.ActorAvatar
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CharacterAvatarUtils
import com.nextcloud.talk.utils.DeepLinkHandler
import com.nextcloud.talk.utils.DisplayUtils
import com.nextcloud.talk.utils.InternalEntryPoint
import com.nextcloud.talk.utils.NotificationUtils
import com.nextcloud.talk.utils.NotificationUtils.cancelAllNotificationsForAccount
import com.nextcloud.talk.utils.NotificationUtils.cancelNotification
import com.nextcloud.talk.utils.NotificationUtils.findNotificationForRoom
import com.nextcloud.talk.utils.NotificationUtils.getCallRingtoneUri
import com.nextcloud.talk.utils.NotificationUtils.loadAvatarSync
import com.nextcloud.talk.utils.PushUtils
import com.nextcloud.talk.utils.ShortcutManagerHelper
import com.nextcloud.talk.utils.bundle.BundleKeys
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_DISMISS_RECORDING_URL
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_INTERNAL_USER_ID
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_MESSAGE_ID
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_NOTIFICATION_ID
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_NOTIFICATION_RESTRICT_DELETION
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_NOTIFICATION_TIMESTAMP
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_OPENED_VIA_NOTIFICATION
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_ROOM_TOKEN
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_SHARE_RECORDING_TO_CHAT_URL
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_SYSTEM_NOTIFICATION_ID
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_THREAD_ID
import com.nextcloud.talk.utils.preferences.AppPreferences
import io.reactivex.Observable
import io.reactivex.Observer
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.JavaNetCookieJar
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.net.CookieManager
import java.security.InvalidKeyException
import java.security.NoSuchAlgorithmException
import java.security.PrivateKey
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.NoSuchPaddingException
import javax.inject.Inject

@Suppress("TooManyFunctions", "LargeClass", "CyclomaticComplexMethod")
@AutoInjector(NextcloudTalkApplication::class)
class NotificationWorker(context: Context, workerParams: WorkerParameters) : Worker(context, workerParams) {

    @Inject
    lateinit var logger: Logger

    @Inject
    lateinit var appPreferences: AppPreferences

    @Inject
    lateinit var telecomManager: TelecomManager

    @JvmField
    @Inject
    var arbitraryStorageManager: ArbitraryStorageManager? = null

    @JvmField
    @Inject
    var retrofit: Retrofit? = null

    var chatNetworkDataSource: ChatNetworkDataSource? = null
        @Inject set

    @Inject
    lateinit var conversationsDao: ConversationsDao

    @Inject
    lateinit var userManager: UserManager

    @JvmField
    @Inject
    var okHttpClient: OkHttpClient? = null
    private lateinit var credentials: String
    private lateinit var ncApi: NcApi
    private lateinit var pushMessage: DecryptedPushMessageDto
    private lateinit var user: User
    private var context: Context? = null
    private var conversationType: String? = "one2one"
    private lateinit var notificationManager: NotificationManagerCompat
    private var imagePreviewUrl: String? = null
    private var imageMimeType: String? = null

    override fun doWork(): Result {
        sharedApplication!!.componentApplication.inject(this)
        context = applicationContext

        logger.d(TAG, "NotificationWorker::doWork")

        if (!initDecryptedData(inputData)) {
            logger.e(TAG, "Aborting NotificationWorker::doWork because user/pushMessage could not be initialized")
            return Result.failure()
        }
        initNcApiAndCredentials()

        notificationManager = NotificationManagerCompat.from(context!!)

        pushMessage.timestamp = System.currentTimeMillis()

        logger.d(TAG, pushMessage.toString())
        logger.d(TAG, "pushMessage.id (=KEY_ROOM_TOKEN): " + pushMessage.id)
        logger.d(TAG, "pushMessage.notificationId: " + pushMessage.notificationId)
        logger.d(TAG, "pushMessage.notificationIds: " + pushMessage.notificationIds.toString())
        logger.d(TAG, "pushMessage.timestamp: " + pushMessage.timestamp)

        if (pushMessage.delete) {
            cancelNotification(context, user, pushMessage.notificationId)
        } else if (pushMessage.deleteAll) {
            cancelAllNotificationsForAccount(context, user)
        } else if (pushMessage.deleteMultiple) {
            for (notificationId in pushMessage.notificationIds!!) {
                cancelNotification(context, user, notificationId)
            }
        } else if (isTalkNotification()) {
            logger.d(TAG, "pushMessage.type: " + pushMessage.type)
            when (pushMessage.type) {
                in CHAT_OPENING_TYPES -> handleNonCallPushMessage()
                TYPE_REMOTE_TALK_SHARE -> handleRemoteTalkSharePushMessage()
                TYPE_CALL -> handleCallPushMessage()
                else -> Log.e(TAG, pushMessage.type + " is not handled")
            }
        } else if (isAdminTalkNotification()) {
            logger.d(TAG, "pushMessage.type: " + pushMessage.type)
            when (pushMessage.type) {
                TYPE_ADMIN_NOTIFICATIONS -> handleInternalPushMessage()
                else -> Log.e(TAG, pushMessage.type + " is not handled")
            }
        } else if (isInternal()) {
            handleInternalPushMessage()
        } else {
            logger.d(TAG, "a pushMessage that is not for spreed was received.")
        }

        return Result.success()
    }

    private fun handleInternalPushMessage() {
        showNotification(ConversationsListActivity.createAccountSwitchIntent(context!!, user.id!!), null)
    }

    private fun handleNonCallPushMessage() {
        getNcDataAndShowNotification(createContentIntent())
    }

    /**
     * Enqueues a [ChatMessageCatchUpWorker] that prefetches the pushed room's messages into the
     * local database so they are instantly visible when the chat is opened from the notification
     * (or later). Applies to every push type whose notification opens a chat: chat, room,
     * reminder and recording, whose push id is the room token. For messages in a thread,
     * [threadId] targets the thread so its chat block is extended. The worker runs independently
     * of this one: the notification is displayed beforehand and a slow or failing fetch (retried
     * there with backoff) can never delay it.
     */
    private fun catchUpPushedRoom(threadId: Long?) {
        val roomToken = pushMessage.id
        if (pushMessage.type !in CHAT_OPENING_TYPES || roomToken == null) {
            logger.d(TAG, "Skipping message catch-up for pushed room (no chat push)")
            return
        }
        ChatMessageCatchUpWorker.enqueue(applicationContext, user.id!!, roomToken, threadId)
    }

    private fun handleRemoteTalkSharePushMessage() {
        getNcDataAndShowNotification(
            Intent(context, InvitationsActivity::class.java).putExtra(KEY_INTERNAL_USER_ID, user.id!!)
        )
    }

    private fun handleCallPushMessage() {
        val userBeingCalled = runBlocking { userManager.getUserWithId(user.id!!) }
        if (userBeingCalled == null) {
            Log.w(TAG, "Account of the call push not found, not showing the call")
            return
        }
        val roomToken = pushMessage.id!!
        val cachedConversation = readCachedConversation(roomToken)
        val capabilities = userBeingCalled.capabilities?.spreedCapability
        val pushedCall = (
            cachedConversation
                ?.let { CallPushPayload.IncomingCall.fromConversation(it, pushMessage.subject, capabilities) }
                ?: CallPushPayload.IncomingCall.fromPush(roomToken, pushMessage.subject)
            ).withUnknownCallType()

        val sentTime = inputData.getLong(BundleKeys.KEY_NOTIFICATION_PUSH_SENT_TIME, 0L)
        val isStale = CallPushPayload.isStale(sentTime, pushMessage.timestamp)
        if (isStale) {
            Log.d(TAG, "Call push is older than ${CallPushPayload.MAX_PUSH_AGE_MS} ms, asking the server first")
        } else {
            showCallNotification(pushedCall, isUpdate = false)
        }

        val conversation = fetchRoom(userBeingCalled, roomToken)
            ?: if (isStale) null else retryRoomWhileRinging(userBeingCalled, roomToken)
        // the push subject is a whole sentence, so it can't stand in for the name of the caller
        val knownDisplayName = conversation?.displayName ?: cachedConversation?.displayName

        val state = if (isStale) {
            CallPushPayload.stateOfStalePush(conversation?.hasCall)
        } else {
            CallPushPayload.stateOf(conversation?.hasCall)
        }
        when (state) {
            CallPushPayload.CallState.RING -> {
                val room = conversation!!
                val call = CallPushPayload.IncomingCall.fromConversation(room, pushMessage.subject, capabilities)
                // a notification that can't be shown can't be gone either: Telecom still rings then
                val actions = showCallNotification(
                    call,
                    isUpdate = !isStale,
                    onlyIfStillShown = !isStale && canShowCallNotification(),
                    withAvatar = true
                )
                if (actions != null) {
                    val telecomRegistrationId = addIncomingTelecomCall(call, actions)
                    checkIfCallIsActive(room, telecomRegistrationId)
                } else {
                    // declined, answered or deleted while the server was asked: do not ring again
                    Log.d(TAG, "Call notification is gone, not showing it again")
                    NotificationUtils.forgetCallNotification(pushMessage.timestamp.toInt())
                }
            }

            CallPushPayload.CallState.MISSED -> {
                val notificationId = pushMessage.timestamp.toInt()
                showMissedCallNotification(knownDisplayName, requireRingingCall = !isStale && !isCallStillRinging())
                removeNotification(notificationId)
                NotificationUtils.forgetCallNotification(notificationId)
            }

            CallPushPayload.CallState.UNKNOWN ->
                if (isCallStillRinging()) {
                    // nobody answered while the server was unreachable: end the ring before its timeout silently does
                    Log.d(TAG, "Call state still unknown, showing the call as missed")
                    showMissedCallNotification(knownDisplayName, requireRingingCall = false)
                    removeNotification(pushMessage.timestamp.toInt())
                    NotificationUtils.forgetCallNotification(pushMessage.timestamp.toInt())
                } else {
                    Log.d(TAG, "Call state unknown and the call notification is gone")
                    NotificationUtils.forgetCallNotification(pushMessage.timestamp.toInt())
                }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun readCachedConversation(roomToken: String): ConversationModel? =
        try {
            runBlocking { conversationsDao.getConversationForUser(user.id!!, roomToken).first() }?.toDomainModel()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read cached conversation", e)
            null
        }

    /** When the call of the push stops ringing on its own. */
    private val ringEndsAt: Long
        get() = pushMessage.timestamp + NotificationUtils.CALL_NOTIFICATION_TIMEOUT_MS

    /** When a call push stops asking the server: shortly before the ring times out on its own. */
    private val roomRequestsEndAt: Long
        get() = ringEndsAt - ROOM_RETRY_DELAY_MS

    /**
     * Asks the server for the room. A request without an answer, e.g. while the network of the process is blocked,
     * would only fail after the timeouts of the HTTP client, so it is cut off after [ROOM_REQUEST_TIMEOUT_MS], and
     * never runs past [roomRequestsEndAt].
     */
    @Suppress("TooGenericExceptionCaught")
    private fun fetchRoom(userBeingCalled: User, roomToken: String): ConversationModel? {
        val timeoutMs = minOf(ROOM_REQUEST_TIMEOUT_MS, roomRequestsEndAt - System.currentTimeMillis())
        return try {
            runBlocking {
                withTimeoutOrNull(timeoutMs) {
                    chatNetworkDataSource?.getRoom(userBeingCalled, roomToken = roomToken)
                }
            }.also { if (it == null) Log.w(TAG, "No room from the server within $timeoutMs ms") }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get room", e)
            null
        }
    }

    /**
     * Asks the server again while it can't be reached and the call still rings, until [roomRequestsEndAt].
     * Returns null if the server never answered or the call stopped ringing on this device.
     */
    private fun retryRoomWhileRinging(userBeingCalled: User, roomToken: String): ConversationModel? {
        var room: ConversationModel? = null
        while (room == null && System.currentTimeMillis() + ROOM_RETRY_DELAY_MS < roomRequestsEndAt) {
            SystemClock.sleep(ROOM_RETRY_DELAY_MS)
            if (!isCallStillRinging()) {
                break
            }
            room = fetchRoom(userBeingCalled, roomToken)
        }
        return room
    }

    private fun isCallNotificationShown(): Boolean {
        val notificationId = pushMessage.timestamp.toInt()
        return NotificationUtils.isNotificationVisible(context, notificationId) &&
            !NotificationUtils.isCallNotificationHandledByUser(notificationId)
    }

    /**
     * Whether the call still waits for the user on this device, also when its notification can't be shown at all or
     * a delete push of the server took it down.
     */
    private fun isCallStillRinging(): Boolean {
        val notificationId = pushMessage.timestamp.toInt()
        return !canShowCallNotification() ||
            NotificationUtils.isNotificationVisible(context, notificationId) ||
            NotificationUtils.isCallNotificationRemovedByServer(notificationId)
    }

    /** The answer and decline actions of a ringing call notification, which Telecom uses as well. */
    private class CallActions(val answer: PendingIntent, val decline: PendingIntent)

    /**
     * Posts the ringing notification of [call]. With [onlyIfStillShown] it only replaces the one that is shown, and
     * returns null when that is gone: the user declined or answered it, e.g. while the avatar was loading.
     * [withAvatar] loads the avatar of a one-to-one call over the network, so it is left out for the first, quick post.
     */
    @Suppress("LongMethod")
    private fun showCallNotification(
        call: CallPushPayload.IncomingCall,
        isUpdate: Boolean,
        onlyIfStillShown: Boolean = false,
        withAvatar: Boolean = false
    ): CallActions? {
        val fullScreenIntent = Intent(context, CallNotificationActivity::class.java)
        val bundle = call.toBundle(user.id!!, pushMessage.timestamp.toInt())
        bundle.putString(BundleKeys.KEY_MODIFIED_BASE_URL, user.baseUrl)

        fullScreenIntent.putExtras(bundle)
        fullScreenIntent.flags = getIntentFlags()

        val requestCode = System.currentTimeMillis().toInt()

        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            fullScreenIntent,
            pendingIntentFlags()
        )

        val pendingIntentFlags = pendingIntentFlags()

        val isVideoCall = call.isVideoCall

        val answerBundle = Bundle(bundle).apply { putBoolean(BundleKeys.KEY_CALL_VOICE_ONLY, !isVideoCall) }
        val answerPendingIntentOffset =
            if (isVideoCall) ANSWER_VIDEO_REQUEST_OFFSET else ANSWER_VOICE_REQUEST_OFFSET
        val primaryAnswerIntent = PendingIntent.getActivity(
            applicationContext,
            requestCode + answerPendingIntentOffset,
            Intent(applicationContext, CallActivity::class.java).apply {
                putExtras(answerBundle)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            pendingIntentFlags
        )

        val declinePendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            requestCode + DECLINE_CALL_REQUEST_OFFSET,
            Intent(applicationContext, DeclineCallReceiver::class.java).apply {
                putExtra(KEY_NOTIFICATION_TIMESTAMP, pushMessage.timestamp.toInt())
                putExtra(KEY_ROOM_TOKEN, call.roomToken)
            },
            pendingIntentFlags
        )

        val soundUri = getCallRingtoneUri(applicationContext, appPreferences)
        val notificationChannelId = NotificationUtils.getCallsNotificationChannelId(applicationContext)
        val uri = user.baseUrl!!.toUri()
        val baseUrl = uri.host

        val callerPersonBuilder = Person.Builder()
            .setName(call.displayName)
            .setImportant(true)
        if (call.isOneToOne && withAvatar) {
            val avatarUrl = ApiUtils.getUrlForAvatar(
                user.baseUrl!!,
                call.name,
                false,
                darkMode = DisplayUtils.isDarkModeOn(applicationContext)
            )
            loadAvatarSync(avatarUrl, applicationContext)?.let { callerPersonBuilder.setIcon(it) }
        }
        val callerPerson = callerPersonBuilder.build()

        val notificationBuilder =
            NotificationCompat.Builder(applicationContext, notificationChannelId)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setSmallIcon(R.drawable.ic_call_black_24dp)
                .setSubText(baseUrl)
                .setShowWhen(true)
                .setWhen(pushMessage.timestamp)
                .setContentTitle(EmojiCompat.get().process(call.title))
                // auto cancel is set to false because notification (including sound) should continue while
                // CallNotificationActivity is active
                .setAutoCancel(false)
                .setOngoing(true)
                .setOnlyAlertOnce(isUpdate)
                .setContentIntent(fullScreenPendingIntent)
                .setFullScreenIntent(fullScreenPendingIntent, true)
                .setSound(soundUri)
                .setStyle(
                    NotificationCompat.CallStyle
                        .forIncomingCall(callerPerson, declinePendingIntent, primaryAnswerIntent)
                        .setIsVideo(isVideoCall)
                )
        val notification = NotificationUtils.applyCallDismissal(
            notificationBuilder.addExtras(call.toNotificationExtras(user.id!!, pushMessage.timestamp.toInt())),
            user.id!!,
            pushMessage.notificationId,
            // posting it again must not let the call ring longer than from its push on
            timeoutMs = (ringEndsAt - System.currentTimeMillis()).coerceAtLeast(1L)
        ).build()
        notification.flags = notification.flags or Notification.FLAG_INSISTENT

        val notificationId = pushMessage.timestamp.toInt()
        if (onlyIfStillShown && !isCallNotificationShown()) {
            return null
        }
        sendNotification(notificationId, notification)
        // the user may have declined or answered right before it was posted again: it must not ring then
        if (onlyIfStillShown && NotificationUtils.isCallNotificationHandledByUser(notificationId)) {
            removeNotification(notificationId)
            return null
        }

        return CallActions(answer = primaryAnswerIntent, decline = declinePendingIntent)
    }

    /**
     * Registers the call with Telecom, so that it can be answered or rejected via a headset, watch or car. Only once
     * the server confirmed the call and after the ringing notification is posted: an answer or rejection via Telecom
     * replaces or cancels it, which must not be overtaken by posting it, e.g. while the avatar was loading.
     */
    private fun addIncomingTelecomCall(call: CallPushPayload.IncomingCall, actions: CallActions): String {
        // captured for the Telecom answer callback, which runs after this worker is done
        val callNotificationId = pushMessage.timestamp.toInt()
        val callTitle = pushMessage.subject
        return telecomManager.addIncomingCall(
            displayName = call.displayName.ifEmpty {
                applicationContext.getString(R.string.nc_app_product_name)
            },
            roomToken = call.roomToken,
            isVideo = call.isVideoCall,
            onAnswerCall = { openCallAnsweredViaTelecom(actions.answer, callNotificationId, callTitle) },
            onRejectCall = {
                try {
                    actions.decline.send()
                } catch (e: PendingIntent.CanceledException) {
                    Log.e(TAG, "Decline pending intent canceled", e)
                }
            }
        )
    }

    /** Whether the ringing notification can be shown at all: notifications allowed and the Calls channel on. */
    private fun canShowCallNotification(): Boolean =
        ActivityCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED &&
            notificationManager.areNotificationsEnabled() &&
            NotificationUtils.isCallsNotificationChannelEnabled(applicationContext)

    private fun initNcApiAndCredentials() {
        credentials = user.getCredentials()
        ncApi = retrofit!!.newBuilder().client(
            okHttpClient!!.newBuilder().cookieJar(
                JavaNetCookieJar(
                    CookieManager()
                )
            ).build()
        ).build().create(
            NcApi::class.java
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private fun initDecryptedData(inputData: Data): Boolean =
        try {
            if (inputData.hasKeyWithValueOfType(BundleKeys.KEY_NOTIFICATION_CLEARTEXT_SUBJECT, String::class.java)) {
                initFromCleartextSubject(inputData)
            } else {
                initFromEncryptedSubject(inputData)
            }
        } catch (e: Exception) {
            logger.e(TAG, "Error occurred while initializing decoded data ", e)
            false
        }

    private fun initFromCleartextSubject(inputData: Data): Boolean {
        val subject = inputData.getString(BundleKeys.KEY_NOTIFICATION_CLEARTEXT_SUBJECT)
        val id = inputData.getLong(BundleKeys.KEY_NOTIFICATION_USER_ID, -1)
        user = runBlocking { userManager.getUserWithId(id) }!!
        pushMessage = LoganSquare.parse(subject, DecryptedPushMessageDto::class.java)
        return true
    }

    private fun initFromEncryptedSubject(inputData: Data): Boolean {
        val subject = inputData.getString(BundleKeys.KEY_NOTIFICATION_SUBJECT)
        val signature = inputData.getString(BundleKeys.KEY_NOTIFICATION_SIGNATURE)

        val base64DecodedSubject = Base64.decode(subject, Base64.DEFAULT)
        val base64DecodedSignature = Base64.decode(signature, Base64.DEFAULT)
        val pushUtils = PushUtils()
        val privateKey = pushUtils.readKeyFromFile(false) as PrivateKey
        return try {
            val signatureVerification = pushUtils.verifySignature(
                base64DecodedSignature,
                base64DecodedSubject
            )
            if (signatureVerification.signatureValid) {
                val decryptedSubject = decryptSubject(privateKey, base64DecodedSubject)

                pushMessage = LoganSquare.parse(
                    String(decryptedSubject),
                    DecryptedPushMessageDto::class.java
                )
                user = signatureVerification.user!!
                true
            } else {
                logger.e(TAG, "Signature verification failed, discarding push message")
                false
            }
        } catch (e: NoSuchAlgorithmException) {
            logger.e(TAG, "No proper algorithm to decrypt the message ", e)
            false
        } catch (e: NoSuchPaddingException) {
            logger.e(TAG, "No proper padding to decrypt the message ", e)
            false
        } catch (e: InvalidKeyException) {
            logger.e(TAG, "Invalid private key ", e)
            false
        }
    }

    private fun decryptSubject(privateKey: PrivateKey, base64DecodedSubject: ByteArray): ByteArray =
        try {
            val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding")
            cipher.init(Cipher.DECRYPT_MODE, privateKey)
            cipher.doFinal(base64DecodedSubject)
        } catch (e: BadPaddingException) {
            Log.d(TAG, "OAEP padding failed, trying PKCS1 for compatibility", e)
            val cipher = Cipher.getInstance("RSA/None/PKCS1Padding")
            cipher.init(Cipher.DECRYPT_MODE, privateKey)
            cipher.doFinal(base64DecodedSubject)
        }

    private fun isTalkNotification() = SPREED_APP == pushMessage.app
    private fun isInternal() = INTERNAL == pushMessage.app

    private fun isAdminTalkNotification() = ADMIN_NOTIFICATION_TALK == pushMessage.app

    private fun getNcDataAndShowNotification(intent: Intent) {
        // see https://github.com/nextcloud/notifications/blob/master/docs/ocs-endpoint-v2.md
        ncApi.getNcNotification(
            credentials,
            ApiUtils.getUrlForNcNotificationWithId(
                user.baseUrl!!,
                pushMessage.notificationId.toString()
            )
        )
            .blockingSubscribe(object : Observer<NotificationOverall> {
                override fun onSubscribe(d: Disposable) {
                    // unused atm
                }

                override fun onNext(notificationOverall: NotificationOverall) {
                    val ncNotification = notificationOverall.ocs!!.notification
                    if (ncNotification != null) {
                        enrichPushMessageByNcNotificationData(ncNotification)

                        val threadId = parseThreadId(ncNotification.objectId)
                        threadId?.let { intent.putExtra(KEY_THREAD_ID, it) }

                        showNotification(intent, ncNotification)
                        catchUpPushedRoom(threadId)
                    } else {
                        Log.w(TAG, "NC notification response has no notification. Using data from the push itself")
                        showNotificationFromPushData(intent)
                    }
                }

                override fun onError(e: Throwable) {
                    showNotificationFromPushData(intent)

                    Log.e(TAG, "Failed to get NC notification. Using decrypted data from push notification itself", e)
                    if (BuildConfig.DEBUG) {
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(context, "Failed to get NC notification", Toast.LENGTH_LONG).show()
                        }
                    }
                }

                override fun onComplete() {
                    // unused atm
                }
            })
    }

    /**
     * Shows the notification from the decrypted push alone, with its subject split into subject
     * and text at the first line break, and catches up the pushed room. The thread is unknown
     * without the server notification, so the room itself is caught up.
     */
    private fun showNotificationFromPushData(intent: Intent) {
        if (pushMessage.subject.contains(LINEBREAK)) {
            pushMessage.text = pushMessage.subject.substringAfter(LINEBREAK)
            pushMessage.subject = pushMessage.subject.substringBefore(LINEBREAK)
        }
        showNotification(intent, null)
        catchUpPushedRoom(threadId = null)
    }

    private fun enrichPushMessageByNcNotificationData(
        ncNotification: com.nextcloud.talk.models.json.notifications.NotificationDto
    ) {
        pushMessage.objectId = ncNotification.objectId
        pushMessage.timestamp = ncNotification.datetime!!.millis

        if (ncNotification.messageRichParameters != null &&
            ncNotification.messageRichParameters!!.isNotEmpty()
        ) {
            pushMessage.text = getParsedMessage(
                ncNotification.messageRich,
                ncNotification.messageRichParameters
            )
        } else {
            pushMessage.text = ncNotification.message
        }

        val subjectRichParameters = ncNotification.subjectRichParameters
        if (subjectRichParameters != null && subjectRichParameters.isNotEmpty()) {
            val callHashMap = subjectRichParameters["call"]
            val userHashMap = subjectRichParameters["user"]
            val guestHashMap = subjectRichParameters["guest"]
            if (callHashMap != null && callHashMap.isNotEmpty() && callHashMap.containsKey("name")) {
                if (subjectRichParameters.containsKey("reaction")) {
                    pushMessage.subject = ""
                } else if (ncNotification.objectType == "chat") {
                    pushMessage.subject = callHashMap["name"]!!
                } else {
                    pushMessage.subject = ncNotification.subject!!
                }

                if (subjectRichParameters.containsKey("reaction")) {
                    pushMessage.text = ncNotification.subject
                }

                if (callHashMap.containsKey("call-type")) {
                    conversationType = callHashMap["call-type"]
                }
            }
            val notificationUser = NotificationUserDto()
            if (userHashMap != null && userHashMap.isNotEmpty()) {
                notificationUser.id = userHashMap["id"]
                notificationUser.type = userHashMap["type"]
                notificationUser.name = userHashMap["name"]
                notificationUser.server = userHashMap["server"]
                pushMessage.notificationUser = notificationUser
            } else if (guestHashMap != null && guestHashMap.isNotEmpty()) {
                notificationUser.id = guestHashMap["id"]
                notificationUser.type = guestHashMap["type"]
                notificationUser.name = guestHashMap["name"]
                pushMessage.notificationUser = notificationUser
            }
        } else {
            pushMessage.subject = ncNotification.subject.orEmpty()
        }

        checkAndExtractImagePreviewData(ncNotification)
    }

    private fun checkAndExtractImagePreviewData(
        notification: com.nextcloud.talk.models.json.notifications.NotificationDto
    ) {
        imagePreviewUrl = null
        imageMimeType = null
        val msgParams = notification.messageRichParameters
        if (msgParams != null) {
            for ((_, param) in msgParams) {
                if (extractImagePreviewData(param)) break
            }
        }
    }

    private fun extractImagePreviewData(param: HashMap<String?, String?>): Boolean {
        if (param["type"] == "file") {
            val mimetype = param["mimetype"].orEmpty()
            val fileId = param["id"]
            if (mimetype.startsWith("image/") && fileId != null) {
                val baseUrl = user.baseUrl!!
                val px = context!!.resources.displayMetrics.widthPixels
                imagePreviewUrl = ApiUtils.getUrlForFilePreviewWithFileId(baseUrl, fileId, px)
                imageMimeType = mimetype
                return true
            }
        }
        return false
    }

    @Suppress("MagicNumber", "LongMethod")
    private fun showNotification(
        intent: Intent,
        ncNotification: com.nextcloud.talk.models.json.notifications.NotificationDto?
    ) {
        var category = ""
        when (pushMessage.type) {
            TYPE_CHAT, TYPE_ROOM, TYPE_RECORDING, TYPE_REMINDER, TYPE_ADMIN_NOTIFICATIONS, TYPE_REMOTE_TALK_SHARE ->
                category = Notification.CATEGORY_MESSAGE

            TYPE_CALL ->
                category = Notification.CATEGORY_CALL

            else -> Log.e(TAG, "unknown pushMessage.type")
        }

        if (pushMessage.type == TYPE_CHAT || pushMessage.type == TYPE_ROOM) {
            val token = pushMessage.id
            val displayName = pushMessage.subject
            if (token != null && displayName.isNotEmpty()) {
                runBlocking {
                    DirectShareHelper.reportIncomingMessage(
                        context!!,
                        user,
                        token,
                        displayName,
                        isOneToOne = "one2one" == conversationType
                    )
                }
            }
        }

        val pendingIntent = createUniquePendingIntent(intent)
        val uri = user.baseUrl!!.toUri()
        val baseUrl = uri.host

        var contentTitle: CharSequence? = ""
        if (!TextUtils.isEmpty(pushMessage.subject)) {
            contentTitle = EmojiCompat.get().process(pushMessage.subject)
        }

        var contentText: CharSequence? = ""
        if (!TextUtils.isEmpty(pushMessage.text)) {
            contentText = EmojiCompat.get().process(pushMessage.text)
        }

        val autoCancelOnClick = TYPE_RECORDING != pushMessage.type

        val notificationBuilder =
            createNotificationBuilder(
                category,
                contentTitle,
                contentText,
                baseUrl,
                pendingIntent,
                autoCancelOnClick
            )

        if (ncNotification != null) {
            notificationBuilder.setLargeIcon(getLargeIcon())
        }

        val activeStatusBarNotification = pushMessage.id?.let {
            findNotificationForRoom(
                context,
                user,
                it
            )
        }

        // NOTE - systemNotificationId is an internal ID used on the device only.
        // It is NOT the same as the notification ID used in communication with the server.
        val systemNotificationId: Int =
            activeStatusBarNotification?.id ?: calculateCRC32(System.currentTimeMillis().toString()).toInt()

        if ((TYPE_CHAT == pushMessage.type || TYPE_REMINDER == pushMessage.type) &&
            pushMessage.notificationUser != null
        ) {
            notificationBuilder.setOnlyAlertOnce(false)
            val senderAvatar = loadSenderAvatar(pushMessage.notificationUser)
            val conversationAvatar = if ("one2one" == conversationType) {
                senderAvatar
            } else {
                pushMessage.id?.let { loadConversationAvatar(it) } ?: senderAvatar
            }
            val imageUri = imagePreviewUrl?.let { loadImageBitmapSync(it) }?.let {
                NotificationUtils.saveBitmapToCache(
                    context!!,
                    it,
                    "notification_preview_${pushMessage.id}.png"
                )
            }

            styleConversationNotification(
                notificationBuilder,
                activeStatusBarNotification,
                senderAvatar,
                conversationAvatar,
                imageUri
            )
            addReplyAction(notificationBuilder, systemNotificationId)
            addMarkAsReadAction(notificationBuilder, systemNotificationId)
            pushConversationShortcut(notificationBuilder, conversationAvatar)
        }

        if (TYPE_RECORDING == pushMessage.type && ncNotification != null) {
            addDismissRecordingAvailableAction(notificationBuilder, systemNotificationId, ncNotification)
            addShareRecordingToChatAction(notificationBuilder, systemNotificationId, ncNotification)
        }
        sendNotification(systemNotificationId, notificationBuilder.build())
    }

    private fun createNotificationBuilder(
        category: String,
        contentTitle: CharSequence?,
        contentText: CharSequence?,
        baseUrl: String?,
        pendingIntent: PendingIntent?,
        autoCancelOnClick: Boolean
    ): NotificationCompat.Builder {
        val notificationBuilder = NotificationCompat.Builder(context!!, "1")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(category)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setSubText(baseUrl)
            .setWhen(pushMessage.timestamp)
            .setShowWhen(true)
            .setContentIntent(pendingIntent)
            .setAutoCancel(autoCancelOnClick)
            .setColor(context!!.resources.getColor(R.color.colorPrimary, null))

        val notificationInfoBundle = Bundle()
        notificationInfoBundle.putLong(KEY_INTERNAL_USER_ID, user.id!!)
        // could be an ID or a TOKEN
        notificationInfoBundle.putString(KEY_ROOM_TOKEN, pushMessage.id)
        notificationInfoBundle.putLong(KEY_NOTIFICATION_ID, pushMessage.notificationId!!)

        if (pushMessage.type == TYPE_RECORDING) {
            notificationInfoBundle.putBoolean(KEY_NOTIFICATION_RESTRICT_DELETION, true)
        }

        notificationBuilder.setExtras(notificationInfoBundle)

        when (pushMessage.type) {
            TYPE_CHAT,
            TYPE_ROOM,
            TYPE_RECORDING,
            TYPE_REMINDER,
            TYPE_ADMIN_NOTIFICATIONS,
            TYPE_REMOTE_TALK_SHARE -> {
                notificationBuilder.setChannelId(
                    NotificationUtils.getMessagesNotificationChannelId(applicationContext)
                )
            }
        }

        notificationBuilder.setContentIntent(pendingIntent)
        val groupName = user.id.toString() + "@" + pushMessage.id
        notificationBuilder.setGroup(calculateCRC32(groupName).toString())
        return notificationBuilder
    }

    private fun getLargeIcon(): Bitmap {
        val largeIcon: Bitmap
        if (pushMessage.type == TYPE_RECORDING) {
            largeIcon = ContextCompat.getDrawable(context!!, R.drawable.ic_baseline_videocam_24)?.toBitmap()!!
        } else {
            when (conversationType) {
                "one2one" -> {
                    pushMessage.subject = ""
                    largeIcon =
                        ContextCompat.getDrawable(context!!, R.drawable.ic_baseline_person_black_24)?.toBitmap()!!
                }

                "group" ->
                    largeIcon =
                        ContextCompat.getDrawable(context!!, R.drawable.ic_people_group_black_24px)?.toBitmap()!!

                "public" ->
                    largeIcon =
                        ContextCompat.getDrawable(context!!, R.drawable.ic_link_black_24px)?.toBitmap()!!

                else -> // assuming one2one
                    largeIcon = if (TYPE_CHAT == pushMessage.type || TYPE_ROOM == pushMessage.type) {
                        ContextCompat.getDrawable(context!!, R.drawable.ic_comment)?.toBitmap()!!
                    } else if (TYPE_REMINDER == pushMessage.type) {
                        ContextCompat.getDrawable(context!!, R.drawable.ic_timer_black_24dp)?.toBitmap()!!
                    } else {
                        ContextCompat.getDrawable(context!!, R.drawable.ic_call_black_24dp)?.toBitmap()!!
                    }
            }
        }
        return largeIcon
    }

    private fun calculateCRC32(s: String): Long {
        val crc32 = CRC32()
        crc32.update(s.toByteArray())
        return crc32.value
    }

    private fun styleConversationNotification(
        notificationBuilder: NotificationCompat.Builder,
        activeStatusBarNotification: StatusBarNotification?,
        senderAvatar: Bitmap?,
        conversationAvatar: Bitmap?,
        imageUri: Uri?
    ) {
        val notificationUser = pushMessage.notificationUser ?: return

        val userType = notificationUser.type
        var style: NotificationCompat.MessagingStyle? = null
        if (activeStatusBarNotification != null) {
            style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(
                activeStatusBarNotification.notification
            )
        }
        val personBuilder = Person.Builder()
            .setKey(user.id.toString() + "@" + (notificationUser.cloudId ?: notificationUser.id))
            .setName(EmojiCompat.get().process(notificationUser.nameWithServer!!))
            .setBot("bot" == userType)

        if (senderAvatar != null) {
            personBuilder.setIcon(IconCompat.createWithBitmap(senderAvatar))
        }
        if (conversationAvatar != null) {
            notificationBuilder.setLargeIcon(conversationAvatar)
        }

        val deviceUser = Person.Builder()
            .setKey(user.id.toString() + "@" + user.userId)
            .setName(user.displayName ?: user.userId ?: "You")
            .build()

        val sender = personBuilder.build()
        val newStyle = NotificationCompat.MessagingStyle(deviceUser)
        newStyle.conversationTitle = pushMessage.subject.ifEmpty { sender.name }
        newStyle.isGroupConversation = "one2one" != conversationType
        style?.messages?.forEach { message ->
            newStyle.addMessage(
                NotificationCompat.MessagingStyle.Message(
                    message.text,
                    message.timestamp,
                    message.person
                )
            )
        }

        if (imageUri != null) {
            val imageMessage = NotificationCompat.MessagingStyle.Message(
                "",
                pushMessage.timestamp,
                sender
            )
            imageMessage.setData(imageMimeType ?: "image/*", imageUri)
            newStyle.addMessage(imageMessage)
        }

        val message = NotificationCompat.MessagingStyle.Message(
            pushMessage.text,
            pushMessage.timestamp,
            sender
        )
        newStyle.addMessage(message)
        notificationBuilder.setStyle(newStyle)
    }

    private fun loadSenderAvatar(notificationUser: NotificationUserDto?): Bitmap? {
        val userType = notificationUser?.type ?: return null
        val cloudId = notificationUser.cloudId
        val roomToken = pushMessage.id

        return if (cloudId != null && roomToken != null) {
            val avatarUrl = ApiUtils.getUrlForFederatedAvatar(
                user.baseUrl!!,
                roomToken,
                cloudId,
                if (DisplayUtils.isDarkModeOn(context!!)) 1 else 0,
                false
            )
            NotificationUtils.loadAvatarBitmapSync(avatarUrl, context!!, credentials)
        } else if ("user" == userType) {
            val avatarUrl = ApiUtils.getUrlForAvatar(
                user.baseUrl!!,
                notificationUser.id,
                false,
                darkMode = DisplayUtils.isDarkModeOn(context!!)
            )
            NotificationUtils.loadAvatarBitmapSync(avatarUrl, context!!)
        } else {
            // Guests and bots have no avatar on the server, so theirs is drawn from their name here
            val avatar = CharacterAvatarUtils.avatarFor(
                actorType = userType,
                actorId = notificationUser.id,
                displayName = notificationUser.name,
                guestLabel = context!!.getString(R.string.nc_guest)
            )
            (avatar as? ActorAvatar.Character)?.let { NotificationUtils.characterAvatarBitmap(context!!, it) }
        }
    }

    private fun loadConversationAvatar(roomToken: String): Bitmap? =
        NotificationUtils.loadConversationAvatarBitmapSync(
            user.baseUrl,
            roomToken,
            credentials,
            context!!,
            isOneToOne = false
        )

    private fun loadImageBitmapSync(imageUrl: String): Bitmap? {
        var bitmap: Bitmap? = null
        val request = ImageRequest.Builder(context!!)
            .data(imageUrl)
            .allowHardware(false)
            .addHeader("Authorization", credentials)
            .target(
                onSuccess = { result -> bitmap = (result as BitmapDrawable).bitmap },
                onError = { Log.w(TAG, "Failed to load notification image: $imageUrl") }
            )
            .build()
        context!!.imageLoader.executeBlocking(request)
        return bitmap
    }

    private fun pushConversationShortcut(notificationBuilder: NotificationCompat.Builder, avatarBitmap: Bitmap?) {
        val notificationUser = pushMessage.notificationUser ?: return
        val roomToken = pushMessage.id?.takeIf(DeepLinkHandler::isValidToken) ?: return
        // like the conversation shortcuts of the conversation list, which use the same id
        val intent = ShortcutManagerHelper.createConversationIntent(context!!, roomToken, user) ?: return

        val shortcutId = ShortcutManagerHelper.getShortcutId(roomToken, user.id!!)

        val personBuilder = Person.Builder()
            .setKey(user.id.toString() + "@" + (notificationUser.cloudId ?: notificationUser.id))
            .setName(EmojiCompat.get().process(notificationUser.nameWithServer!!))

        if (avatarBitmap != null) {
            personBuilder.setIcon(IconCompat.createWithBitmap(avatarBitmap))
        }

        val shortcut = ShortcutInfoCompat.Builder(context!!, shortcutId)
            .setShortLabel(pushMessage.subject.ifEmpty { notificationUser.nameWithServer ?: "Chat" })
            .setLongLived(true)
            .setIntent(intent)
            .setPerson(personBuilder.build())
            .build()

        ShortcutManagerCompat.pushDynamicShortcut(context!!, shortcut)
        notificationBuilder.setShortcutId(shortcutId)
    }

    private fun buildIntentForAction(
        cls: Class<*>,
        systemNotificationId: Int,
        messageId: Int,
        mutable: Boolean = false
    ): PendingIntent {
        val actualIntent = Intent(context, cls)

        // NOTE - systemNotificationId is an internal ID used on the device only.
        // It is NOT the same as the notification ID used in communication with the server.
        actualIntent.putExtra(KEY_SYSTEM_NOTIFICATION_ID, systemNotificationId)
        actualIntent.putExtra(KEY_INTERNAL_USER_ID, user.id)
        actualIntent.putExtra(KEY_ROOM_TOKEN, pushMessage.id)
        actualIntent.putExtra(KEY_MESSAGE_ID, messageId)

        return PendingIntent.getBroadcast(context, systemNotificationId, actualIntent, pendingIntentFlags(mutable))
    }

    private fun addMarkAsReadAction(notificationBuilder: NotificationCompat.Builder, systemNotificationId: Int) {
        if (pushMessage.objectId != null) {
            val messageId: Int = try {
                parseMessageId(pushMessage.objectId!!)
            } catch (nfe: NumberFormatException) {
                Log.e(TAG, "Failed to parse messageId from objectId, skip adding mark-as-read action.", nfe)
                return
            }

            val pendingIntent = buildIntentForAction(
                MarkAsReadReceiver::class.java,
                systemNotificationId,
                messageId,
                mutable = false
            )
            val markAsReadAction = NotificationCompat.Action.Builder(
                R.drawable.ic_mark_chat_read_24px,
                context!!.resources.getString(R.string.nc_mark_as_read),
                pendingIntent
            )
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build()
            notificationBuilder.addAction(markAsReadAction)
        }
    }

    private fun addReplyAction(notificationBuilder: NotificationCompat.Builder, systemNotificationId: Int) {
        val replyLabel = context!!.resources.getString(R.string.nc_reply)
        val remoteInput = RemoteInput.Builder(NotificationUtils.KEY_DIRECT_REPLY)
            .setLabel(replyLabel)
            .build()

        val replyPendingIntent = buildIntentForAction(
            DirectReplyReceiver::class.java,
            systemNotificationId,
            0,
            mutable = true
        )
        val replyAction = NotificationCompat.Action.Builder(R.drawable.ic_reply, replyLabel, replyPendingIntent)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(true)
            .addRemoteInput(remoteInput)
            .build()
        notificationBuilder.addAction(replyAction)
    }

    private fun addDismissRecordingAvailableAction(
        notificationBuilder: NotificationCompat.Builder,
        systemNotificationId: Int,
        ncNotification: com.nextcloud.talk.models.json.notifications.NotificationDto
    ) {
        var dismissLabel = ""
        var dismissRecordingUrl = ""

        for (action in ncNotification.actions!!) {
            if (!action.primary) {
                dismissLabel = action.label.orEmpty()
                dismissRecordingUrl = action.link.orEmpty()
            }
        }

        val dismissIntent = Intent(context, DismissRecordingAvailableReceiver::class.java)
        dismissIntent.putExtra(KEY_SYSTEM_NOTIFICATION_ID, systemNotificationId)
        dismissIntent.putExtra(KEY_INTERNAL_USER_ID, user.id)
        dismissIntent.putExtra(KEY_DISMISS_RECORDING_URL, dismissRecordingUrl)

        val intentFlag = pendingIntentFlags()
        val dismissPendingIntent = PendingIntent.getBroadcast(context, systemNotificationId, dismissIntent, intentFlag)

        val dismissAction = NotificationCompat.Action.Builder(R.drawable.ic_delete, dismissLabel, dismissPendingIntent)
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(true)
            .build()
        notificationBuilder.addAction(dismissAction)
    }

    private fun addShareRecordingToChatAction(
        notificationBuilder: NotificationCompat.Builder,
        systemNotificationId: Int,
        ncNotification: com.nextcloud.talk.models.json.notifications.NotificationDto
    ) {
        var shareToChatLabel = ""
        var shareToChatUrl = ""

        for (action in ncNotification.actions!!) {
            if (action.primary) {
                shareToChatLabel = action.label.orEmpty()
                shareToChatUrl = action.link.orEmpty()
            }
        }

        val shareRecordingIntent = Intent(context, ShareRecordingToChatReceiver::class.java)
        shareRecordingIntent.putExtra(KEY_SYSTEM_NOTIFICATION_ID, systemNotificationId)
        shareRecordingIntent.putExtra(KEY_INTERNAL_USER_ID, user.id)
        shareRecordingIntent.putExtra(KEY_SHARE_RECORDING_TO_CHAT_URL, shareToChatUrl)
        shareRecordingIntent.putExtra(KEY_ROOM_TOKEN, pushMessage.id)

        val intentFlag = pendingIntentFlags()
        val shareRecordingPendingIntent = PendingIntent.getBroadcast(
            context,
            systemNotificationId,
            shareRecordingIntent,
            intentFlag
        )

        val shareRecordingAction = NotificationCompat.Action.Builder(
            R.drawable.ic_delete,
            shareToChatLabel,
            shareRecordingPendingIntent
        )
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(true)
            .build()
        notificationBuilder.addAction(shareRecordingAction)
    }

    @Throws(NumberFormatException::class)
    private fun parseMessageId(objectId: String): Int {
        val objectIdParts = objectId.split("/".toRegex()).toTypedArray()
        return if (objectIdParts.size < 2) {
            throw NumberFormatException("Invalid objectId, doesn't contain at least one '/'")
        } else {
            objectIdParts[1].toInt()
        }
    }

    private fun parseThreadId(objectId: String?): Long? = objectId?.split("/")?.getOrNull(2)?.toLongOrNull()

    /**
     * Telecom answered the call, e.g. from a Bluetooth headset, car or watch. The app is usually in the background
     * then, and Android 14+ only lets it start an activity with an explicit opt-in, and only while it is allowed to
     * at all (e.g. while the full-screen call screen is visible). As a fallback, the ringing call notification is
     * replaced by a silent one whose full-screen intent opens the call: Android starts it directly while the device
     * is locked, otherwise it can be tapped. CallActivity cancels that notification once it starts, and is
     * singleTask, so being started by both paths is fine.
     */
    private fun openCallAnsweredViaTelecom(answerIntent: PendingIntent, notificationId: Int, title: String?) {
        try {
            answerIntent.send(applicationContext, 0, null, null, null, null, backgroundActivityStartOptions())
        } catch (e: PendingIntent.CanceledException) {
            logger.e(TAG, "Answer pending intent canceled", e)
        }

        val notification = NotificationCompat.Builder(
            applicationContext,
            NotificationUtils.NotificationChannels.NOTIFICATION_CHANNEL_CALLS_V5.name
        )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setSmallIcon(R.drawable.ic_call_black_24dp)
            .setContentTitle(title?.let { EmojiCompat.get().process(it) })
            .setContentText(applicationContext.getString(R.string.nc_call_ongoing_notification_content))
            .setContentIntent(answerIntent)
            .setFullScreenIntent(answerIntent, true)
            .setSilent(true)
            .setOngoing(true)
            .setAutoCancel(true)
            .build()
        sendNotification(notificationId, notification)
    }

    private fun backgroundActivityStartOptions(): Bundle? =
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA ->
                ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                    )
                    .toBundle()

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                @Suppress("DEPRECATION")
                ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                    .toBundle()

            else -> null
        }

    private fun sendNotification(notificationId: Int, notification: Notification) {
        logger.d(TAG, "show notification with id $notificationId")
        if (ActivityCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            // here to request the missing permissions, and then overriding
            //   public void onRequestPermissionsResult(int requestCode, String[] permissions,
            //                                          int[] grantResults)
            // to handle the case where the user grants the permission. See the documentation
            // for ActivityCompat#requestPermissions for more details.
            return
        }
        notificationManager.notify(notificationId, notification)

        return
    }

    private fun removeNotification(notificationId: Int) {
        logger.d(TAG, "removed notification with id $notificationId")
        notificationManager.cancel(notificationId)
    }

    /**
     * Polls whether the call still rings for the user, and withdraws it once the caller hung up, the user joined on
     * another device or the ring timed out.
     *
     * The call waits for the user while its notification is shown or Telecom still has it unattended
     * ([TelecomManager.isWaitingForUser]). The latter also covers a missing notification (no notification permission)
     * and a call answered via Telecom whose call screen was never opened.
     */
    @Suppress("LongMethod")
    private fun checkIfCallIsActive(conversation: ConversationModel, telecomRegistrationId: String) {
        Log.d(TAG, "checkIfCallIsActive")
        var hasParticipantsInCall = true
        var inCallOnDifferentDevice = false

        val apiVersion = ApiUtils.getConversationApiVersion(
            user,
            intArrayOf(ApiUtils.API_V4, 1)
        )

        val notificationId = pushMessage.timestamp.toInt()
        // a call notification that a delete push took down still waits for the user: only the ring stopped
        val isWaitingForUser = {
            NotificationUtils.isNotificationVisible(context, notificationId) ||
                NotificationUtils.isCallNotificationRemovedByServer(notificationId) ||
                telecomManager.isWaitingForUser(telecomRegistrationId)
        }
        var isCallWaitingForUser = true
        var isWithdrawn = false

        // TelecomManager applies the withdrawal on the main thread, so its state may still lag behind here
        fun withdrawCall(disconnectCause: Int, reportMissed: Boolean) {
            if (isWithdrawn) {
                return
            }
            isWithdrawn = true
            isCallWaitingForUser = false
            val isRingingWithoutNotification = NotificationUtils.isCallNotificationRemovedByServer(notificationId) ||
                !canShowCallNotification()
            NotificationUtils.forgetCallNotification(notificationId)
            // the user picked up via Telecom, so the call was not missed
            if (reportMissed && !telecomManager.isAnsweredNotTakenOver(telecomRegistrationId)) {
                showMissedCallNotification(conversation.displayName, requireRingingCall = !isRingingWithoutNotification)
            }
            telecomManager.endUnattendedIncomingCall(telecomRegistrationId, disconnectCause)
            removeNotification(notificationId)
        }

        ncApi.getPeersForCall(
            credentials,
            ApiUtils.getUrlForCall(
                apiVersion,
                user.baseUrl!!,
                pushMessage.id!!
            )
        )
            .repeatWhen { completed ->
                completed.zipWith(Observable.range(TIMER_START, TIMER_COUNT)) { _, i -> i }
                    .flatMap { Observable.timer(TIMER_DELAY, TimeUnit.SECONDS) }
                    .takeWhile {
                        isCallWaitingForUser &&
                            hasParticipantsInCall &&
                            !inCallOnDifferentDevice &&
                            // a call the server confirmed late must still end before its ring times out
                            System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(TIMER_DELAY) < roomRequestsEndAt
                    }
            }
            .subscribeOn(Schedulers.io())
            .subscribe(object : Observer<ParticipantsOverall> {
                override fun onSubscribe(d: Disposable) = Unit

                override fun onNext(participantsOverall: ParticipantsOverall) {
                    val participantList: List<ParticipantDto> = participantsOverall.ocs!!.data!!
                    hasParticipantsInCall = participantList.isNotEmpty()
                    if (hasParticipantsInCall) {
                        for (participant in participantList) {
                            if (participant.actorId == user.userId &&
                                participant.actorType == ParticipantDto.ActorType.USERS
                            ) {
                                inCallOnDifferentDevice = true
                                break
                            }
                        }
                    }
                    if (inCallOnDifferentDevice) {
                        Log.d(TAG, "inCallOnDifferentDevice is true")
                        withdrawCall(DisconnectCause.REMOTE, reportMissed = false)
                    }

                    if (!hasParticipantsInCall) {
                        Log.d(TAG, "no participants in call")
                        withdrawCall(DisconnectCause.MISSED, reportMissed = true)
                    }

                    if (!isWithdrawn) {
                        isCallWaitingForUser = isWaitingForUser()
                    }
                }

                override fun onError(e: Throwable) {
                    Log.e(TAG, "Error in getPeersForCall", e)
                    withdrawCall(DisconnectCause.MISSED, reportMissed = isCallWaitingForUser)
                }

                override fun onComplete() {
                    // this state can be reached when call timeout is reached.
                    withdrawCall(DisconnectCause.MISSED, reportMissed = isCallWaitingForUser)
                }
            })
    }

    /** [displayName] is null when the conversation is not known: the push subject then tells who called. */
    fun showMissedCallNotification(displayName: String?, requireRingingCall: Boolean = true) {
        val isOngoingCallNotificationVisible = NotificationUtils.isNotificationVisible(
            context,
            pushMessage.timestamp.toInt()
        )

        if (isOngoingCallNotificationVisible || !requireRingingCall) {
            val notificationBuilder = NotificationCompat.Builder(
                context!!,
                NotificationUtils.getMessagesNotificationChannelId(context!!)
            )

            val intent = createContentIntent()

            if (displayName != null) {
                notificationBuilder.setContentTitle(
                    String.format(context!!.resources.getString(R.string.nc_missed_call), displayName)
                )
            } else {
                notificationBuilder
                    .setContentTitle(context!!.resources.getString(R.string.nc_missed_call_unknown_caller))
                    .setContentText(EmojiCompat.get().process(pushMessage.subject))
            }

            val notification: Notification = notificationBuilder
                .setSmallIcon(R.drawable.ic_baseline_phone_missed_24)
                .setOngoing(false)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(createUniquePendingIntent(intent))
                .build()

            val notificationId: Int = SystemClock.uptimeMillis().toInt()
            if (ActivityCompat.checkSelfPermission(
                    applicationContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                // here to request the missing permissions, and then overriding
                //   public void onRequestPermissionsResult(int requestCode, String[] permissions,
                //                                          int[] grantResults)
                // to handle the case where the user grants the permission. See the documentation
                // for ActivityCompat#requestPermissions for more details.
                return
            }
            notificationManager.notify(notificationId, notification)
            Log.d(TAG, "'you missed a call' notification was created")
        }
    }

    /**
     * The intent the notification opens: the chat of its conversation, or else the conversation list of its account.
     */
    private fun createContentIntent(): Intent {
        val roomToken = pushMessage.id?.takeIf(DeepLinkHandler::isValidToken)
            ?: return ConversationsListActivity.createAccountSwitchIntent(context!!, user.id!!)
        val extras = Bundle().apply { putBoolean(KEY_OPENED_VIA_NOTIFICATION, true) }
        return ChatActivity.createIntent(context!!, user.id!!, roomToken, extras)
    }

    /**
     * The flags of the pending intents of a notification. They are immutable unless [mutable], e.g. for a direct reply,
     * so that apps that get hold of them, like a notification listener, can't add extras when sending them: before
     * Android 12 they were mutable by default.
     */
    private fun pendingIntentFlags(mutable: Boolean = false): Int {
        val mutabilityFlag = when {
            !mutable -> PendingIntent.FLAG_IMMUTABLE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> PendingIntent.FLAG_MUTABLE
            else -> 0
        }
        return mutabilityFlag or PendingIntent.FLAG_UPDATE_CURRENT
    }

    private fun createUniquePendingIntent(intent: Intent): PendingIntent? {
        // Use unique request code to make sure that a new PendingIntent gets created for each notification
        // See https://github.com/nextcloud/talk-android/issues/2111
        val requestCode = System.currentTimeMillis().toInt()
        val intentFlag = pendingIntentFlags()
        val isConversationList = InternalEntryPoint.isStartedThrough(intent, ConversationsListActivity::class.java)
        return if (!isConversationList) {
            // a new back stack in the task of the app, with the conversation list of its account below the screen,
            // which back leads to
            val backStack = TaskStackBuilder.create(context!!)
            ConversationsListActivity.createBackStack(context!!, user.id!!, intent)
                .forEach { backStack.addNextIntent(it) }
            backStack.getPendingIntent(requestCode, intentFlag)
        } else {
            PendingIntent.getActivity(context, requestCode, intent, intentFlag)
        }
    }

    private fun getIntentFlags(): Int = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP

    companion object {
        val TAG: String = NotificationWorker::class.java.simpleName
        private const val TYPE_CHAT = "chat"
        private const val TYPE_ROOM = "room"
        private const val TYPE_CALL = "call"
        private const val TYPE_RECORDING = "recording"
        private const val TYPE_REMOTE_TALK_SHARE = "remote_talk_share"
        private const val TYPE_REMINDER = "reminder"
        private const val TYPE_ADMIN_NOTIFICATIONS = "admin_notifications"
        private val CHAT_OPENING_TYPES = setOf(TYPE_CHAT, TYPE_ROOM, TYPE_RECORDING, TYPE_REMINDER)
        private const val SPREED_APP = "spreed"
        private const val INTERNAL = "internal"
        private const val ADMIN_NOTIFICATION_TALK = "admin_notification_talk"
        private const val TIMER_START = 1
        private const val TIMER_COUNT = 12
        private const val TIMER_DELAY: Long = 5
        private const val ROOM_RETRY_DELAY_MS = 5_000L
        private const val ROOM_REQUEST_TIMEOUT_MS = 10_000L
        private const val LINEBREAK: String = "\n"
        private const val ANSWER_VOICE_REQUEST_OFFSET = 1
        private const val ANSWER_VIDEO_REQUEST_OFFSET = 2
        private const val DECLINE_CALL_REQUEST_OFFSET = 3
    }
}
