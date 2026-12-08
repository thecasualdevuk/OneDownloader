package io.github.thecasualdevuk.onedownloader.download

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.thecasualdevuk.onedownloader.App
import io.github.thecasualdevuk.onedownloader.MainActivity
import io.github.thecasualdevuk.onedownloader.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Runs one sequential download batch in the foreground.
 *
 * Sequential by construction: one item at a time, in the order selected by the user.
 * Each item is retried up to [MAX_ATTEMPTS] before being reported as failed, except
 * for Vimeo refusals that cannot succeed ([DownloadHttpErrors.PermanentDownloadException]).
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    @Volatile
    private var currentCall: Call? = null

    /** Mirrors the "Show notifications" setting for the current batch. */
    @Volatile
    private var showNotifications = true

    /** True only when this service instance actually entered the foreground. */
    @Volatile
    private var isForeground = false

    /** Verbose per-item logging is opt-in through Settings > Save Debug Logs. */
    private val debugLogs: Boolean by lazy {
        (application as? App)?.settingsRepository?.isSaveDebugLogsEnabled() ?: false
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val payload = intent.getStringExtra(EXTRA_PAYLOAD)
                    ?.let { runCatching { Json.decodeFromString<DownloadPayload>(it) }.getOrNull() }
                if (payload == null || payload.items.isEmpty()) {
                    stopSelf()
                } else if (job?.isActive != true) {
                    showNotifications = payload.showNotifications
                    // Always foreground: a plain started service is stopped once the
                    // app is backgrounded, which silently loses the whole batch.
                    startForegroundNow()
                    DownloadBus.start(payload)
                    job = scope.launch { runDownload(payload) }
                } else {
                    // A batch is already running; say so instead of dropping the request.
                    Log.w(TAG, "Ignoring START: a download is already running")
                    if (showNotifications) {
                        postFinishedNotification(
                            "Download already running",
                            "Wait for the current batch to finish, or cancel it."
                        )
                    }
                }
            }
            ACTION_CANCEL -> {
                currentCall?.cancel()
                currentCall = null
                job?.cancel()
                job = null
                DownloadBus.cancel()
                postFinishedNotification("Download cancelled", "Remaining items were not saved.")
                stopSelfSafely()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundNow() {
        ensureChannel()
        val notification = buildProgressNotification(
            title = getString(R.string.app_name),
            text = "Preparing download…",
            progress = 0,
            indeterminate = true
        )
        startForeground(NOTIFICATION_ID, notification)
        isForeground = true
    }

    private suspend fun runDownload(payload: DownloadPayload) {
        val app = application as App
        val storage: DownloadStorage = try {
            if (payload.treeUri.isBlank()) {
                MediaStoreStorage(this)
            } else {
                SafStorage(this, payload.treeUri)
            }
        } catch (e: Exception) {
            DownloadBus.finish(e.message ?: "Download folder unavailable", emptyList())
            postFinishedNotification("Download failed", e.message ?: "Folder unavailable")
            stopSelfSafely()
            return
        }

        val timestamp = FileNameBuilder.formatTimestamp(payload.timestampMs)
        val total = payload.items.size
        var completed = 0
        val failed = mutableListOf<DownloadEntry>()

        for ((position, entry) in payload.items.withIndex()) {
            DownloadBus.itemDownloading(entry.id)
            DownloadBus.message("Downloading ${position + 1} of $total")
            notifyProgress(
                text = "Downloading ${position + 1} of $total",
                progress = ((completed.toFloat() / total) * 100).toInt(),
                indeterminate = false
            )

            var attempt = 1
            var success = false
            var lastError = "Download failed"
            var createdTarget: DownloadTarget? = null

            while (attempt <= MAX_ATTEMPTS && !success) {
                try {
                    val baseFileName = FileNameBuilder.build(
                        handle = payload.handle,
                        platform = payload.platform,
                        timestamp = timestamp,
                        index = entry.index,
                        extension = entry.extension,
                        exists = storage::exists
                    )
                    // Prepend platform folder so storage implementations can route to correct subfolder
                    val sanitizedPlatform = FileNameBuilder.sanitizePlatform(payload.platform)
                    val fileName = "$sanitizedPlatform/$baseFileName"
                    val target = storage.create(
                        fileName,
                        DownloadStorage.mimeTypeFor(entry.extension)
                    )
                    createdTarget = target
                    downloadToFile(app, payload, storage, target, entry, position, total, completed)
                    storage.complete(target)
                    DownloadBus.itemCompleted(entry.id, fileName)
                    success = true
                } catch (ce: CancellationException) {
                    createdTarget?.let(storage::abort)
                    throw ce
                } catch (e: Exception) {
                    lastError = e.message ?: "Download failed"
                    createdTarget?.let(storage::abort)
                    createdTarget = null
                    if (!currentCoroutineContext().isActive) throw CancellationException("Cancelled")
                    if (e is DownloadHttpErrors.PermanentDownloadException) break
                    if (attempt < MAX_ATTEMPTS) delay(RETRY_DELAY_MS * attempt)
                }
                attempt++
            }

            if (success) {
                completed++
            } else {
                failed += entry
                DownloadBus.itemFailed(entry.id, lastError)
            }

            DownloadBus.overall(completed.toFloat() / total)
            notifyProgress(
                text = if (success) "$completed of $total saved" else "Failed: ${lastError.take(60)}",
                progress = ((completed.toFloat() / total) * 100).toInt(),
                indeterminate = false
            )
        }

        val message = when {
            failed.isEmpty() -> "Downloaded $completed ${if (completed == 1) "file" else "files"}"
            completed == 0 -> "Download failed — ${failed.size} ${if (failed.size == 1) "item" else "items"}"
            else -> "Downloaded $completed of $total — ${failed.size} failed"
        }
        DownloadBus.finish(message, failed)
        postFinishedNotification(
            title = getString(R.string.app_name),
            text = message
        )
        stopSelfSafely()
    }

    private suspend fun downloadToFile(
        app: App,
        payload: DownloadPayload,
        storage: DownloadStorage,
        target: DownloadTarget,
        entry: DownloadEntry,
        position: Int,
        total: Int,
        completedBefore: Int
    ) {
        // A cobalt `local-processing` merge returns the video and the audio as
        // two separate tunnels. Download both and mux them into the target.
        if (!entry.audioUrl.isNullOrBlank()) {
            downloadMerged(
                app = app,
                payload = payload,
                storage = storage,
                target = target,
                entry = entry,
                position = position,
                total = total,
                completedBefore = completedBefore
            )
            return
        }

        // Use proxy URL (media.fastdl.app) if available, otherwise fall back to direct CDN URL
        val downloadUrl = entry.proxyUrl?.takeIf { it.isNotBlank() } ?: entry.url
        if (debugLogs) {
            Log.d(TAG, "[DOWNLOAD] Position: $position, entryId: ${entry.id}")
            Log.d(TAG, "[DOWNLOAD] Download URL: $downloadUrl")
            Log.d(TAG, "[DOWNLOAD] Proxy URL: ${entry.proxyUrl}")
            Log.d(TAG, "[DOWNLOAD] Original URL: ${entry.url}")
        }

        val request = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", CDN_USER_AGENT)
            .header("Referer", payload.referer)
            .header("Accept", "*/*")
            .build()

        val call = app.okHttpClient.newCall(request)
        currentCall = call
        try {
            if (debugLogs) Log.d(TAG, "[DOWNLOAD] Executing HTTP request")
            call.execute().use { response ->
                if (debugLogs) {
                    Log.d(TAG, "[DOWNLOAD] Response code: ${response.code}, successful: ${response.isSuccessful}")
                }
                if (!response.isSuccessful) {
                    if (debugLogs) {
                        val errorBody = response.body?.string() ?: ""
                        Log.e(TAG, "[DOWNLOAD] HTTP Error ${response.code} for URL: $downloadUrl")
                        Log.e(TAG, "[DOWNLOAD] Error body: ${errorBody.take(500)}")
                    }
                    throw DownloadHttpErrors.exceptionFor(
                        downloadUrl, response.code, payload.referer
                    )
                }
                val body = response.body ?: throw IOException("Empty response body")
                val totalBytes = body.contentLength()
                if (debugLogs) Log.d(TAG, "[DOWNLOAD] Content-Length: $totalBytes")

                storage.openOutput(target).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var written = 0L
                        var lastEmit = 0L
                        while (true) {
                            if (!currentCoroutineContext().isActive) {
                                throw CancellationException("Cancelled")
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            written += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= PROGRESS_INTERVAL_MS) {
                                val fraction = if (totalBytes > 0) {
                                    (written.toFloat() / totalBytes).coerceIn(0f, 1f)
                                } else 0f
                                DownloadBus.itemProgress(entry.id, fraction)
                                DownloadBus.overall(
                                    ((completedBefore + fraction) / total).coerceIn(0f, 1f)
                                )
                                notifyProgress(
                                    text = "Downloading ${position + 1} of $total " +
                                        "(${(fraction * 100).toInt()}%)",
                                    progress = (((completedBefore + fraction) / total) * 100).toInt(),
                                    indeterminate = false
                                )
                                lastEmit = now
                            }
                        }
                        output.flush()
                    }
                }
            }
        } finally {
            if (currentCall === call) currentCall = null
        }
    }

    /**
     * Downloads the two cobalt tunnels to the cache directory, muxes them into a
     * single file, then writes that file through the normal storage path.
     *
     * Kept in the cache (not the destination) so a failed mux never leaves a
     * half-video in the user's gallery.
     */
    private suspend fun downloadMerged(
        app: App,
        payload: DownloadPayload,
        storage: DownloadStorage,
        target: DownloadTarget,
        entry: DownloadEntry,
        position: Int,
        total: Int,
        completedBefore: Int
    ) {
        val videoUrl = entry.proxyUrl?.takeIf { it.isNotBlank() } ?: entry.url
        val audioUrl = entry.audioUrl ?: throw IOException("Missing audio stream.")

        val tempDir = File(cacheDir, "cobalt-mux").apply { mkdirs() }
        val token = "${entry.id}-${System.nanoTime()}".replace(INVALID_FILE_CHARS, "_")
        val videoFile = File(tempDir, "$token-video")
        val audioFile = File(tempDir, "$token-audio")
        val mergedFile = File(tempDir, "$token-merged")

        try {
            if (debugLogs) {
                Log.d(TAG, "[MERGE] Video URL: $videoUrl")
                Log.d(TAG, "[MERGE] Audio URL: $audioUrl")
            }

            downloadToLocalFile(app, payload, videoUrl, videoFile) { fraction ->
                reportStage(
                    entry = entry,
                    position = position,
                    total = total,
                    completedBefore = completedBefore,
                    fraction = fraction * VIDEO_SHARE,
                    label = "Downloading video"
                )
            }

            downloadToLocalFile(app, payload, audioUrl, audioFile) { fraction ->
                reportStage(
                    entry = entry,
                    position = position,
                    total = total,
                    completedBefore = completedBefore,
                    fraction = VIDEO_SHARE + fraction * AUDIO_SHARE,
                    label = "Downloading audio"
                )
            }

            var lastMuxEmit = 0L
            MediaMuxerMerger.merge(videoFile, audioFile, mergedFile) { fraction ->
                val now = System.currentTimeMillis()
                if (now - lastMuxEmit >= PROGRESS_INTERVAL_MS || fraction >= 1f) {
                    lastMuxEmit = now
                    reportStage(
                        entry = entry,
                        position = position,
                        total = total,
                        completedBefore = completedBefore,
                        fraction = MERGED_SHARE + fraction * MUX_SHARE,
                        label = "Combining audio and video"
                    )
                }
            }

            copyToStorage(storage, target, mergedFile) { fraction ->
                reportStage(
                    entry = entry,
                    position = position,
                    total = total,
                    completedBefore = completedBefore,
                    fraction = MERGED_SHARE + MUX_SHARE + fraction * COPY_SHARE,
                    label = "Saving video"
                )
            }
        } finally {
            runCatching { videoFile.delete() }
            runCatching { audioFile.delete() }
            runCatching { mergedFile.delete() }
        }
    }

    /** Streams [url] into [destination] with the batch headers. */
    private suspend fun downloadToLocalFile(
        app: App,
        payload: DownloadPayload,
        url: String,
        destination: File,
        onFraction: (Float) -> Unit
    ) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", CDN_USER_AGENT)
            .header("Referer", payload.referer)
            .header("Accept", "*/*")
            .build()

        val call = app.okHttpClient.newCall(request)
        currentCall = call
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    if (debugLogs) {
                        val errorBody = response.body?.string() ?: ""
                        Log.e(TAG, "[MERGE] HTTP ${response.code} for $url")
                        Log.e(TAG, "[MERGE] Error body: ${errorBody.take(500)}")
                    }
                    throw DownloadHttpErrors.exceptionFor(
                        url, response.code, payload.referer
                    )
                }
                val body = response.body ?: throw IOException("Empty response body")
                val totalBytes = body.contentLength()

                FileOutputStream(destination).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var written = 0L
                        var lastEmit = 0L
                        while (true) {
                            if (!currentCoroutineContext().isActive) {
                                throw CancellationException("Cancelled")
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            written += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= PROGRESS_INTERVAL_MS) {
                                onFraction(
                                    if (totalBytes > 0) {
                                        (written.toFloat() / totalBytes).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                )
                                lastEmit = now
                            }
                        }
                        output.flush()
                    }
                }
            }
        } finally {
            if (currentCall === call) currentCall = null
        }
    }

    /** Copies the muxed cache file into the user-chosen destination. */
    private fun copyToStorage(
        storage: DownloadStorage,
        target: DownloadTarget,
        source: File,
        onFraction: (Float) -> Unit
    ) {
        val totalBytes = source.length()
        storage.openOutput(target).use { output ->
            FileInputStream(source).use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                var written = 0L
                var lastEmit = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    written += read

                    val now = System.currentTimeMillis()
                    if (now - lastEmit >= PROGRESS_INTERVAL_MS) {
                        onFraction(
                            if (totalBytes > 0) {
                                (written.toFloat() / totalBytes).coerceIn(0f, 1f)
                            } else {
                                1f
                            }
                        )
                        lastEmit = now
                    }
                }
                output.flush()
            }
        }
    }

    private fun reportStage(
        entry: DownloadEntry,
        position: Int,
        total: Int,
        completedBefore: Int,
        fraction: Float,
        label: String
    ) {
        val overallFraction = ((completedBefore + fraction) / total).coerceIn(0f, 1f)
        DownloadBus.itemProgress(entry.id, fraction)
        DownloadBus.overall(overallFraction)
        notifyProgress(
            text = "$label ${position + 1} of $total (${(fraction * 100).toInt()}%)",
            progress = (overallFraction * 100).toInt(),
            indeterminate = false
        )
    }

    private fun notifyProgress(text: String, progress: Int, indeterminate: Boolean) {
        val notification = buildProgressNotification(
            title = getString(R.string.app_name),
            text = text,
            progress = progress,
            indeterminate = indeterminate
        )
        if (!notificationsAllowed()) return
        notifySafely(NOTIFICATION_ID, notification)
    }

    private fun buildProgressNotification(
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean
    ): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(100, progress.coerceIn(0, 100), indeterminate)
            .setContentIntent(contentIntent())
            .build()
    }

    private fun postFinishedNotification(title: String, text: String) {
        if (!showNotifications) return
        if (!notificationsAllowed()) return
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(contentIntent())
            .build()
        notifySafely(FINISHED_NOTIFICATION_ID, notification)
    }

    /**
     * Notifications are skipped when the user turned them off and, on Android
     * 13+, when the runtime permission was not granted. Callers check this
     * before [notifySafely], which suppresses lint's repeated warning.
     */
    private fun notificationsAllowed(): Boolean {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    @SuppressLint("MissingPermission")
    private fun notifySafely(id: Int, notification: Notification) {
        // Guarded by notificationsAllowed() immediately above each call.
        NotificationManagerCompat.from(this).notify(id, notification)
    }

    private fun contentIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.download_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.download_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun stopSelfSafely() {
        if (isForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForeground = false
        }
        stopSelf()
    }

    companion object {
        private const val TAG = "DownloadService"
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 1001
        private const val FINISHED_NOTIFICATION_ID = 1002
        private const val EXTRA_PAYLOAD = "payload"
        private const val ACTION_START = "io.github.thecasualdevuk.onedownloader.action.START_DOWNLOAD"
        private const val ACTION_CANCEL = "io.github.thecasualdevuk.onedownloader.action.CANCEL_DOWNLOAD"
        private const val MAX_ATTEMPTS = 3
        private const val RETRY_DELAY_MS = 1_200L
        private const val PROGRESS_INTERVAL_MS = 150L
        private const val BUFFER_SIZE = 64 * 1024
        /** Progress split for the video + audio + mux + copy stages of a merge. */
        private const val VIDEO_SHARE = 0.55f
        private const val AUDIO_SHARE = 0.25f
        private const val MERGED_SHARE = 0.80f
        private const val MUX_SHARE = 0.12f
        private const val COPY_SHARE = 0.08f
        private val INVALID_FILE_CHARS = Regex("[^A-Za-z0-9._-]")
        private const val CDN_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"

        fun start(context: Context, payload: DownloadPayload) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PAYLOAD, Json.encodeToString(payload))
            }
            // The service is always foreground so a running batch survives the app
            // being backgrounded. "Show notifications" only controls the finished
            // notification.
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
