package io.github.thecasualdevuk.onedownloader.network

import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.thecasualdevuk.onedownloader.ui.CobaltSessionWebViewActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** A short-lived cobalt session token minted by the WebView. */
data class CobaltSession(
    val token: String,
    /** Absolute expiry, in epoch seconds. */
    val expiresAtEpochSeconds: Long
)

sealed class CobaltSessionOutcome {
    data class Success(val session: CobaltSession) : CobaltSessionOutcome()
    data class Error(val message: String) : CobaltSessionOutcome()
    object Cancelled : CobaltSessionOutcome()
}

/**
 * Bridge between the fetch coroutine and [CobaltSessionWebViewActivity].
 *
 * The cobalt instance protects its API with Cloudflare Turnstile, so a real
 * browser context is needed to mint a session JWT. The activity does that and
 * hands the token back here; all API calls and parsing then happen natively.
 */
object CobaltSessionBridge {

    private const val TAG = "CobaltSessionBridge"
    private const val TIMEOUT_MS = 90_000L

    private val pending = AtomicReference<PendingRequest?>(null)

    private class PendingRequest(
        val id: String,
        val deferred: CompletableDeferred<CobaltSessionOutcome>
    )

    suspend fun request(
        context: Context,
        frontendUrl: String,
        sessionUrl: String,
        showWebView: Boolean,
        logEnabled: Boolean
    ): CobaltSessionOutcome {
        val request = PendingRequest(UUID.randomUUID().toString(), CompletableDeferred())
        if (!pending.compareAndSet(null, request)) {
            return CobaltSessionOutcome.Error("The download service is already being prepared.")
        }

        return try {
            withContext(Dispatchers.Main) {
                val intent = Intent(context, CobaltSessionWebViewActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(CobaltSessionWebViewActivity.EXTRA_REQUEST_ID, request.id)
                    putExtra(CobaltSessionWebViewActivity.EXTRA_START_URL, frontendUrl)
                    putExtra(CobaltSessionWebViewActivity.EXTRA_SESSION_URL, sessionUrl)
                    putExtra(CobaltSessionWebViewActivity.EXTRA_DEBUG_VISIBLE, showWebView)
                    putExtra(CobaltSessionWebViewActivity.EXTRA_LOG_ENABLED, logEnabled)
                }
                context.startActivity(intent)
            }
            withTimeoutOrNull(TIMEOUT_MS) { request.deferred.await() }
                ?: CobaltSessionOutcome.Error(
                    "The download service took too long to verify this device. Try again."
                )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch session WebView", e)
            CobaltSessionOutcome.Error(e.message ?: "Could not open the download service.")
        } finally {
            pending.compareAndSet(request, null)
        }
    }

    /** Called by the activity once it has a token or has given up. */
    fun complete(requestId: String, outcome: CobaltSessionOutcome) {
        val request = pending.get() ?: return
        if (request.id != requestId) return
        request.deferred.complete(outcome)
    }
}
