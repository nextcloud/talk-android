/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2024 Parneet Singh <gurayaparneet@gmail.com>
 * SPDX-FileCopyrightText: 2021-2022 Marcel Hibbe <dev@mhibbe.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.jobs

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.Worker
import androidx.work.WorkerParameters
import autodagger.AutoInjector
import com.nextcloud.talk.R
import com.nextcloud.talk.api.NcApi
import com.nextcloud.talk.api.NcApiCoroutines
import com.nextcloud.talk.application.NextcloudTalkApplication
import com.nextcloud.talk.data.database.dao.ChatMessagesDao
import com.nextcloud.talk.data.database.model.SendStatus
import com.nextcloud.talk.data.user.model.User
import com.nextcloud.talk.models.json.chatpostattachment.PostConversationAttachmentRequestDto
import com.nextcloud.talk.models.json.chatprobeattachmentfolder.ChatProbeAttachmentDataDto
import com.nextcloud.talk.models.json.chatprobeattachmentfolder.ProbeConversationAttachmentRequestDto
import com.nextcloud.talk.upload.PreparedUpload
import com.nextcloud.talk.upload.UploadWorkspace
import com.nextcloud.talk.upload.chunked.ChunkedFileUploader
import com.nextcloud.talk.upload.chunked.OnDataTransferProgressListener
import com.nextcloud.talk.upload.normal.FileUploader
import com.nextcloud.talk.users.UserManager
import com.nextcloud.talk.utils.ApiUtils
import com.nextcloud.talk.utils.CapabilitiesUtil
import com.nextcloud.talk.utils.FileUtils
import com.nextcloud.talk.utils.ImageCompressor
import com.nextcloud.talk.utils.NotificationUtils
import com.nextcloud.talk.utils.RemoteFileUtils
import com.nextcloud.talk.utils.SharedFileCopies
import com.nextcloud.talk.utils.UploadSourceGrants
import com.nextcloud.talk.utils.VideoCompressor
import com.nextcloud.talk.utils.bundle.BundleKeys.KEY_INTERNAL_USER_ID
import com.nextcloud.talk.utils.permissions.PlatformPermissionUtil
import com.nextcloud.talk.utils.preferences.AppPreferences
import io.reactivex.Observable
import io.reactivex.disposables.Disposable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import retrofit2.HttpException
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@Suppress("TooManyFunctions")
@AutoInjector(NextcloudTalkApplication::class)
class UploadAndShareFilesWorker(val context: Context, workerParameters: WorkerParameters) :
    Worker(context, workerParameters),
    OnDataTransferProgressListener {

    @Inject
    lateinit var ncApi: NcApi

    @Inject
    lateinit var userManager: UserManager

    @Inject
    lateinit var ncApiCoroutines: NcApiCoroutines

    @Inject
    lateinit var appPreferences: AppPreferences

    @Inject
    lateinit var okHttpClient: OkHttpClient

    @Inject
    lateinit var platformPermissionUtil: PlatformPermissionUtil

    @Inject
    lateinit var chatDao: ChatMessagesDao

    lateinit var fileName: String

    private val notificationManager by lazy {
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    lateinit var roomToken: String
    lateinit var conversationName: String
    lateinit var currentUser: User
    private var isChunkedUploading = false

    // true when the upload itself shared the file, i.e. via postConversationAttachment
    private var isSharedByUpload = false
    private var file: File? = null

    @Volatile
    private var chunkedFileUploader: ChunkedFileUploader? = null

    private var referenceId: String? = null
    private var internalConversationId: String? = null
    private var uploadDisposable: Disposable? = null
    private var uploadLatch: CountDownLatch? = null
    private lateinit var workspace: UploadWorkspace
    private var keepWorkspace = false

    @Volatile
    private var cancelSeen = false

    /**
     * WorkManager's own `isStopped`/`onStopped()` only becomes true/fires after
     * cancelUniqueWork() round-trips through WorkManager's internal executor and Room DB - for a
     * small/compressed image the whole upload+share can finish faster than that round-trip, so
     * isStopped alone arrives too late. [cancelledReferenceIds] is set synchronously by the UI
     * before cancelUniqueWork() is even called, so it's visible to doWork() immediately.
     * Once seen, the cancel is latched: doWork() removes the marker, and onStopped() can still come after that.
     */
    private fun isCancelled(): Boolean {
        if (referenceId?.let { cancelledReferenceIds.contains(it) } == true) {
            cancelSeen = true
        }
        return cancelSeen
    }

    override fun doWork(): Result {
        // Invariant: dependencies that are already set (a test worker factory) are not overwritten.
        if (!::chatDao.isInitialized) {
            NextcloudTalkApplication.sharedApplication!!.componentApplication.inject(this)
        }

        workspace = UploadWorkspace(workspaceDir(context, id))
        // WorkManager does not interrupt the thread of a stopped worker, so an old run can still be busy.
        if (!workspace.tryLock()) {
            Log.w(TAG, "Another run of this upload is still active, trying again later")
            return Result.retry()
        }
        try {
            return doUpload().also { result ->
                // not for a retry, which reads the file again
                val sourceFile = inputData.getString(DEVICE_SOURCE_FILE)
                if (result != Result.retry() && sourceFile != null) UploadSourceGrants.release(context, sourceFile, id)
            }
        } finally {
            // Latches a cancel that came after the last check, before its marker is removed.
            val cancelled = isCancelled()
            referenceId?.let { cancelledReferenceIds.remove(it) }
            // A run that is stopped, or will be tried again, resumes from the prepared file.
            // A cancelled one never does.
            if (!keepWorkspace || cancelled) {
                workspace.delete()
            }
            workspace.unlock()
        }
    }

    @Suppress(
        "Detekt.TooGenericExceptionCaught",
        "Detekt.LongMethod",
        "Detekt.CyclomaticComplexMethod",
        "Detekt.ReturnCount"
    )
    private fun doUpload(): Result {
        return try {
            // Read first, so a failure below can still mark the placeholder message as failed.
            referenceId = inputData.getString(KEY_REFERENCE_ID)
            internalConversationId = inputData.getString(KEY_INTERNAL_CONVERSATION_ID)

            val userId = inputData.getLong(KEY_INTERNAL_USER_ID, 0L)
            currentUser = runBlocking { userManager.getUserWithId(userId) } ?: run {
                // E.g. the account was removed while the upload waited for a retry.
                Log.e(TAG, "No user found for id $userId")
                return failUpload()
            }
            val sourceFile = inputData.getString(DEVICE_SOURCE_FILE)
            roomToken = inputData.getString(ROOM_TOKEN)!!
            conversationName = inputData.getString(CONVERSATION_NAME)!!
            val metaData = inputData.getString(META_DATA)

            checkNotNull(sourceFile)
            require(sourceFile.isNotEmpty())
            checkNotNull(roomToken)

            val originalUri = sourceFile.toUri()
            fileName = FileUtils.getFileName(originalUri, context)
            deleteFinishedWorkspaces()

            val prepared = workspace.prepareOnce { dir -> prepareFile(originalUri, dir) } ?: return failUpload()
            file = prepared.file
            fileName = prepared.fileName
            val sourceFileUri = Uri.fromFile(prepared.file)
            if (isStopped || isCancelled()) {
                return stoppedResult()
            }

            val remotePath = getRemotePath(currentUser)

            val useConversationSubfolders = CapabilitiesUtil.hasConversationSubfoldersForAttachments(
                currentUser.capabilities!!.spreedCapability!!
            )
            val allowUpdate = inputData.getBoolean(ALLOW_UPDATE, false)
            file?.let { isChunkedUploading = it.length() > CHUNK_UPLOAD_THRESHOLD_SIZE }
            val uploadSuccess: Boolean = uploadFile(
                sourceFileUri = sourceFileUri,
                metaData = metaData,
                remotePath = remotePath,
                useConversationSubfolders = useConversationSubfolders,
                allowUpdate = allowUpdate
            )

            if (uploadSuccess && (isStopped || isCancelled())) {
                // Cancelled right as the upload finished - don't share a cancelled upload.
                return stoppedResult()
            }

            if (uploadSuccess) {
                // The conversation subfolder upload already shares via postConversationAttachment,
                // so only share explicitly for an upload into the attachment folder.
                val shareSuccess = isSharedByUpload ||
                    shareFile(remotePath, metaData, sharePermissions(useConversationSubfolders, allowUpdate))
                if (shareSuccess) {
                    updatePlaceholderStatus(SendStatus.SENT_PENDING_ACK)
                    _uploadCompletedFlow.tryEmit(roomToken)
                    return Result.success()
                }
                Log.e(TAG, "Share operation failed after upload")
                return failUpload()
            } else if (isStopped || isCancelled()) {
                return stoppedResult()
            }

            Log.e(TAG, "Something went wrong when trying to upload file")
            failUpload()
        } catch (e: Exception) {
            if (isRetryable(e)) {
                // Transient failures (connection reset, timeout, dropped Wi-Fi, a short outage of the server, ...)
                // shouldn't require the user to manually resend - retry a few times with backoff instead, and only
                // give up once we've exhausted the allowed attempts.
                retryOrFail(e)
            } else {
                failOnException(e)
            }
        }
    }

    private fun retryOrFail(e: Exception): Result {
        Log.w(
            TAG,
            "Upload interrupted, trying again later (attempt ${runAttemptCount + 1}/$MAX_UPLOAD_ATTEMPTS)",
            e
        )
        return if (isStopped || isCancelled()) {
            stoppedResult()
        } else if (runAttemptCount < MAX_UPLOAD_ATTEMPTS - 1) {
            keepWorkspace = true
            Result.retry()
        } else {
            failUpload()
        }
    }

    private fun failOnException(e: Exception): Result {
        if (isStopped || isCancelled()) {
            return stoppedResult()
        }
        Log.e(TAG, "Something went wrong when trying to upload file", e)
        return failUpload()
    }

    // Result.success(), not failure(): the failure is recorded on the placeholder row, and a failed work
    // request would cascade to every upload already queued behind it in the conversation.
    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun failUpload(): Result {
        updatePlaceholderStatus(SendStatus.FAILED)
        try {
            showFailedToUploadNotification()
        } catch (e: Exception) {
            // The failure is recorded already; an exception here must not end the work as failed.
            Log.e(TAG, "Could not show the upload failed notification", e)
        }
        return Result.success()
    }

    /**
     * Copies the source into [dir] and, when the user asked for it, compresses it there. The result is stored by
     * the workspace, so every later run of this work uploads the same file: the chunk folder on the server is keyed
     * by the file, and a fresh copy or compression would change that key and start the upload from zero.
     */
    private fun prepareFile(sourceFileUri: Uri, dir: File): PreparedUpload? {
        val original = FileUtils.getFileFromUri(context, sourceFileUri, dir)?.let { FileUtils.ensureInDir(it, dir) }
            ?: return null
        throwIfStopped()
        val compressed = if (inputData.getBoolean(COMPRESS_IMAGES, false)) {
            compressMediaIfPossible(sourceFileUri, original, dir)
        } else {
            null
        }
        throwIfStopped()
        return compressed ?: PreparedUpload(original, fileName)
    }

    /** Keeps a stopped run from storing a half-finished file as the prepared one (see [PreparationStopped]). */
    private fun throwIfStopped() {
        if (isStopped || isCancelled()) {
            throw PreparationStopped()
        }
    }

    private class PreparationStopped : RuntimeException("Stopped while preparing the file")

    /** Removes the workspaces of works that are finished or unknown to WorkManager, e.g. after a killed process. */
    @Suppress("Detekt.TooGenericExceptionCaught")
    private fun deleteFinishedWorkspaces() {
        UploadWorkspace.deleteFinished(File(context.noBackupFilesDir, WORKSPACE_DIR)) { name ->
            try {
                val info = WorkManager.getInstance(context).getWorkInfoById(UUID.fromString(name)).get()
                info != null && !info.state.isFinished
            } catch (e: Exception) {
                Log.w(TAG, "Could not look up work $name, keeping its files", e)
                true
            }
        }
    }

    /**
     * Returns a compressed copy of [originalFile] inside [dir] if [sourceFileUri] points to a compressible image or
     * video, or null when there is nothing to compress.
     */
    private fun compressMediaIfPossible(sourceFileUri: Uri, originalFile: File, dir: File): PreparedUpload? {
        val mimeType = FileUtils.resolveMimeType(context, sourceFileUri)

        val compressedFile = when {
            ImageCompressor.isCompressible(mimeType) -> ImageCompressor.compress(context, originalFile, dir)
            VideoCompressor.isCompressible(mimeType) -> VideoCompressor.compress(context, originalFile, dir)
            else -> null
        } ?: return null

        if (originalFile.parentFile == dir) {
            originalFile.delete()
        }
        return PreparedUpload(compressedFile, compressedFile.name)
    }

    /**
     * A stop by the system keeps the parts on the server and the prepared file, so the next run resumes.
     * The result of a work that WorkManager stopped is ignored; WorkManager schedules it again by itself.
     */
    private fun stoppedResult(): Result {
        keepWorkspace = !isCancelled()
        return Result.failure()
    }

    private fun newChunkedUploader() =
        ChunkedFileUploader(
            okHttpClient,
            currentUser,
            this,
            ncApiCoroutines,
            isRestarted = workspace::isRestarted,
            markRestarted = workspace::markRestarted
        )

    /**
     * Publishes [uploader] before the last stop check: a stop that comes earlier is seen here, a later one reaches
     * the uploader through [onStopped].
     */
    private fun startChunkedUpload(uploader: ChunkedFileUploader, mimeType: MediaType?, path: String): Boolean {
        // The folder has to be known before onStopped can reach the uploader, or an abort has nothing to remove.
        uploader.prepare(file!!)
        chunkedFileUploader = uploader
        if (isStopped || isCancelled()) {
            if (isCancelled()) {
                uploader.abortUpload {}
            }
            return false
        }
        return uploader.upload(file!!, mimeType, path)
    }

    private fun uploadFile(
        sourceFileUri: Uri,
        metaData: String?,
        remotePath: String,
        useConversationSubfolders: Boolean,
        allowUpdate: Boolean
    ): Boolean {
        val trySubfolders = file != null && useConversationSubfolders
        val subfolderUploadSuccess = if (trySubfolders) {
            uploadUsingConversationSubfolders(sourceFileUri, metaData, allowUpdate)
        } else {
            null
        }
        isSharedByUpload = subfolderUploadSuccess != null
        if (trySubfolders && subfolderUploadSuccess == null) {
            // The server answered 501 despite the capability, e.g. because the conversation has message
            // expiration enabled. Upload to the attachment folder and share the file from there instead.
            Log.i(TAG, "Conversation subfolders not available, using the attachment folder")
        }

        return if (file == null) {
            false
        } else if (subfolderUploadSuccess != null) {
            subfolderUploadSuccess
        } else if (isChunkedUploading) {
            Log.d(TAG, "starting chunked upload because size is " + file!!.length())
            val mimeType = FileUtils.resolveMimeType(context, sourceFileUri)?.toMediaTypeOrNull()
            startChunkedUpload(newChunkedUploader(), mimeType, remotePath)
        } else {
            Log.d(TAG, "starting normal upload (not chunked) of $fileName")
            val observable = FileUploader(
                okHttpClient,
                context,
                currentUser,
                roomToken,
                ncApi,
                file!!,
                ncApiCoroutines
            )
                .upload(sourceFileUri, fileName, remotePath, null)
            blockingUpload(observable)
        }
    }

    // unlike .blockingFirst(), keeps a Disposable so onStopped() can cancel the underlying OkHttp call
    private fun blockingUpload(observable: Observable<Boolean>): Boolean {
        val latch = CountDownLatch(1)
        uploadLatch = latch
        var result = false
        var error: Throwable? = null
        uploadDisposable = observable.subscribe(
            { success ->
                result = success
                latch.countDown()
            },
            { throwable ->
                error = throwable
                latch.countDown()
            },
            { latch.countDown() }
        )
        latch.await()
        uploadDisposable = null
        uploadLatch = null

        if (isStopped || isCancelled()) {
            return false
        }
        error?.let { throw it }
        return result
    }

    /**
     * Uploads into the conversation's Draft folder and shares the file via postConversationAttachment.
     *
     * @return null when the server answers the probe with 501 despite the capability, the
     * attachment folder has to be used then.
     */
    private fun uploadUsingConversationSubfolders(
        sourceFileUri: Uri,
        metaData: String?,
        allowUpdate: Boolean
    ): Boolean? =
        runBlocking {
            val credentials = ApiUtils.getCredentials(
                currentUser.username,
                currentUser.token
            ) ?: return@runBlocking false
            val uploadId = UUID.randomUUID().toString()
            val fileNames = ProbeConversationAttachmentRequestDto().apply {
                fileNames = listOf(fileName)
                this.allowUpdate = allowUpdate
            }

            val probeResponse = nullIfNotImplemented {
                ncApiCoroutines.probeConversationAttachmentFolder(
                    credentials,
                    ApiUtils.getUrlForChatAttachmentFolder(ApiUtils.API_V1, currentUser.baseUrl, roomToken),
                    fileNames
                )
            } ?: return@runBlocking null

            val draftFolderPath = probeResponse.ocs?.data?.folder
            if (draftFolderPath.isNullOrEmpty()) {
                Log.e(TAG, "Draft folder path missing in probe response")
                return@runBlocking false
            }
            val predictedName = resolveFinalFileName(fileName, probeResponse.ocs?.data!!)
            val tempRemotePath = "/$draftFolderPath/$uploadId-$fileName"

            val uploadSuccess = if (isChunkedUploading) {
                val mimeType = FileUtils.resolveMimeType(context, sourceFileUri)?.toMediaTypeOrNull()
                startChunkedUpload(newChunkedUploader(), mimeType, tempRemotePath)
            } else {
                FileUploader(okHttpClient, context, currentUser, roomToken, ncApi, file!!, ncApiCoroutines)
                    .uploadToConversationSubfolder(sourceFileUri, tempRemotePath)
            }

            if (!uploadSuccess || isStopped || isCancelled()) {
                return@runBlocking false
            }

            val params = PostConversationAttachmentRequestDto().apply {
                filePath = tempRemotePath
                referenceId = this@UploadAndShareFilesWorker.referenceId.orEmpty()
                talkMetaData = metaData
                fileName = predictedName
                this.allowUpdate = allowUpdate
            }

            runCatching {
                ncApiCoroutines.postConversationAttachment(
                    credentials,
                    ApiUtils.getUrlForChatAttachment(ApiUtils.API_V1, currentUser.baseUrl, roomToken),
                    params
                )
            }
                .onFailure { Log.e(TAG, "Failed to finalize uploaded attachment", it) }
                .isSuccess
        }

    @SuppressLint("CheckResult")
    private fun shareFile(remotePath: String, metaData: String?, permissions: Int?): Boolean =
        try {
            ncApi.createRemoteShare(
                ApiUtils.getCredentials(currentUser.username, currentUser.token),
                ApiUtils.getSharingUrl(currentUser.baseUrl!!),
                remotePath,
                roomToken,
                "10",
                metaData,
                referenceId.orEmpty(),
                permissions
            ).blockingFirst()
            true
        } catch (e: NoSuchElementException) {
            Log.e(TAG, "Failed to share file to room", e)
            false
        }

    private fun resolveFinalFileName(originalName: String, probeData: ChatProbeAttachmentDataDto): String =
        probeData.renames?.firstNotNullOfOrNull { it[originalName] } ?: originalName

    private fun getRemotePath(currentUser: User): String {
        val remotePath = CapabilitiesUtil.getAttachmentFolder(
            currentUser.capabilities!!.spreedCapability!!
        ) + "/" + fileName
        return RemoteFileUtils.getNewPathIfFileExists(ncApi, currentUser, remotePath)
    }

    override fun onTransferProgress(percentage: Int) {
        setProgressAsync(Data.Builder().putInt(PROGRESS_KEY, percentage).build())
    }

    private fun updatePlaceholderStatus(status: SendStatus) {
        val refId = referenceId ?: return
        val convId = internalConversationId ?: return
        chatDao.updateTempMessageSendStatus(convId, refId, status)
    }

    /**
     * The user's cancel removes the parts from the server. Any other stop (the network is gone, the system stops
     * the work) only interrupts the upload and keeps them, so the next run uploads what is still missing.
     */
    override fun onStopped() {
        if (isCancelled()) {
            chunkedFileUploader?.abortUpload {}
        } else {
            chunkedFileUploader?.stop()
        }
        uploadDisposable?.dispose()
        uploadLatch?.countDown()
        super.onStopped()
    }

    private fun showFailedToUploadNotification() {
        val failureTitle = getResourceString(context, R.string.nc_upload_failed_notification_title)
        val failureText = String.format(
            getResourceString(context, R.string.nc_upload_failed_notification_text),
            failedFileName()
        )
        val failureNotification = NotificationCompat.Builder(
            context,
            NotificationUtils.NotificationChannels
                .NOTIFICATION_CHANNEL_UPLOADS.name
        )
            .setContentTitle(failureTitle)
            .setContentText(failureText)
            .setSmallIcon(R.drawable.baseline_error_24)
            .setGroup(NotificationUtils.KEY_UPLOAD_GROUP)
            .setOngoing(false)
            .build()

        notificationManager.notify(SystemClock.uptimeMillis().toInt(), failureNotification)
    }

    // The upload can fail before the file name is known, e.g. when its account does not exist anymore.
    private fun failedFileName(): String =
        if (::fileName.isInitialized) {
            fileName
        } else {
            inputData.getString(DEVICE_SOURCE_FILE)?.toUri()?.lastPathSegment.orEmpty()
        }

    private fun getResourceString(context: Context, resourceId: Int): String = context.resources.getString(resourceId)

    companion object {
        private val TAG = UploadAndShareFilesWorker::class.simpleName
        private const val DEVICE_SOURCE_FILE = "DEVICE_SOURCE_FILE"
        private const val ROOM_TOKEN = "ROOM_TOKEN"
        private const val CONVERSATION_NAME = "CONVERSATION_NAME"
        private const val META_DATA = "META_DATA"
        const val KEY_REFERENCE_ID = "REFERENCE_ID"
        const val KEY_INTERNAL_CONVERSATION_ID = "INTERNAL_CONVERSATION_ID"
        const val PROGRESS_KEY = "UPLOAD_PROGRESS"
        private const val COMPRESS_IMAGES = "COMPRESS_IMAGES"
        private const val ALLOW_UPDATE = "ALLOW_UPDATE"
        private const val CHUNK_UPLOAD_THRESHOLD_SIZE: Long = 1024 * 1024
        private const val SHARE_PERMISSION_READ = 1
        private const val SHARE_PERMISSION_UPDATE = 2
        private const val SHARE_PERMISSION_SHARE = 16
        private const val WORKSPACE_DIR = "uploads"

        // Total attempts allowed for a single upload (1 initial run + retries) before giving up on a
        // transient network failure and marking the placeholder FAILED.
        private const val MAX_UPLOAD_ATTEMPTS = 4
        private const val HTTP_REQUEST_TIMEOUT = 408
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val HTTP_SERVER_ERROR = 500
        private val PERMANENT_SERVER_ERRORS = setOf(501, 505, 507)
        const val REQUEST_PERMISSION = 3123

        /**
         * Whether [e] is a lost connection or a refusal that says "not now" rather than "no". dav4jvm and Retrofit
         * report a refused request as an HttpException, which is not an IOException.
         */
        internal fun isRetryable(e: Throwable): Boolean =
            when (e) {
                is IOException -> true
                is at.bitfire.dav4jvm.exception.HttpException -> isTransientHttpError(e.code)
                is retrofit2.HttpException -> isTransientHttpError(e.code())
                else -> false
            }

        /**
         * 5xx, 408 and 429 are tried again. Not 501, 505 and 507: a quota that is full or a server that cannot
         * do the request does not change within the few attempts.
         */
        internal fun isTransientHttpError(code: Int): Boolean =
            (code >= HTTP_SERVER_ERROR && code !in PERMANENT_SERVER_ERRORS) ||
                code == HTTP_REQUEST_TIMEOUT ||
                code == HTTP_TOO_MANY_REQUESTS

        // referenceIds the user cancelled - set synchronously here, before cancelUniqueWork() is
        // even called, so doWork() can see it immediately instead of waiting for isStopped, which
        // only becomes true once WorkManager's own async cancellation dispatch completes.
        private val cancelledReferenceIds: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

        private val _uploadCompletedFlow: MutableSharedFlow<String> = MutableSharedFlow(
            replay = 1,
            extraBufferCapacity = 1
        )
        val uploadCompletedFlow: SharedFlow<String> = _uploadCompletedFlow

        /**
         * The user only picks view only or editable when the conversation subfolder capability is present,
         * so only an attachment folder fallback after a 501 sends permissions. Otherwise the server applies
         * its default share permissions.
         */
        internal fun sharePermissions(hasConversationSubfolders: Boolean, allowUpdate: Boolean): Int? =
            when {
                !hasConversationSubfolders -> null
                allowUpdate -> SHARE_PERMISSION_READ or SHARE_PERMISSION_UPDATE or SHARE_PERMISSION_SHARE
                else -> SHARE_PERMISSION_READ or SHARE_PERMISSION_SHARE
            }

        /**
         * Returns null when the server answers 501, which the conversation subfolder endpoints do despite
         * the capability when the conversation can not use them, e.g. because of message expiration.
         */
        internal suspend fun <T> nullIfNotImplemented(request: suspend () -> T): T? =
            try {
                request()
            } catch (e: HttpException) {
                if (e.code() != HttpURLConnection.HTTP_NOT_IMPLEMENTED) {
                    throw e
                }
                null
            }

        @OptIn(ExperimentalCoroutinesApi::class)
        fun clearUploadCompletedReplay() {
            _uploadCompletedFlow.resetReplayCache()
        }

        fun requestStoragePermission(activity: Activity) {
            when {
                Build.VERSION
                    .SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    activity.requestPermissions(
                        arrayOf(
                            Manifest.permission.READ_MEDIA_IMAGES,
                            Manifest.permission.READ_MEDIA_VIDEO,
                            Manifest.permission.READ_MEDIA_AUDIO
                        ),
                        REQUEST_PERMISSION
                    )
                }

                Build.VERSION.SDK_INT > Build.VERSION_CODES.Q -> {
                    activity.requestPermissions(
                        arrayOf(
                            Manifest.permission.READ_EXTERNAL_STORAGE
                        ),
                        REQUEST_PERMISSION
                    )
                }

                else -> {
                    activity.requestPermissions(
                        arrayOf(
                            Manifest.permission.WRITE_EXTERNAL_STORAGE
                        ),
                        REQUEST_PERMISSION
                    )
                }
            }
        }

        @Suppress("LongParameterList")
        fun upload(
            userId: Long,
            fileUri: String,
            roomToken: String,
            conversationName: String,
            metaData: String?,
            referenceId: String = "",
            internalConversationId: String = "",
            compressImages: Boolean = false,
            allowUpdate: Boolean = false
        ): UUID {
            val data: Data = Data.Builder()
                .putLong(KEY_INTERNAL_USER_ID, userId)
                .putString(DEVICE_SOURCE_FILE, fileUri)
                .putString(ROOM_TOKEN, roomToken)
                .putString(CONVERSATION_NAME, conversationName)
                .putString(META_DATA, metaData)
                .putString(KEY_REFERENCE_ID, referenceId)
                .putString(KEY_INTERNAL_CONVERSATION_ID, internalConversationId)
                .putBoolean(COMPRESS_IMAGES, compressImages)
                .putBoolean(ALLOW_UPDATE, allowUpdate)
                .build()
            val uploadWorker: OneTimeWorkRequest = OneTimeWorkRequest.Builder(UploadAndShareFilesWorker::class.java)
                .setInputData(data)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    WorkRequest.MIN_BACKOFF_MILLIS,
                    TimeUnit.MILLISECONDS
                )
                // keeps a copy of a shared file until its upload is done
                .apply { SharedFileCopies.uploadTagOf(fileUri)?.let { addTag(it) } }
                // keeps the read access to a picked file until its upload is done
                .apply { UploadSourceGrants.uploadTagOf(fileUri)?.let { addTag(it) } }
                // finds the work of a placeholder from any state, also before the work first runs
                .apply { if (referenceId.isNotEmpty()) addTag(uploadReferenceTag(referenceId)) }
                .build()
            // Chained per conversation (not enqueueUniqueWork(fileUri, ...), which ran every upload
            // fully independently) so multiple files - whether from one multi-file share or several
            // sends in a row - actually upload and share to the server in the order they were sent,
            // instead of each finishing (and so appearing in chat) whenever its own network calls
            // happen to complete. APPEND_OR_REPLACE rather than APPEND: if the chain already ended in a
            // failed or cancelled request, this starts a fresh chain. It does not protect requests that
            // are already appended behind a request that fails later; that is why a failed upload is
            // recorded on its row and finishes with Result.success(). Cancelling by id still cancels the
            // requests behind it.
            WorkManager.getInstance().enqueueUniqueWork(
                uploadQueueName(internalConversationId),
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                uploadWorker
            )
            return uploadWorker.id
        }

        internal fun uploadQueueName(internalConversationId: String) = "upload_queue_$internalConversationId"

        private const val UPLOAD_REFERENCE_TAG_PREFIX = "upload_reference_"

        internal fun uploadReferenceTag(referenceId: String) = "$UPLOAD_REFERENCE_TAG_PREFIX$referenceId"

        /** The referenceId of the placeholder an upload work belongs to, read from its tags. */
        internal fun referenceIdOf(tags: Set<String>): String? =
            tags.firstOrNull { it.startsWith(UPLOAD_REFERENCE_TAG_PREFIX) }?.removePrefix(UPLOAD_REFERENCE_TAG_PREFIX)

        private fun workspaceDir(context: Context, workId: UUID) =
            File(File(context.noBackupFilesDir, WORKSPACE_DIR), workId.toString())

        // Cancellation is by the WorkRequest's own id (not enqueueUniqueWork's name) since that name
        // is now shared by every file queued in the same conversation - cancelling by name would
        // cancel the whole queue instead of just this one upload.
        fun cancelUpload(referenceId: String, workerId: UUID, fileUri: String?) {
            cancelledReferenceIds.add(referenceId)
            WorkManager.getInstance().cancelWorkById(workerId)
            // an upload that didn't start doesn't release the read access to its file itself
            fileUri?.let { UploadSourceGrants.releaseLater(it, exceptWorkId = workerId) }
        }
    }
}
