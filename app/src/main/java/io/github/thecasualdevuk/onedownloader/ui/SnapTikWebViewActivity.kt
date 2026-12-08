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
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import io.github.thecasualdevuk.onedownloader.network.DebugLogger
import io.github.thecasualdevuk.onedownloader.network.FastDlOutcome
import io.github.thecasualdevuk.onedownloader.network.ScrapedMedia
import io.github.thecasualdevuk.onedownloader.network.SnapTikWebBridge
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
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

/**
 * Transparent activity that drives https://snaptik.app in a real WebView.
 *
 * Flow: load the site -> type the TikTok link into `#url-input` -> tap the
 * form's submit button -> read the JSON body that the page's own script
 * fetches from `/api/extract`. The site solves its own client-side
 * verification, so the WebView only has to submit the form and capture the
 * response. Ads/trackers are blocked and if Cloudflare asks for a check the
 * WebView is revealed so the user can solve it before the flow continues.
 */
class SnapTikWebViewActivity : Activity() {

    companion object {
        const val EXTRA_REQUEST_ID = "extra_request_id"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_DEBUG_VISIBLE = "extra_debug_visible"
        const val EXTRA_LOG_ENABLED = "extra_log_enabled"
        const val EXTRA_BLOCK_ADS = "extra_block_ads"

        private const val TAG = "SnapTikWebView"
        private const val START_URL = "https://snaptik.app/en3"
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        private const val FORM_TIMEOUT_MS = 25_000L
        private const val RESULT_TIMEOUT_MS = 120_000L
        private const val POLL_INTERVAL_MS = 600L

        /** Ad and analytics hosts that are not needed for the download flow. */
        private val BLOCKED_HOSTS = listOf(
            "googlesyndication.com",
            "googleadservices.com",
            "doubleclick.net",
            "adservice.google.com",
            "googletagmanager.com",
            "google-analytics.com",
            "analytics.google.com",
            "fundingchoicesmessages.google.com",
            "cloudflareinsights.com",
            "mc.yandex.ru",
            "yandex.ru",
            "adsrvr.org",
            "criteo.com",
            "criteo.net",
            "taboola.com",
            "outbrain.com",
            "adnxs.com",
            "rubiconproject.com",
            "pubmatic.com",
            "smartadserver.com",
            "scorecardresearch.com",
            "quantserve.com",
            "moatads.com",
            "amazon-adsystem.com",
            "tag.ganet.ai"
        )
    }

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    private lateinit var banner: TextView
    private lateinit var logger: DebugLogger

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var requestId: String = ""
    private var targetUrl: String = ""
    private var debugVisible: Boolean = false
    private var blockAds: Boolean = false
    private var revealed: Boolean = false
    private var finished: Boolean = false
    private var pageLoadError: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        requestId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
        targetUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        debugVisible = intent.getBooleanExtra(EXTRA_DEBUG_VISIBLE, false)
        blockAds = intent.getBooleanExtra(EXTRA_BLOCK_ADS, false)
        val logEnabled = intent.getBooleanExtra(EXTRA_LOG_ENABLED, false)

        logger = DebugLogger(this, logEnabled)
        logger.log(TAG, "Activity started for $targetUrl (debug visible=$debugVisible)")

        if (requestId.isBlank() || targetUrl.isBlank()) {
            finishWith(FastDlOutcome.Error("Missing fetch request."))
            return
        }

        buildUi()
        configureWebView()
        setInteractive(debugVisible)

        webView.loadUrl(START_URL)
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
            text = "Complete the security check to continue. " +
                "The download list will appear automatically."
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

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: android.webkit.ConsoleMessage?): Boolean {
                message?.let {
                    logger.log(TAG, "[JS] ${it.message()} line:${it.lineNumber()} source:${it.sourceId()}")
                }
                return true
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val host = request?.url?.host?.lowercase().orEmpty()
                if (blockAds && host.isNotBlank() && isBlockedHost(host)) {
                    logger.log(TAG, "Blocked ${request?.url}")
                    return emptyResponse()
                }
                return null
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val host = request?.url?.host?.lowercase().orEmpty()
                // Keep the WebView on snaptik.app and Cloudflare's challenge frames.
                if (host.isBlank()) return true
                val allowed = host == "snaptik.app" ||
                    host.endsWith(".snaptik.app") ||
                    host == "cloudflare.com" ||
                    host.endsWith(".cloudflare.com")
                if (!allowed) {
                    logger.log(TAG, "Blocked navigation to ${request?.url}")
                }
                return !allowed
            }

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

    private fun isBlockedHost(host: String): Boolean =
        BLOCKED_HOSTS.any { blocked -> host == blocked || host.endsWith(".$blocked") }

    private fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    // ---------------------------------------------------------- Automation

    private suspend fun runAutomation() {
        try {
            val formDeadline = SystemClock.elapsedRealtime() + FORM_TIMEOUT_MS
            var formReady = false
            while (currentCoroutineContext().isActive && SystemClock.elapsedRealtime() < formDeadline) {
                val raw = evaluateJs(FORM_READY_JS)
                if (raw == "true") {
                    formReady = true
                    break
                }
                if (pageLoadError != null) break
                delay(300)
            }

            if (!formReady) {
                finishWith(
                    FastDlOutcome.Error(
                        pageLoadError?.let { "Could not load snaptik.app: $it" }
                            ?: "snaptik.app did not load. Check your internet connection and try again."
                    )
                )
                return
            }

            logger.log(TAG, "Search form ready; installing response capture")
            delay(250)
            val hook = evaluateJs(CAPTURE_HOOK_JS)
            logger.log(TAG, "Response capture: $hook")

            delay(200)
            val submit = evaluateJs(fillScript(targetUrl))
            logger.log(TAG, "Submit result: $submit")

            val resultDeadline = SystemClock.elapsedRealtime() + RESULT_TIMEOUT_MS
            var lastStage = ""
            while (currentCoroutineContext().isActive && SystemClock.elapsedRealtime() < resultDeadline) {
                delay(POLL_INTERVAL_MS)
                val raw = evaluateJs(POLL_JS) ?: continue
                val state = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                val stage = state.optString("stage")

                if (stage != lastStage) {
                    logger.log(TAG, "Stage: $stage")
                    lastStage = stage
                }

                when (stage) {
                    "done" -> {
                        val items = parseItems(state)
                        if (items.isEmpty()) {
                            finishWith(FastDlOutcome.Error("snaptik.app returned no downloadable media."))
                        } else {
                            state.optString("source").takeIf { it.isNotBlank() }?.let { source ->
                                logger.log(
                                    TAG,
                                    "Result source: $source (${state.optInt("count", items.size)} extracted)"
                                )
                            }
                            val author = state.optString("author").takeIf { it.isNotBlank() }
                            logger.log(TAG, "Found ${items.size} media item(s)")
                            finishWith(FastDlOutcome.Success(items, targetUrl, author))
                        }
                        return
                    }
                    "error" -> {
                        val message = state.optString("message")
                            .ifBlank { "snaptik.app could not read this link." }
                        finishWith(FastDlOutcome.Error(message))
                        return
                    }
                    "captcha" -> revealForCaptcha()
                }
            }

            finishWith(
                FastDlOutcome.Error(
                    "snaptik.app did not return results in time. The link may be private, " +
                        "expired, or the service is busy. Try again in a moment."
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Automation failed", e)
            logger.logError(TAG, "Automation failed", e)
            finishWith(FastDlOutcome.Error(e.message ?: "Could not read the download links."))
        }
    }

    private fun revealForCaptcha() {
        if (revealed) return
        revealed = true
        logger.log(TAG, "CAPTCHA detected; revealing WebView")
        setInteractive(true)
        webView.alpha = 1f
        banner.visibility = View.VISIBLE
    }

    private fun parseItems(state: JSONObject): List<ScrapedMedia> {
        val array = state.optJSONArray("items") ?: return emptyList()
        val items = ArrayList<ScrapedMedia>(array.length())
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i) ?: continue
            val href = entry.optString("href")
            if (href.isBlank()) continue
            items += ScrapedMedia(
                downloadUrl = href,
                thumbUrl = entry.optString("thumb").takeIf { it.isNotBlank() },
                isVideo = entry.optBoolean("video"),
                fileName = null
            )
        }
        return items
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

    private fun fillScript(url: String): String {
        val quoted = JSONObject.quote(url)
        return """
            (function() {
              try {
                var input = document.querySelector('#url-input');
                var form = document.querySelector('#download-form');
                var button = form && form.querySelector('button[type="submit"]');
                if (!input || !button) return 'no-form';
                var setter = Object.getOwnPropertyDescriptor(
                  window.HTMLInputElement.prototype, 'value'
                ).set;
                setter.call(input, $quoted);
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.dispatchEvent(new Event('change', { bubbles: true }));
                if (button.disabled) button.disabled = false;
                button.click();
                return 'clicked';
              } catch (e) {
                return 'error: ' + e;
              }
            })()
        """.trimIndent()
    }

    // -------------------------------------------------------------- Finish

    private fun finishWith(outcome: FastDlOutcome) {
        if (finished) return
        finished = true
        when (outcome) {
            is FastDlOutcome.Success ->
                logger.log(TAG, "Success: ${outcome.items.size} item(s)")
            is FastDlOutcome.Error ->
                logger.logError(TAG, "Failed: ${outcome.message}")
            FastDlOutcome.Cancelled ->
                logger.log(TAG, "Cancelled")
        }
        logger.close()
        SnapTikWebBridge.complete(requestId, outcome)
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onBackPressed() {
        if (!finished) {
            finished = true
            logger.log(TAG, "Cancelled by user")
            logger.close()
            SnapTikWebBridge.complete(requestId, FastDlOutcome.Cancelled)
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        if (!finished) {
            logger.log(TAG, "Destroyed before a result")
            logger.close()
            SnapTikWebBridge.complete(requestId, FastDlOutcome.Cancelled)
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

    private val FORM_READY_JS = """
        (function() {
          try {
            return !!(document.querySelector('#url-input') &&
                      document.querySelector('#download-form button[type="submit"]'));
          } catch (e) { return false; }
        })()
    """.trimIndent()

    /**
     * Wraps `fetch`/XHR so the page's own `/api/extract` payload can be read.
     * The site's client-side verification runs in its own script; the hook only
     * records the response that script receives.
     */
    private val CAPTURE_HOOK_JS = """
        (function() {
          try {
            if (window.__odSnapTikHook) return 'already';
            window.__odSnapTikHook = true;
            window.__odSnapTikResponses = [];

            function remember(url, text) {
              try {
                if (!url || url.indexOf('/api/') === -1) return;
                window.__odSnapTikResponses.push({ url: url, body: JSON.parse(text) });
                if (window.__odSnapTikResponses.length > 8) window.__odSnapTikResponses.shift();
              } catch (e) {}
            }

            var originalFetch = window.fetch;
            if (originalFetch) {
              window.fetch = function() {
                var result = originalFetch.apply(this, arguments);
                try {
                  result.then(function(response) {
                    try {
                      if (!response || !response.clone) return;
                      var url = response.url || '';
                      if (url.indexOf('/api/') === -1) return;
                      response.clone().text().then(function(text) {
                        remember(url, text);
                      });
                    } catch (e) {}
                  });
                } catch (e) {}
                return result;
              };
            }

            var originalOpen = XMLHttpRequest.prototype.open;
            XMLHttpRequest.prototype.open = function(method, url) {
              this.__odUrl = url;
              return originalOpen.apply(this, arguments);
            };

            var originalSend = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.send = function() {
              var xhr = this;
              xhr.addEventListener('load', function() {
                try { remember(xhr.__odUrl, xhr.responseText); } catch (e) {}
              });
              return originalSend.apply(this, arguments);
            };

            return 'installed';
          } catch (e) {
            return 'error: ' + e;
          }
        })()
    """.trimIndent()

    private val POLL_JS = """
        (function() {
          try {
            var ads = document.querySelectorAll('.ad-modal, .fallback-ads');
            for (var a = 0; a < ads.length; a++) { ads[a].style.display = 'none'; }

            function captures() { return window.__odSnapTikResponses || []; }

            function extractBody() {
              var list = captures();
              for (var i = list.length - 1; i >= 0; i--) {
                var entry = list[i];
                if (!entry || !entry.url) continue;
                if (entry.url.indexOf('/api/extract') === -1) continue;
                return entry.body;
              }
              return null;
            }

            function normalize(body) {
              if (!body || body.success !== true || !body.data) return null;
              var d = body.data;
              var items = [];

              // Photo posts / slideshows expose an images[] array.
              var images = d.images || d.photos || d.slides;
              if (images && images.length) {
                for (var i = 0; i < images.length; i++) {
                  var im = images[i] || {};
                  var href = im.downloadUrl || im.url || im.src;
                  if (!href) continue;
                  items.push({
                    href: href,
                    thumb: im.thumbnail || im.url || href,
                    video: false
                  });
                }
              }

              // Videos (and a rendered slideshow fallback) use a single downloadUrl.
              if (items.length === 0) {
                var url = d.downloadUrl || d.videoUrl || d.url;
                if (url) {
                  var lower = String(url).toLowerCase();
                  var isVideo = d.type === 'video' || d.type === 'reel' ||
                    lower.indexOf('.mp4') !== -1 ||
                    lower.indexOf('rapidcdn') !== -1 ||
                    lower.indexOf('convert.snapxcdn') !== -1;
                  items.push({ href: url, thumb: d.thumbnail || '', video: isVideo });
                }
              }

              if (items.length === 0) return null;

              var author = '';
              if (d.author) author = d.author.username || d.author.unique_id || '';
              return { items: items, author: String(author).replace(/^@/, '') };
            }

            var body = extractBody();
            if (body) {
              if (body.success === false) {
                return { stage: 'error', message: body.error || 'TikTok could not read this link.' };
              }
              var norm = normalize(body);
              if (norm) {
                return {
                  stage: 'done',
                  items: norm.items,
                  author: norm.author,
                  source: 'capture',
                  count: norm.items.length
                };
              }
            }

            // DOM fallback for photo posts if the response was not captured.
            var grid = document.querySelector('#carousel-grid');
            if (grid && !grid.classList.contains('hidden')) {
              var imgs = grid.querySelectorAll('img');
              var domItems = [];
              for (var j = 0; j < imgs.length; j++) {
                var src = imgs[j].getAttribute('src');
                if (src) domItems.push({ href: src, thumb: src, video: false });
              }
              if (domItems.length > 0) {
                return {
                  stage: 'done',
                  items: domItems,
                  author: '',
                  source: 'dom',
                  count: domItems.length
                };
              }
            }

            var challenge = document.querySelector(
              'iframe[src*="challenges.cloudflare.com"], .cf-turnstile'
            );
            if (challenge) {
              var rect = challenge.getBoundingClientRect();
              var style = window.getComputedStyle(challenge);
              if (rect.height > 10 && rect.width > 10 &&
                  style.visibility !== 'hidden' && style.display !== 'none') {
                return { stage: 'captcha' };
              }
            }

            return { stage: 'loading' };
          } catch (e) {
            return { stage: 'loading' };
          }
        })()
    """.trimIndent()
}
