package io.github.thecasualdevuk.onedownloader.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import io.github.thecasualdevuk.onedownloader.network.CobaltSession
import io.github.thecasualdevuk.onedownloader.network.CobaltSessionBridge
import io.github.thecasualdevuk.onedownloader.network.CobaltSessionOutcome
import io.github.thecasualdevuk.onedownloader.network.DebugLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Transparent activity that mints a cobalt API session token.
 *
 * The public cobalt instance protects its API with Cloudflare Turnstile, so
 * requests need a short-lived JWT from `/session`. We load the site in a real
 * WebView, let Turnstile solve itself, then call `/session` from the page
 * context (where the Turnstile token is available) and hand the JWT back to the
 * native client. If the check needs a tap, the WebView is revealed so the user
 * can complete it.
 */
class CobaltSessionWebViewActivity : Activity() {

    companion object {
        const val EXTRA_REQUEST_ID = "extra_request_id"
        const val EXTRA_START_URL = "extra_start_url"
        const val EXTRA_SESSION_URL = "extra_session_url"
        const val EXTRA_DEBUG_VISIBLE = "extra_debug_visible"
        const val EXTRA_LOG_ENABLED = "extra_log_enabled"

        private const val TAG = "CobaltSessionWebView"
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        private const val TOKEN_TIMEOUT_MS = 35_000L
        private const val SESSION_TIMEOUT_MS = 20_000L
        private const val REVEAL_AFTER_MS = 7_000L
        private const val POLL_INTERVAL_MS = 500L

        private const val DEFAULT_SESSION_TTL_SECONDS = 300L
    }

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var banner: TextView
    private lateinit var logger: DebugLogger

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var requestId: String = ""
    private var startUrl: String = ""
    private var sessionUrl: String = ""
    private var debugVisible: Boolean = false
    private var revealed: Boolean = false
    private var finished: Boolean = false
    private var pageLoadError: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        requestId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
        startUrl = intent.getStringExtra(EXTRA_START_URL).orEmpty()
        sessionUrl = intent.getStringExtra(EXTRA_SESSION_URL).orEmpty()
        debugVisible = intent.getBooleanExtra(EXTRA_DEBUG_VISIBLE, false)
        val logEnabled = intent.getBooleanExtra(EXTRA_LOG_ENABLED, false)

        logger = DebugLogger(this, logEnabled)
        logger.log(TAG, "Activity started (debug visible=$debugVisible)")

        if (requestId.isBlank()) {
            finishWith(CobaltSessionOutcome.Error("Missing session request."))
            return
        }
        if (startUrl.isBlank() || sessionUrl.isBlank()) {
            finishWith(CobaltSessionOutcome.Error("Missing download service address."))
            return
        }

        buildUi()
        configureWebView()
        setInteractive(debugVisible)

        webView.loadUrl(startUrl)
        scope.launch { runAutomation() }
    }

    // ---------------------------------------------------------------- UI

    private fun buildUi() {
        root = FrameLayout(this).apply {
            setBackgroundColor(if (debugVisible) Color.WHITE else Color.TRANSPARENT)
        }

        webView = WebView(this).apply {
            alpha = if (debugVisible) 1f else 0f
            setBackgroundColor(Color.WHITE)
        }
        root.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        banner = TextView(this).apply {
            text = "Verifying the download service… If a security check appears, tap it to continue."
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(235, 20, 20, 20))
            textSize = 14f
            gravity = Gravity.CENTER
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            visibility = View.GONE
        }
        root.addView(
            banner,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )

        setContentView(root)
    }

    private fun setInteractive(enabled: Boolean) {
        if (enabled) {
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            )
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            )
        }
    }

    // ------------------------------------------------------------- WebView

    @Suppress("SetJavaScriptEnabled")
    private fun configureWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.loadsImagesAutomatically = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.userAgentString = MOBILE_UA

        // Turnstile needs third-party cookies to issue a token.
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: android.webkit.ConsoleMessage?): Boolean {
                message?.let {
                    logger.log(TAG, "[JS] ${it.message()} line:${it.lineNumber()}")
                }
                return true
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                logger.log(TAG, "Page finished: $url")
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    pageLoadError = error?.description?.toString() ?: "Page load failed"
                    logger.logError(TAG, "Main frame error: $pageLoadError")
                }
            }
        }
    }

    // ---------------------------------------------------------- Automation

    private suspend fun runAutomation() {
        try {
            val startedAt = SystemClock.elapsedRealtime()
            val tokenDeadline = startedAt + TOKEN_TIMEOUT_MS
            var turnstileToken: String? = null

            while (currentCoroutineContext().isActive &&
                SystemClock.elapsedRealtime() < tokenDeadline
            ) {
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                if (!revealed && !debugVisible && elapsed > REVEAL_AFTER_MS) {
                    reveal()
                }

                val state = evaluateState(TURNSTILE_JS)
                when (state?.optString("status")) {
                    "ready" -> {
                        turnstileToken = state.optString("token").takeIf { it.isNotBlank() }
                        if (turnstileToken != null) break
                    }
                    "error" -> {
                        logger.logError(TAG, "Turnstile error: ${state.optString("message")}")
                    }
                }

                if (pageLoadError != null) break
                delay(POLL_INTERVAL_MS)
            }

            if (turnstileToken == null) {
                val reason = pageLoadError
                finishWith(
                    CobaltSessionOutcome.Error(
                        if (reason != null) {
                            "Could not reach the download service: $reason"
                        } else {
                            "The download service couldn't verify this device. Try again."
                        }
                    )
                )
                return
            }

            logger.log(TAG, "Turnstile solved; requesting session token")
            evaluateJs(sessionScript(turnstileToken))

            val sessionDeadline = SystemClock.elapsedRealtime() + SESSION_TIMEOUT_MS
            while (currentCoroutineContext().isActive &&
                SystemClock.elapsedRealtime() < sessionDeadline
            ) {
                val state = evaluateState(SESSION_RESULT_JS)
                if (state != null) {
                    when {
                        state.has("token") -> {
                            val token = state.optString("token")
                            val ttl = state.optLong("exp", DEFAULT_SESSION_TTL_SECONDS)
                                .let { if (it <= 0) DEFAULT_SESSION_TTL_SECONDS else it }
                            if (token.isNotBlank()) {
                                val expiresAt = System.currentTimeMillis() / 1000 + ttl
                                logger.log(TAG, "Session minted (ttl=${ttl}s)")
                                finishWith(
                                    CobaltSessionOutcome.Success(CobaltSession(token, expiresAt))
                                )
                                return
                            }
                        }
                        state.optString("status") == "error" -> {
                            val code = state.optJSONObject("error")
                                ?.optString("code")
                                .orEmpty()
                            val message = state.optString("message")
                            logger.logError(TAG, "Session error: $code $message")
                            finishWith(
                                CobaltSessionOutcome.Error(
                                    if (message.isNotBlank()) message
                                    else "The download service couldn't create a session."
                                )
                            )
                            return
                        }
                    }
                }
                delay(POLL_INTERVAL_MS)
            }

            finishWith(
                CobaltSessionOutcome.Error(
                    "The download service didn't finish verifying this device. Try again."
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Automation failed", e)
            logger.logError(TAG, "Automation failed", e)
            finishWith(
                CobaltSessionOutcome.Error(e.message ?: "Could not prepare the download service.")
            )
        }
    }

    private fun reveal() {
        if (revealed) return
        revealed = true
        logger.log(TAG, "Revealing WebView so the verification can be completed")
        setInteractive(true)
        webView.alpha = 1f
        banner.visibility = View.VISIBLE
    }

    private fun sessionScript(turnstileToken: String): String {
        val quotedToken = JSONObject.quote(turnstileToken)
        val quotedUrl = JSONObject.quote(sessionUrl)
        return """
            (function() {
              try {
                var token = $quotedToken;
                window.__odCobaltSession = null;
                fetch($quotedUrl, {
                  method: 'POST',
                  headers: { 'cf-turnstile-response': token }
                }).then(function(r) { return r.json(); })
                  .then(function(j) { window.__odCobaltSession = j; })
                  .catch(function(e) {
                    window.__odCobaltSession = {
                      status: 'error',
                      error: { code: 'error.api.unreachable' },
                      message: String(e)
                    };
                  });
                return { status: 'started' };
              } catch (e) {
                return { status: 'error', message: String(e) };
              }
            })()
        """.trimIndent()
    }

    private suspend fun evaluateState(script: String): JSONObject? {
        val raw = evaluateJs(script) ?: return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    private suspend fun evaluateJs(script: String): String? =
        suspendCancellableCoroutine { cont ->
            try {
                webView.evaluateJavascript(script) { value ->
                    if (cont.isActive) cont.resume(value)
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }

    // -------------------------------------------------------------- Finish

    private fun finishWith(outcome: CobaltSessionOutcome) {
        if (finished) return
        finished = true
        when (outcome) {
            is CobaltSessionOutcome.Success -> logger.log(TAG, "Success")
            is CobaltSessionOutcome.Error -> logger.logError(TAG, "Failed: ${outcome.message}")
            CobaltSessionOutcome.Cancelled -> logger.log(TAG, "Cancelled")
        }
        logger.close()
        CobaltSessionBridge.complete(requestId, outcome)
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onBackPressed() {
        if (!finished) {
            finished = true
            logger.log(TAG, "Cancelled by user")
            logger.close()
            CobaltSessionBridge.complete(requestId, CobaltSessionOutcome.Cancelled)
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onDestroy() {
        if (!finished) {
            logger.log(TAG, "Destroyed before a result")
            logger.close()
            CobaltSessionBridge.complete(requestId, CobaltSessionOutcome.Cancelled)
        }
        scope.cancel()
        if (this::root.isInitialized && this::webView.isInitialized) {
            try {
                root.removeView(webView)
                webView.stopLoading()
                webView.destroy()
            } catch (e: Exception) {
                Log.w(TAG, "WebView cleanup failed: ${e.message}")
            }
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------- Scripts

    private val TURNSTILE_JS = """
        (function() {
          try {
            var el = document.getElementById('turnstile-widget');
            if (!window.turnstile || !el) return { status: 'loading' };
            var token = window.turnstile.getResponse(el);
            if (!token) return { status: 'loading' };
            return { status: 'ready', token: token };
          } catch (e) {
            return { status: 'error', message: String(e) };
          }
        })()
    """.trimIndent()

    private val SESSION_RESULT_JS = """
        (function() {
          try {
            var s = window.__odCobaltSession;
            if (!s) return { status: 'pending' };
            return s;
          } catch (e) {
            return { status: 'error', message: String(e) };
          }
        })()
    """.trimIndent()
}
