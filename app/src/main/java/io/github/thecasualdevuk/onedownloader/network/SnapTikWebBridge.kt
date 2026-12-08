package io.github.thecasualdevuk.onedownloader.network

import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.thecasualdevuk.onedownloader.ui.SnapTikWebViewActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * Bridge between the fetch coroutine and [SnapTikWebViewActivity].
 *
 * Mirrors [FastDlWebBridge]: the WebView has to live inside a window and a
 * CAPTCHA has to be shown to the user, so the actual work happens in a
 * transparent activity. This object keeps exactly one in-flight TikTok request
 * and hands its result back to the caller.
 */
object SnapTikWebBridge {

    private const val TAG = "SnapTikWebBridge"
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
    ): FastDlOutcome {
        val request = PendingRequest(UUID.randomUUID().toString(), CompletableDeferred())
        if (!pending.compareAndSet(null, request)) {
            return FastDlOutcome.Error("Another TikTok fetch is already running. Wait for it to finish.")
        }

        return try {
            withContext(Dispatchers.Main) {
                val intent = Intent(context, SnapTikWebViewActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(SnapTikWebViewActivity.EXTRA_REQUEST_ID, request.id)
                    putExtra(SnapTikWebViewActivity.EXTRA_URL, url)
                    putExtra(SnapTikWebViewActivity.EXTRA_DEBUG_VISIBLE, showWebView)
                    putExtra(SnapTikWebViewActivity.EXTRA_LOG_ENABLED, logEnabled)
                    putExtra(SnapTikWebViewActivity.EXTRA_BLOCK_ADS, blockAdsAndTrackers)
                }
                context.startActivity(intent)
            }
            withTimeoutOrNull(FETCH_TIMEOUT_MS) { request.deferred.await() }
                ?: FastDlOutcome.Error("snaptik.app took too long to respond. Check your connection and try again.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch fetch", e)
            val logger = DebugLogger(context, logEnabled)
            logger.logError(TAG, "Failed to launch WebView fetch", e)
            logger.close()
            FastDlOutcome.Error(e.message ?: "Could not open the TikTok downloader.")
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
