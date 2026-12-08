package io.github.thecasualdevuk.onedownloader.network

import android.util.Log
import io.github.thecasualdevuk.onedownloader.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.Locale

/**
 * Turns TikTok share links into the canonical post URL before any fetch tier runs.
 *
 * Share links such as `vt.tiktok.com/ZSsvJPehC/`, `vm.tiktok.com/ZM.../` or
 * `tiktok.com/t/ZT.../` are not post URLs: snaptik.app and the public fallback
 * expect the full `https://www.tiktok.com/@user/video/<id>` form, so pasting a
 * share link used to fail with "This TikTok post is not publicly available".
 *
 * TikTok answers these links with a redirect to the canonical post, so this
 * resolver follows that redirect without downloading the page and drops the
 * tracking query string (`?_r=1&_t=...`). If anything goes wrong the original
 * link is returned unchanged, keeping the previous behaviour as a fallback.
 */
class TikTokLinkResolver(
    private val okHttpClient: OkHttpClient,
    private val settingsRepository: SettingsRepository
) {

    private val tag = "TikTokLinkResolver"

    /** Returns [url] untouched unless it is a recognised share link. */
    suspend fun resolve(url: String): String = withContext(Dispatchers.IO) {
        val shortLink = normalize(url) ?: return@withContext url
        if (!isShortLink(shortLink)) return@withContext url

        try {
            val finalUrl = followRedirect(shortLink)
            val canonical = canonicalPostUrl(finalUrl)
            if (canonical != null) {
                debugLog("Resolved $shortLink -> $canonical")
                canonical
            } else {
                debugLog("Redirect from $shortLink had no post URL: $finalUrl")
                url
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            debugLog("Could not resolve $shortLink: ${e.message}")
            url
        }
    }

    /**
     * The redirect only needs response headers, so the body is closed unread.
     * The shared client follows up to 20 redirects and `response.request.url` is
     * then the final destination.
     */
    private fun followRedirect(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            return response.request.url.toString()
        }
    }

    private fun debugLog(message: String) {
        if (settingsRepository.isSaveDebugLogsEnabled()) Log.d(tag, message)
    }

    companion object {

        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        /** Hosts that only ever serve share links. */
        private val SHORT_HOSTS = setOf("vt.tiktok.com", "vm.tiktok.com")

        private val CANONICAL_POST = Regex(
            "tiktok\\.com/@([^/?#]+)/(video|photo)/(\\d+)",
            RegexOption.IGNORE_CASE
        )

        /** Adds a scheme so `vt.tiktok.com/...` pasted without one still parses. */
        fun normalize(url: String): String? {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return null
            return if (trimmed.contains("://")) trimmed else "https://$trimmed"
        }

        fun isShortLink(url: String): Boolean {
            val parsed = runCatching { URI(normalize(url).orEmpty()) }.getOrNull() ?: return false
            val host = parsed.host?.lowercase(Locale.ROOT)?.removeSuffix(".") ?: return false
            if (host in SHORT_HOSTS) return true
            // Long share form: tiktok.com/t/ZT.../
            val isTikTokHost = host == "tiktok.com" || host.endsWith(".tiktok.com")
            return isTikTokHost && parsed.path.orEmpty().startsWith("/t/")
        }

        /**
         * Rebuilds `https://www.tiktok.com/@user/<video|photo>/<id>` from a link,
         * dropping tracking parameters. Returns null when the link is not a post.
         */
        fun canonicalPostUrl(url: String): String? {
            val match = CANONICAL_POST.find(url) ?: return null
            val handle = match.groupValues[1]
            val kind = match.groupValues[2].lowercase(Locale.ROOT)
            val id = match.groupValues[3]
            return "https://www.tiktok.com/@$handle/$kind/$id"
        }
    }
}
