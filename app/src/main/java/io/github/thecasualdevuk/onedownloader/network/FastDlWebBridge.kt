package io.github.thecasualdevuk.onedownloader.network

import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.thecasualdevuk.onedownloader.ui.FastDlWebViewActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** One media entry scraped from the fastdl.app result list. */
data class ScrapedMedia(
    /** Signed `media.fastdl.app/get?...` URL used for both preview and download. */
    val downloadUrl: String,
    val thumbUrl: String?,
    val isVideo: Boolean,
    /** Original filename from the URL (`filename=` query parameter), if present. */
    val fileName: String?
)

sealed class FastDlOutcome {
    data class Success(
        val items: List<ScrapedMedia>,
        val sourceUrl: String,
        /** Author handle read from fastdl.app's own response; null if unavailable. */
        val author: String?
    ) : FastDlOutcome()
    data class Error(val message: String) : FastDlOutcome()
    object Cancelled : FastDlOutcome()
}

/**
 * Bridge between the fetch coroutine and [FastDlWebViewActivity].
 *
 * A WebView has to live inside a window, and a CAPTCHA has to be shown to the
 * user, so the actual work happens in a transparent activity. This object keeps
 * exactly one in-flight request and hands its result back to the caller.
 */
object FastDlWebBridge {

    private const val TAG = "FastDlWebBridge"
    private const val FETCH_TIMEOUT_MS = 180_000L

    private val pending = AtomicReference<PendingRequest?>(null)

    private class PendingRequest(
        val id: String,
        val deferred: CompletableDeferred<FastDlOutcome>
    )

    suspend fun fetch(
        context: Context,
        url: String,
        showWebView: Boolean,
        logEnabled: Boolean,
        blockAdsAndTrackers: Boolean
    ): FastDlOutcome =
        fetchInternal(context, url, "post", showWebView, logEnabled, blockAdsAndTrackers)

    suspend fun fetchProfilePhoto(
        context: Context,
        url: String,
        showWebView: Boolean,
        logEnabled: Boolean,
        blockAdsAndTrackers: Boolean
    ): FastDlOutcome =
        fetchInternal(context, url, "profile", showWebView, logEnabled, blockAdsAndTrackers)

    suspend fun fetchStories(
        context: Context,
        url: String,
        showWebView: Boolean,
        logEnabled: Boolean,
        blockAdsAndTrackers: Boolean
    ): FastDlOutcome =
        fetchInternal(context, url, "stories", showWebView, logEnabled, blockAdsAndTrackers)

    private suspend fun fetchInternal(
        context: Context,
        url: String,
        mode: String,
        showWebView: Boolean,
        logEnabled: Boolean,
        blockAdsAndTrackers: Boolean
    ): FastDlOutcome {
        val request = PendingRequest(UUID.randomUUID().toString(), CompletableDeferred())
        if (!pending.compareAndSet(null, request)) {
            return FastDlOutcome.Error("Another fetch is already running. Wait for it to finish.")
        }

        return try {
            withContext(Dispatchers.Main) {
                val intent = Intent(context, FastDlWebViewActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(FastDlWebViewActivity.EXTRA_REQUEST_ID, request.id)
                    putExtra(FastDlWebViewActivity.EXTRA_URL, url)
                    putExtra(FastDlWebViewActivity.EXTRA_MODE, mode)
                    putExtra(FastDlWebViewActivity.EXTRA_DEBUG_VISIBLE, showWebView)
                    putExtra(FastDlWebViewActivity.EXTRA_LOG_ENABLED, logEnabled)
                    putExtra(FastDlWebViewActivity.EXTRA_BLOCK_ADS, blockAdsAndTrackers)
                }
                context.startActivity(intent)
            }
            withTimeoutOrNull(FETCH_TIMEOUT_MS) { request.deferred.await() }
                ?: FastDlOutcome.Error("fastdl.app took too long to respond. Check your connection and try again.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch fetch", e)
            val logger = DebugLogger(context, logEnabled)
            logger.logError(TAG, "Failed to launch WebView fetch", e)
            logger.close()
            FastDlOutcome.Error(e.message ?: "Could not open the downloader.")
        } finally {
            pending.compareAndSet(request, null)
        }
    }

    /** Called by the activity once it has a result (or was cancelled). */
    fun complete(requestId: String, outcome: FastDlOutcome) {
        val request = pending.get() ?: return
        if (request.id != requestId) return
        request.deferred.complete(outcome)
    }
}
