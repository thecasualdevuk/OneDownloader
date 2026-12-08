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
import io.github.thecasualdevuk.onedownloader.network.FastDlWebBridge
import io.github.thecasualdevuk.onedownloader.network.ScrapedMedia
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
 * Transparent activity that drives https://fastdl.app in a real WebView.
 *
 * Flow: load the site -> type the Instagram link into `#search-form-input` ->
 * tap `#searchFormButton` -> poll the rendered result list and read the signed
 * `media.fastdl.app` download links. Ads/trackers are blocked, ad overlays are
 * removed, and if Cloudflare asks for a Turnstile check the WebView is revealed
 * so the user can solve it before the flow continues automatically.
 *
 * Modes:
 * - POST (default): main page, fetches posts/reels/carousels
 * - PROFILE: viewer page (/en3yO/instagram-anonymously-viewer), fetches profile photo
 * - STORIES: viewer page, clicks "stories" tab, fetches stories via /api/v2/instagram/stories
 */
class FastDlWebViewActivity : Activity() {

    companion object {
        const val EXTRA_REQUEST_ID = "extra_request_id"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_DEBUG_VISIBLE = "extra_debug_visible"
        const val EXTRA_LOG_ENABLED = "extra_log_enabled"
        const val EXTRA_BLOCK_ADS = "extra_block_ads"
        const val EXTRA_MODE = "extra_mode" // "post" | "profile" | "stories"

        private const val TAG = "FastDlWebView"
        private const val START_URL_POST = "https://fastdl.app/"
        private const val START_URL_VIEWER = "https://fastdl.app/en3yO/instagram-anonymously-viewer"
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
            "amazon-adsystem.com"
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
    private var mode: String = "post" // "post" | "profile" | "stories"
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
        mode = intent.getStringExtra(EXTRA_MODE)?.takeIf { it.isNotBlank() } ?: "post"
        val logEnabled = intent.getBooleanExtra(EXTRA_LOG_ENABLED, false)

        logger = DebugLogger(this, logEnabled)
        logger.log(TAG, "Activity started for $targetUrl (mode=$mode, debug visible=$debugVisible)")

        if (requestId.isBlank() || targetUrl.isBlank()) {
            finishWith(FastDlOutcome.Error("Missing fetch request."))
            return
        }

        buildUi()
        configureWebView()
        setInteractive(debugVisible)

        val startUrl = if (mode == "post") START_URL_POST else START_URL_VIEWER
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
                val url = request?.url?.toString().orEmpty()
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
                // Keep the WebView on fastdl.app and Cloudflare's challenge frames.
                if (host.isBlank()) return true
                val allowed = host == "fastdl.app" ||
                    host.endsWith(".fastdl.app") ||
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
                        pageLoadError?.let { "Could not load fastdl.app: $it" }
                            ?: "fastdl.app did not load. Check your internet connection and try again."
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

            // For stories mode: wait for initial load, then click stories tab
            if (mode == "stories") {
                val clicked = waitForInitialLoadAndClickStoriesTab()
                if (!clicked) {
                    finishWith(FastDlOutcome.Error("Could not navigate to stories tab."))
                    return
                }
            }

            val pollJs = when (mode) {
                "profile" -> POLL_JS_PROFILE
                "stories" -> POLL_JS_STORIES
                else -> POLL_JS
            }
            val resultDeadline = SystemClock.elapsedRealtime() + RESULT_TIMEOUT_MS
            var lastStage = ""
            while (currentCoroutineContext().isActive && SystemClock.elapsedRealtime() < resultDeadline) {
                delay(POLL_INTERVAL_MS)
                val raw = evaluateJs(pollJs) ?: continue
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
                            finishWith(FastDlOutcome.Error("fastdl.app returned no downloadable media."))
                        } else {
                            state.optString("source").takeIf { it.isNotBlank() }?.let { source ->
                                logger.log(
                                    TAG,
                                    "Result source: $source (${state.optInt("count", items.size)} extracted)"
                                )
                            }
                            val author = state.optString("author").takeIf { it.isNotBlank() }
                            if (author != null) {
                                logger.log(TAG, "Author from fastdl response: $author")
                            } else {
                                logger.log(TAG, "Author not present in fastdl response")
                            }
                            logger.log(TAG, "Found ${items.size} media item(s)")
                            finishWith(FastDlOutcome.Success(items, targetUrl, author))
                        }
                        return
                    }
                    "error" -> {
                        val message = state.optString("message")
                            .ifBlank { "fastdl.app could not read this link." }
                        finishWith(FastDlOutcome.Error(message))
                        return
                    }
                    "captcha" -> revealForCaptcha()
                }
            }

            finishWith(
                FastDlOutcome.Error(
                    "fastdl.app did not return results in time. The link may be private, " +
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

    /**
     * For stories mode: wait for the initial profile load (userInfo + posts),
     * then click the "stories" tab button.
     */
    private suspend fun waitForInitialLoadAndClickStoriesTab(): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 30_000L // 30s to load initial profile
        var initialLoaded = false

        // Wait for userInfo response (profile loaded)
        while (currentCoroutineContext().isActive && SystemClock.elapsedRealtime() < deadline) {
            delay(POLL_INTERVAL_MS)
            val raw = evaluateJs(POLL_JS_PROFILE) ?: continue
            val state = runCatching { JSONObject(raw) }.getOrNull() ?: continue
            val stage = state.optString("stage")

            if (stage == "done" || stage == "error") {
                initialLoaded = true
                break
            }
            if (stage == "captcha") {
                revealForCaptcha()
                // Wait a bit more for user to solve
                delay(5000)
            }
        }

        if (!initialLoaded) {
            logger.log(TAG, "Initial profile load timed out")
            return false
        }

        logger.log(TAG, "Initial profile loaded; clicking stories tab")
        delay(1000) // Let UI settle

        // Click the stories tab
        val clickResult = evaluateJs(CLICK_STORIES_TAB_JS)
        logger.log(TAG, "Stories tab click: $clickResult")

        // Wait a bit for stories to load
        delay(2000)
        return true
    }

    private val CLICK_STORIES_TAB_JS = """
        (function() {
          try {
            var btns = document.querySelectorAll('.tabs-component__button, .tab-button, [role="tab"]');
            for (var i = 0; i < btns.length; i++) {
              var text = (btns[i].innerText || btns[i].textContent || '').trim().toLowerCase();
              if (text === 'stories' || text === 'story') {
                btns[i].click();
                return 'clicked: ' + text;
              }
            }
            return 'no-stories-tab';
          } catch (e) {
            return 'error: ' + e;
          }
        })()
    """.trimIndent()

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
                fileName = fileNameFrom(href)
            )
        }
        return items
    }

    private fun fileNameFrom(href: String): String? =
        runCatching {
            android.net.Uri.parse(href).getQueryParameter("filename")
        }.getOrNull()?.takeIf { it.isNotBlank() }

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
                var input = document.querySelector('#search-form-input');
                var button = document.querySelector('#searchFormButton');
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
        FastDlWebBridge.complete(requestId, outcome)
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onBackPressed() {
        if (!finished) {
            finished = true
            logger.log(TAG, "Cancelled by user")
            logger.close()
            FastDlWebBridge.complete(requestId, FastDlOutcome.Cancelled)
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        if (!finished) {
            logger.log(TAG, "Destroyed before a result")
            logger.close()
            FastDlWebBridge.complete(requestId, FastDlOutcome.Cancelled)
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
            var app = document.querySelector('#app');
            return !!(document.querySelector('#search-form-input') &&
                      document.querySelector('#searchFormButton') &&
                      app && app.__vue_app__);
          } catch (e) { return false; }
        })()
    """.trimIndent()

    /**
     * Wraps `fetch`/XHR so the page's own `/api/convert` payload can be read.
     *
     * The result DOM does not render the author for a `/p/<code>/` link, but the
     * payload the page receives carries `meta.username`. This hook is installed
     * after the form is ready and before the search is submitted, so it sees the
     * request that the site itself makes (including any retry after a CAPTCHA).
     */
    private val CAPTURE_HOOK_JS = """
        (function() {
          try {
            if (window.__odFastDlHook) return 'already';
            window.__odFastDlHook = true;
            window.__odFastDlResponses = [];

            function remember(url, text) {
              try {
                if (!url || url.indexOf('/api/') === -1) return;
                window.__odFastDlResponses.push({ url: url, body: JSON.parse(text) });
                if (window.__odFastDlResponses.length > 8) window.__odFastDlResponses.shift();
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

            function captures() { return window.__odFastDlResponses || []; }

            function metaOf(body) {
              if (Array.isArray(body)) return body.length ? body[0].meta : null;
              if (body && body.meta) return body.meta;
              if (body && Array.isArray(body.result)) {
                return body.result.length ? body.result[0].meta : null;
              }
              if (body && body.result && body.result.meta) return body.result.meta;
              if (body && Array.isArray(body.data)) {
                return body.data.length ? body.data[0].meta : null;
              }
              if (body && body.data && body.data.meta) return body.data.meta;
              return null;
            }

            function authorFromCaptures() {
              var list = captures();
              for (var i = list.length - 1; i >= 0; i--) {
                var meta = metaOf(list[i].body);
                if (!meta) continue;
                var user = meta.username ||
                  (meta.author && (meta.author.unique_id || meta.author.username));
                if (user) return String(user).replace(/^@/, '');
              }
              return '';
            }

            function lastCaptureIsChallenge() {
              var list = captures();
              if (!list.length) return false;
              var body = list[list.length - 1].body;
              return !!(body && (body.code === 'CAPTCHA_REQUIRED' || body.challenge));
            }

            /**
             * FastDL's result component only renders 6 items at a time and loads
             * more from a scroll sentinel, so the DOM can show 6 of a 12- or
             * 20-item carousel. Its Vue state holds the complete media array;
             * read that instead. The DOM scrape below stays as a fallback.
             */
            function mediaDataFromVue() {
              try {
                var host = document.querySelector('#app');
                var app = host && host.__vue_app__;
                var root = app && app._container && app._container._vnode;
                if (!root) return null;

                var found = null;
                var visited = 0;

                function looksLikeMediaList(value) {
                  if (!Array.isArray(value) || value.length === 0) return false;
                  var probeCount = Math.min(value.length, 4);
                  for (var i = 0; i < probeCount; i++) {
                    var probe = value[i];
                    if (probe && typeof probe === 'object' &&
                        (probe.downloadableImageUrl ||
                         probe.downloadableVideoUrl ||
                         probe.previewImageUrl)) {
                      return true;
                    }
                  }
                  return false;
                }

                function walk(vnode, depth) {
                  if (!vnode || typeof vnode !== 'object' || depth > 60 ||
                      found || visited > 800) return;
                  visited++;

                  if (vnode.component) {
                    var comp = vnode.component;
                    var data = comp.props && comp.props.data;
                    if (looksLikeMediaList(data)) {
                      found = data;
                      return;
                    }
                    walk(comp.subTree, depth + 1);
                    if (found) return;
                  }

                  var children = vnode.children;
                  if (Array.isArray(children)) {
                    for (var i = 0; i < children.length && !found; i++) {
                      var child = children[i];
                      if (child && typeof child === 'object') walk(child, depth + 1);
                    }
                  }

                  if (vnode.suspense && vnode.suspense.activeBranch) {
                    walk(vnode.suspense.activeBranch, depth + 1);
                  }
                }

                walk(root, 0);
                return found;
              } catch (e) {
                return null;
              }
            }

            function itemsFromVue() {
              var media = mediaDataFromVue();
              if (!media || !media.length) return [];
              var items = [];
              for (var i = 0; i < media.length; i++) {
                var item = media[i];
                if (!item) continue;
                var href = item.downloadableVideoUrl || item.downloadableImageUrl;
                if (!href) continue;
                items.push({
                  href: href,
                  thumb: item.previewImageUrl || '',
                  video: !!item.downloadableVideoUrl
                });
              }
              return items;
            }

            var out = document.querySelector('.output-component');
            if (out) {
              var vueItems = itemsFromVue();
              if (vueItems.length > 0) {
                return { stage: 'done', items: vueItems, author: authorFromCaptures() };
              }

              var nodes = out.querySelectorAll('li.output-list__item');
              var items = [];
              for (var i = 0; i < nodes.length; i++) {
                var li = nodes[i];
                var link = li.querySelector('a.download-btn');
                if (!link) continue;
                var href = link.getAttribute('href') || '';
                if (!href || href.indexOf('media.fastdl.app') === -1) continue;
                var img = li.querySelector('img.media-content__image');
                items.push({
                  href: href,
                  thumb: img ? (img.getAttribute('src') || '') : '',
                  video: !!li.querySelector('.tags__item--video')
                });
              }
              if (items.length > 0) {
                return { stage: 'done', items: items, author: authorFromCaptures() };
              }
            }

            // The API answers with CAPTCHA_REQUIRED before the DOM shows an error.
            if (lastCaptureIsChallenge()) return { stage: 'captcha' };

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

            var err = document.querySelector('.error-component');
            if (err) {
              var errRect = err.getBoundingClientRect();
              if (err.offsetParent !== null || errRect.height > 10) {
                var text = (err.innerText || '').trim();
                if (text) return { stage: 'error', message: text.slice(0, 300) };
              }
            }

            return { stage: 'loading' };
          } catch (e) {
            return { stage: 'loading' };
          }
        })()
    """.trimIndent()

    /**
     * Profile mode: extract avatar from /api/v2/instagram/userInfo response.
     * The viewer page calls userInfo with {username}, returns {result: {avatarUrl, avatarUrlDownloadable, avatarUrlWrapped, username, ...}}.
     * We prefer the signed media.fastdl.app link from the DOM if present, else build from avatarUrlDownloadable/avatarUrlWrapped/avatarUrl.
     */
    private val POLL_JS_PROFILE = """
        (function() {
          try {
            var ads = document.querySelectorAll('.ad-modal, .fallback-ads');
            for (var a = 0; a < ads.length; a++) { ads[a].style.display = 'none'; }

            function captures() { return window.__odFastDlResponses || []; }

            function lastCaptureIsChallenge() {
              var list = captures();
              if (!list.length) return false;
              var body = list[list.length - 1].body;
              return !!(body && (body.code === 'CAPTCHA_REQUIRED' || body.challenge));
            }

            // 1) Try to get avatar from captured userInfo API response
            function avatarFromCapture() {
              var list = captures();
              for (var i = list.length - 1; i >= 0; i--) {
                var body = list[i].body;
                var url = list[i].url || '';
                if (!url.includes('/api/v2/instagram/userInfo')) continue;

                // Response shape: {result: {avatarUrl, avatarUrlDownloadable, avatarUrlWrapped, username, fullName, ...}}
                var r = body && body.result;
                if (!r) continue;

                // Prefer downloadable/wrapped (high-res), fallback to avatarUrl
                var avatar = r.avatarUrlDownloadable || r.avatarUrlWrapped || r.avatarUrl;
                if (avatar) {
                  return { url: avatar, username: r.username || '' };
                }
              }
              return null;
            }

            // 2) Try to find signed media.fastdl.app link for avatar in DOM
            function avatarFromDOM() {
              // Look for img with src containing media.fastdl.app and filename suggesting profile
              var imgs = document.querySelectorAll('img[src*="media.fastdl.app"]');
              for (var i = 0; i < imgs.length; i++) {
                var src = imgs[i].getAttribute('src') || '';
                if (src.includes('media.fastdl.app') && (src.includes('profile') || src.includes('avatar') || src.includes('get?'))) {
                  return src;
                }
              }
              // Also check any a[href*="media.fastdl.app"] near profile area
              var links = document.querySelectorAll('a[href*="media.fastdl.app"]');
              for (var i = 0; i < links.length; i++) {
                var href = links[i].getAttribute('href') || '';
                if (href.includes('get?')) return href;
              }
              return null;
            }

            // 3) Try to extract from Vue state (viewer page stores userInfo in props)
            function avatarFromVue() {
              try {
                var host = document.querySelector('#app');
                var app = host && host.__vue_app__;
                var root = app && app._container && app._container._vnode;
                if (!root) return null;

                var found = null;
                var visited = 0;

                function walk(vnode, depth) {
                  if (!vnode || typeof vnode !== 'object' || depth > 60 || found || visited > 800) return;
                  visited++;

                  if (vnode.component) {
                    var comp = vnode.component;
                    var props = comp.props || {};
                    // Look for userInfo object with avatarUrl
                    if (props.userInfo && props.userInfo.avatarUrl) {
                      found = { avatarUrl: props.userInfo.avatarUrlDownloadable || props.userInfo.avatarUrlWrapped || props.userInfo.avatarUrl, username: props.userInfo.username };
                      return;
                    }
                    // Also check nested data structures
                    var data = props.data;
                    if (data && typeof data === 'object' && data.userInfo && data.userInfo.avatarUrl) {
                      found = { avatarUrl: data.userInfo.avatarUrlDownloadable || data.userInfo.avatarUrlWrapped || data.userInfo.avatarUrl, username: data.userInfo.username };
                      return;
                    }
                    walk(comp.subTree, depth + 1);
                    if (found) return;
                  }

                  var children = vnode.children;
                  if (Array.isArray(children)) {
                    for (var i = 0; i < children.length && !found; i++) {
                      var child = children[i];
                      if (child && typeof child === 'object') walk(child, depth + 1);
                    }
                  }

                  if (vnode.suspense && vnode.suspense.activeBranch) {
                    walk(vnode.suspense.activeBranch, depth + 1);
                  }
                }

                walk(root, 0);
                return found;
              } catch (e) {
                return null;
              }
            }

            var avatarCapture = avatarFromCapture();
            if (avatarCapture) {
              var signedUrl = avatarFromDOM() || ('https://media.fastdl.app/get?uri=' + encodeURIComponent(avatarCapture.url) + '&filename=profile.jpg');
              return { stage: 'done', items: [{ href: signedUrl, thumb: avatarCapture.url, video: false }], author: avatarCapture.username };
            }

            var avatarDom = avatarFromDOM();
            if (avatarDom) {
              return { stage: 'done', items: [{ href: avatarDom, thumb: avatarDom, video: false }], author: '' };
            }

            var avatarVue = avatarFromVue();
            if (avatarVue && avatarVue.avatarUrl) {
              var signedUrl = 'https://media.fastdl.app/get?uri=' + encodeURIComponent(avatarVue.avatarUrl) + '&filename=profile.jpg';
              return { stage: 'done', items: [{ href: signedUrl, thumb: avatarVue.avatarUrl, video: false }], author: avatarVue.username || '' };
            }

            // CAPTCHA check
            if (lastCaptureIsChallenge()) return { stage: 'captcha' };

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

            var err = document.querySelector('.error-component');
            if (err) {
              var errRect = err.getBoundingClientRect();
              if (err.offsetParent !== null || errRect.height > 10) {
                var text = (err.innerText || '').trim();
                if (text) return { stage: 'error', message: text.slice(0, 300) };
              }
            }

            return { stage: 'loading' };
          } catch (e) {
            return { stage: 'loading' };
          }
        })()
    """.trimIndent()

    /**
     * Stories mode: extract stories from the viewer page after clicking stories tab.
     * The stories tab calls /api/v2/instagram/stories with {username}.
     * Response shape: {result: {items: [{type, url, urlDownloadable, thumbnailUrl, thumbnailUrlWrapped, ...]}}}
     * The DOM is only a fallback: it renders just the first 6 tiles.
     */
    private val POLL_JS_STORIES = """
        (function() {
          try {
            var ads = document.querySelectorAll('.ad-modal, .fallback-ads');
            for (var a = 0; a < ads.length; a++) { ads[a].style.display = 'none'; }

            function captures() { return window.__odFastDlResponses || []; }

            function lastCaptureIsChallenge() {
              var list = captures();
              if (!list.length) return false;
              var body = list[list.length - 1].body;
              return !!(body && (body.code === 'CAPTCHA_REQUIRED' || body.challenge));
            }

            // --- Normalized media helpers ----------------------------------
            // fastdl normalizes API items to:
            //   previewImageUrl      -> thumbnail
            //   downloadableImageUrl -> image download
            //   downloadableVideoUrl -> video download (null for images)
            function looksLikeMediaList(value) {
              if (!Array.isArray(value) || value.length === 0) return false;
              var probeCount = Math.min(value.length, 4);
              for (var i = 0; i < probeCount; i++) {
                var probe = value[i];
                if (probe && typeof probe === 'object' &&
                    (probe.downloadableImageUrl ||
                     probe.downloadableVideoUrl ||
                     probe.previewImageUrl)) {
                  return true;
                }
              }
              return false;
            }

            function itemFromNormalized(m) {
              if (!m || typeof m !== 'object') return null;
              var isVideo = !!m.downloadableVideoUrl;
              var href = isVideo ? m.downloadableVideoUrl : m.downloadableImageUrl;
              if (!href) return null;
              return { href: href, thumb: m.previewImageUrl || '', video: isVideo };
            }

            function itemsFromNormalizedList(list) {
              if (!looksLikeMediaList(list)) return [];
              var out = [];
              for (var i = 0; i < list.length; i++) {
                var item = itemFromNormalized(list[i]);
                if (item) out.push(item);
              }
              return out;
            }

            // --- Raw API payload normalization ------------------------------
            // The stories endpoint returns a flat list shaped like:
            //   {type, url, urlDownloadable, thumbnailUrl,
            //    thumbnailUrlWrapped, thumbnailUrlDownloadable, ...}
            // fastdl maps it as (app.js fm/ym):
            //   previewImageUrl      = thumbnailUrlWrapped || thumbnailUrl
            //   downloadableImageUrl = thumbnailUrlDownloadable || thumbnailUrl
            //   downloadableVideoUrl = type === 'video' ? (urlDownloadable || url) : null
            function fromFlatItem(m) {
              if (!m || typeof m !== 'object') return null;
              var isVideo = m.type === 'video' ||
                            !!m.downloadableVideoUrl ||
                            (typeof m.url === 'string' && m.url.indexOf('.mp4') !== -1);
              var href;
              var thumb;
              if (isVideo) {
                href = m.downloadableVideoUrl || m.urlDownloadable ||
                       (typeof m.url === 'string' ? m.url : null);
                thumb = m.previewImageUrl || m.thumbnailUrlWrapped ||
                        m.thumbnailUrl || m.poster || m.cover || '';
              } else {
                href = m.downloadableImageUrl || m.thumbnailUrlDownloadable ||
                       m.thumbnailUrl || m.urlDownloadable ||
                       (typeof m.url === 'string' ? m.url : null);
                thumb = m.previewImageUrl || m.thumbnailUrlWrapped ||
                        m.thumbnailUrl || href || '';
              }
              if (!href) return null;
              return { href: href, thumb: thumb, video: isVideo };
            }

            function fromInstagramItem(m) {
              if (!m || typeof m !== 'object') return null;
              var image = m.image_versions2 && m.image_versions2.candidates &&
                          m.image_versions2.candidates.length
                            ? m.image_versions2.candidates[0] : null;
              var video = m.video_versions && m.video_versions.length
                            ? m.video_versions[0] : null;
              if (!image && !video) return null;
              var isVideo = !!video;
              var href = isVideo
                ? (video.url_downloadable || video.url)
                : (image ? (image.url_downloadable || image.url) : null);
              if (!href) return null;
              var thumb = image ? (image.url_wrapped || image.url || '') : '';
              return { href: href, thumb: thumb, video: isVideo };
            }

            function normalizeOne(m) {
              return fromFlatItem(m) || fromInstagramItem(m);
            }

            function flattenMedia(container, out) {
              if (!container) return;
              if (Array.isArray(container)) {
                for (var i = 0; i < container.length; i++) {
                  flattenMedia(container[i], out);
                }
                return;
              }
              if (typeof container !== 'object') return;

              // Nested story objects: {media: [...]} or {items: [...]}
              if (Array.isArray(container.media)) {
                flattenMedia(container.media, out);
                return;
              }
              if (Array.isArray(container.items)) {
                flattenMedia(container.items, out);
                return;
              }

              // Carousel entries may expose url as an array of strings/objects.
              if (Array.isArray(container.url)) {
                for (var j = 0; j < container.url.length; j++) {
                  var entry = container.url[j];
                  var url = typeof entry === 'string'
                    ? entry
                    : (entry && (entry.url || entry.url_downloadable));
                  if (!url) continue;
                  out.push({
                    href: url,
                    thumb: container.thumbnailUrlWrapped || container.thumbnailUrl || '',
                    video: typeof url === 'string' && url.indexOf('.mp4') !== -1
                  });
                }
                return;
              }

              var item = normalizeOne(container);
              if (item) out.push(item);
            }

            // 1) Try to get stories from the captured API response.
            function storiesFromCapture() {
              var list = captures();
              for (var i = list.length - 1; i >= 0; i--) {
                var body = list[i].body;
                var url = list[i].url || '';
                if (url.indexOf('/api/v2/instagram/stories') === -1) continue;
                if (!body) continue;

                var r = body.result || body;
                if (!r) continue;

                var rawItems = Array.isArray(r)
                  ? r
                  : (r.items || r.stories || r.reels_media || []);
                if (!Array.isArray(rawItems) || rawItems.length === 0) continue;

                var scraped = [];
                flattenMedia(rawItems, scraped);
                if (scraped.length > 0) {
                  return { items: scraped, username: r.username || '' };
                }
              }
              return null;
            }

            // DOM fallback. fastdl renders only the first 6 story tiles
            //    (ProfileMediaList.visibleMediaListCount), so this is a last resort.
            function storiesFromDOM() {
              var links = document.querySelectorAll('a[href*="media.fastdl.app"]');
              var scraped = [];
              for (var i = 0; i < links.length; i++) {
                var href = links[i].getAttribute('href') || '';
                if (href.indexOf('get?') === -1) continue;
                var img = links[i].querySelector('img');
                var video = links[i].querySelector('video');
                // Try multiple image sources for lazy-loaded content.
                var thumb = img ? (img.getAttribute('src') || img.getAttribute('data-src') ||
                                   img.getAttribute('data-lazy') || '') : '';
                // Video tiles may only expose a poster attribute.
                if (!thumb && video) thumb = video.getAttribute('poster') || '';
                if (!thumb && img) thumb = img.getAttribute('data-original') || '';
                // Detect video by filename extension (check both href and filename param).
                var filenameMatch = href.match(/[?&]filename=([^&]+)/);
                var filename = filenameMatch ? decodeURIComponent(filenameMatch[1]) : '';
                var isVideo = !!links[i].querySelector('[class*="video"], [class*="reel"]') ||
                              href.indexOf('downloadableVideoUrl') !== -1 ||
                              (filename && (filename.indexOf('.mp4') !== -1 ||
                                            filename.indexOf('.mov') !== -1 ||
                                            filename.indexOf('.webm') !== -1)) ||
                              (!filename && (href.indexOf('.mp4%3F') !== -1 ||
                                             href.indexOf('.mov%3F') !== -1));
                scraped.push({ href: href, thumb: thumb, video: isVideo });
              }
              if (scraped.length > 0) return scraped;
              return null;
            }

            // Try Vue state. The stories grid (ProfileMediaList) keeps the
            //    complete list in its "mediaList" prop; the DOM slice is only 6.
            function storiesFromVue() {
              try {
                var host = document.querySelector('#app');
                var app = host && host.__vue_app__;
                var root = app && app._container && app._container._vnode;
                if (!root) return null;

                var found = null;
                var visited = 0;

                function check(value, username) {
                  if (found || !looksLikeMediaList(value)) return;
                  found = { items: value, username: username || '' };
                }

                function walk(vnode, depth) {
                  if (!vnode || typeof vnode !== 'object' || depth > 60 || found || visited > 2500) return;
                  visited++;

                  if (vnode.component) {
                    var comp = vnode.component;
                    var props = comp.props || {};
                    check(props.mediaList, props.username);
                    check(props.data, props.username);
                    check(props.stories, props.username);
                    check(props.items, props.username);
                    if (found) return;

                    // Some builds keep the list in component data instead of props.
                    var state = comp.data || comp.setupState || {};
                    check(state.mediaList, state.username);
                    check(state.stories, state.username);
                    if (found) return;

                    walk(comp.subTree, depth + 1);
                    if (found) return;
                  }

                  var children = vnode.children;
                  if (Array.isArray(children)) {
                    for (var i = 0; i < children.length && !found; i++) {
                      var child = children[i];
                      if (child && typeof child === 'object') walk(child, depth + 1);
                    }
                  }

                  if (vnode.suspense && vnode.suspense.activeBranch) {
                    walk(vnode.suspense.activeBranch, depth + 1);
                  }
                }

                walk(root, 0);
                return found;
              } catch (e) {
                return null;
              }
            }

            // 1) Full list from the captured API response (preferred).
            var fromCapture = storiesFromCapture();
            if (fromCapture && fromCapture.items.length > 0) {
              return {
                stage: 'done',
                items: fromCapture.items,
                author: fromCapture.username,
                source: 'capture',
                count: fromCapture.items.length
              };
            }

            // 2) Full list from Vue state (avoids the 6-item DOM slice).
            var fromVue = storiesFromVue();
            if (fromVue) {
              var vueItems = itemsFromNormalizedList(fromVue.items);
              if (vueItems.length > 0) {
                return {
                  stage: 'done',
                  items: vueItems,
                  author: fromVue.username,
                  source: 'vue',
                  count: vueItems.length
                };
              }
            }

            // 3) DOM fallback (only the visible slice).
            var fromDOM = storiesFromDOM();
            if (fromDOM && fromDOM.length > 0) {
              return {
                stage: 'done',
                items: fromDOM,
                author: '',
                source: 'dom',
                count: fromDOM.length
              };
            }

            // CAPTCHA check
            if (lastCaptureIsChallenge()) return { stage: 'captcha' };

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

            var err = document.querySelector('.error-component');
            if (err) {
              var errRect = err.getBoundingClientRect();
              if (err.offsetParent !== null || errRect.height > 10) {
                var text = (err.innerText || '').trim();
                if (text) return { stage: 'error', message: text.slice(0, 300) };
              }
            }

            return { stage: 'loading' };
          } catch (e) {
            return { stage: 'loading' };
          }
        })()
    """.trimIndent()
}
