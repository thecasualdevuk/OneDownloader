package io.github.thecasualdevuk.onedownloader.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/**
 * Public, account-free fallback for TikTok downloads.
 *
 * Used only when the primary snaptik.app WebView flow fails and the user has
 * enabled the fallback in Settings. It never sends TikTok cookies or a session:
 * the link is handed to a public downloader service, which returns a direct
 * media URL. Because no TikTok account is involved, there is no account-lockout
 * risk.
 *
 * Requests are throttled (>= 1.1 s apart) and serialised to respect the
 * service's published rate limit, with a single retry when it reports one.
 */
class TikTokFallbackClient(
    private val okHttpClient: OkHttpClient,
    private val json: Json
) {

    private val mutex = Mutex()
    private var lastRequestAt = 0L

    suspend fun fetch(url: String): TikTokFallbackResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            throttle()
            val body = executeWithRetry(url)
            lastRequestAt = System.currentTimeMillis()
            TikTokFallbackParser.parse(body, url, json)
        }
    }

    private suspend fun throttle() {
        if (lastRequestAt == 0L) return
        val elapsed = System.currentTimeMillis() - lastRequestAt
        val wait = MIN_INTERVAL_MS - elapsed
        if (wait > 0) delay(wait)
    }

    private suspend fun executeWithRetry(url: String): String {
        var attempt = 0
        while (true) {
            attempt++
            val body = execute(url)
            val rateLimited = body.contains("\"code\":-1") &&
                body.contains("limit", ignoreCase = true)
            if (rateLimited && attempt < MAX_ATTEMPTS) {
                lastRequestAt = 0L
                delay(RATE_LIMIT_RETRY_MS)
                continue
            }
            return body
        }
    }

    private fun execute(url: String): String {
        val requestUrl = BASE_URL + "?url=" + URLEncoder.encode(url, "UTF-8")
        val request = Request.Builder()
            .url(requestUrl)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "https://www.tikwm.com/")
            .header("Accept", "application/json, text/plain, */*")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw TikTokFallbackException("HTTP ${response.code}")
            }
            if (body.isBlank()) {
                throw TikTokFallbackException("The fallback service returned an empty response.")
            }
            return body
        }
    }

    private companion object {
        const val BASE_URL = "https://www.tikwm.com/api/"
        const val MIN_INTERVAL_MS = 1_100L
        const val RATE_LIMIT_RETRY_MS = 1_500L
        const val MAX_ATTEMPTS = 2
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
