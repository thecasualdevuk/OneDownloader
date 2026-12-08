package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.InstagramMediaInfo
import io.github.thecasualdevuk.onedownloader.model.InstagramStories
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import android.util.Log
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Thrown for non-2xx responses so the repository can map HTTP codes to friendly messages. */
class InstagramApiException(val code: Int, message: String) : Exception(message)

class InstagramApiClient(
    private val okHttpClient: OkHttpClient,
    private val json: Json
) {
    companion object {
        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

        private const val X_ASBD_ID = 359341
        private const val X_IG_APP_ID = 124024574287414L
        private const val X_IG_WWW_CLAIM = 0
        private const val WEB_PROFILE_APP_ID = 936619743392459L
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"
    }

    fun shortcodeToMediaId(shortcode: String): Long {
        var id = 0L
        for (char in shortcode) {
            val index = ALPHABET.indexOf(char)
            if (index < 0) {
                throw IllegalArgumentException("Invalid shortcode character: '$char'")
            }
            if (id > (Long.MAX_VALUE - index) / 64) {
                throw IllegalArgumentException("Shortcode too long: $shortcode")
            }
            id = id * 64 + index
        }
        return id
    }

    fun extractShortcode(url: String): String? {
        val patterns = listOf(
            "instagram\\.com/(?:.+/)?(?:p|tv)/([^/?#&]+)".toRegex(),
            "instagram\\.com/reel/([^/?#&]+)".toRegex(),
            "instagram\\.com/reels/([^/?#&]+)".toRegex()
        )
        for (pattern in patterns) {
            val match = pattern.find(url)
            if (match != null) return match.groupValues[1]
        }
        return null
    }

    /**
     * A story URL targets either a user's tray (`/stories/{username}/`) or a
     * highlight (`/stories/highlights/{id}/`). The numeric segment on a normal
     * story URL is the media id.
     */
    data class StoryTarget(
        val username: String?,
        val storyId: String?,
        val isHighlight: Boolean
    )

    fun extractStoryTarget(url: String): StoryTarget? {
        val highlight = "instagram\\.com/stories/highlights/(\\d+)".toRegex().find(url)
        if (highlight != null) {
            return StoryTarget(
                username = null,
                storyId = highlight.groupValues[1],
                isHighlight = true
            )
        }

        val story = "instagram\\.com/stories/([^/?#&]+)(?:/(\\d+))?".toRegex().find(url)
            ?: return null
        val username = story.groupValues[1]
        if (username == "highlights") return null
        return StoryTarget(
            username = username,
            storyId = story.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() },
            isHighlight = false
        )
    }

    fun extractUsername(url: String): String? {
        val pattern = "instagram\\.com/([^/?#&]+)".toRegex()
        val match = pattern.find(url) ?: return null
        val username = match.groupValues[1]
        if (username !in setOf(
                "p", "reel", "reels", "tv", "stories", "highlights", "explore", "accounts"
            )
        ) {
            return username
        }
        return null
    }

    /** GET /api/v1/media/{media_id}/info/ */
    suspend fun fetchPostInfo(shortcode: String, cookies: String): InstagramMediaInfo =
        fetchMediaInfoById(shortcodeToMediaId(shortcode).toString(), cookies)

    /**
     * Fetches media by its numeric id. Also works for story items, which lets us avoid
     * resolving the username when the story URL already contains the media id.
     * Matches FastDL's iOS endpoint headers exactly.
     * Only adds Cookie header if it contains account credentials (ds_user_id/sessionid).
     * For public fetches, omits Cookie to let cookie jar handle anonymous cookies.
     */
    suspend fun fetchMediaInfoById(mediaId: String, cookies: String): InstagramMediaInfo =
        withContext(Dispatchers.IO) {
            val requestBuilder = Request.Builder()
                .url("https://i.instagram.com/api/v1/media/$mediaId/info/")
                .header("User-Agent", INSTAGRAM_IOS_USER_AGENT)
                .header("x-asbd-id", X_ASBD_ID.toString())
                .header("x-ig-app-id", X_IG_APP_ID.toString())
                .header("x-ig-www-claim", X_IG_WWW_CLAIM.toString())
                .header("Referer", "https://www.instagram.com/")
                .header("Accept", "*/*")
                .header("Accept-Language", "en-US")

            // Only add Cookie header if it contains account credentials
            // Otherwise let cookie jar handle anonymous cookies (mid, ig_did, datr, rur)
            if (cookies.contains("ds_user_id") || cookies.contains("sessionid")) {
                requestBuilder.header("Cookie", cookies)
            }

            json.decodeFromString<InstagramMediaInfo>(execute(requestBuilder.build()))
        }

    /** GET /api/v1/feed/reels_media/?reel_ids=... */
    suspend fun fetchStories(reelIds: String, cookies: String): InstagramStories =
        withContext(Dispatchers.IO) {
            val url = "https://i.instagram.com/api/v1/feed/reels_media/" +
                "?reel_ids=" + URLEncoder.encode(reelIds, "UTF-8")
            val requestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", INSTAGRAM_IOS_USER_AGENT)
                .header("X-IG-App-ID", X_IG_APP_ID.toString())
                .header("X-ASBD-ID", X_ASBD_ID.toString())
                .header("X-IG-WWW-Claim", X_IG_WWW_CLAIM.toString())
                .header("Origin", "https://www.instagram.com")
                .header("Accept", "*/*")
                .header("Accept-Language", "en-US")

            // Only add Cookie header if it contains account credentials
            if (cookies.contains("ds_user_id") || cookies.contains("sessionid")) {
                requestBuilder.header("Cookie", cookies)
            }

            json.decodeFromString<InstagramStories>(execute(requestBuilder.build()))
        }

    /**
     * The public web/mobile API variant, using the web app id. It sometimes works
     * with anonymous cookies even when the iOS endpoint says `login_required`.
     */
    suspend fun fetchWebInfo(mediaId: String, cookies: String): InstagramMediaInfo =
        withContext(Dispatchers.IO) {
            val requestBuilder = Request.Builder()
                .url("https://www.instagram.com/api/v1/media/$mediaId/info/")
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("x-ig-app-id", WEB_PROFILE_APP_ID.toString())
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", "https://www.instagram.com/")
                .header("Accept", "*/*")
                .header("Accept-Language", "en-US")

            // Only add Cookie header if it contains account credentials
            if (cookies.contains("ds_user_id") || cookies.contains("sessionid")) {
                requestBuilder.header("Cookie", cookies)
            }

            json.decodeFromString<InstagramMediaInfo>(execute(requestBuilder.build()))
        }

    /** Public `/embed/captioned/` page, used as a last-resort photo fallback. */
    suspend fun fetchEmbedHtml(shortcode: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://www.instagram.com/p/$shortcode/embed/captioned/")
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        execute(request)
    }

    suspend fun fetchEmbedMedia(shortcode: String): io.github.thecasualdevuk.onedownloader.model.ParsedMedia =
        InstagramHtmlParser.parseEmbedHtml(fetchEmbedHtml(shortcode))

    /**
     * Resolves a username to the numeric user id.
     *
     * Instagram exposes this in several places depending on the session and app build.
     * Try the private API first (most reliable with a cookie), then the web profile
     * endpoint on both hosts, then the embedded bootstrap JSON on the profile/stories page
     * (which is what fastdl's `extractIdFromTray` does).
     */
    suspend fun resolveUserId(username: String, cookies: String): String? = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(username, "UTF-8")
        fetchPrivateUserId(encoded, cookies)
            ?: fetchWebProfileId("https://i.instagram.com/api/v1/users/web_profile_info/?username=$encoded", cookies)
            ?: fetchWebProfileId("https://www.instagram.com/api/v1/users/web_profile_info/?username=$encoded", cookies)
            ?: fetchUserIdFromPage("https://www.instagram.com/stories/$encoded/", username, cookies)
            ?: fetchUserIdFromPage("https://www.instagram.com/$encoded/", username, cookies)
    }

    private fun fetchPrivateUserId(encodedUsername: String, cookies: String): String? {
        return runCatching {
            val requestBuilder = Request.Builder()
                .url("https://i.instagram.com/api/v1/users/$encodedUsername/usernameinfo/")
                .header("User-Agent", INSTAGRAM_IOS_USER_AGENT)
                .header("x-ig-app-id", X_IG_APP_ID.toString())
                .header("x-asbd-id", X_ASBD_ID.toString())
                .header("x-ig-www-claim", X_IG_WWW_CLAIM.toString())
                .header("Accept", "*/*")

            if (cookies.contains("ds_user_id") || cookies.contains("sessionid")) {
                requestBuilder.header("Cookie", cookies)
            }

            val root = json.parseToJsonElement(execute(requestBuilder.build())).jsonObject
            val user = root["user"]?.jsonObject
            user?.get("pk")?.jsonPrimitive?.content
                ?: user?.get("id")?.jsonPrimitive?.content
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun fetchWebProfileId(url: String, cookies: String): String? {
        return runCatching {
            val requestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("x-ig-app-id", WEB_PROFILE_APP_ID.toString())
                .header("x-requested-with", "XMLHttpRequest")
                .header("Referer", "https://www.instagram.com/")
                .header("Accept", "*/*")

            if (cookies.contains("ds_user_id") || cookies.contains("sessionid")) {
                requestBuilder.header("Cookie", cookies)
            }

            val root = json.parseToJsonElement(execute(requestBuilder.build())).jsonObject
            root["data"]?.jsonObject?.get("user")?.jsonObject
                ?.let { it["id"]?.jsonPrimitive?.content ?: it["pk"]?.jsonPrimitive?.content }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun fetchUserIdFromPage(url: String, username: String, cookies: String): String? {
        return runCatching {
            val requestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml")

            if (cookies.contains("ds_user_id") || cookies.contains("sessionid")) {
                requestBuilder.header("Cookie", cookies)
            }

            extractUserIdFromHtml(execute(requestBuilder.build()), username)
        }.getOrNull()
    }

    /** Visible for testing. */
    fun extractUserIdFromHtml(html: String, username: String): String? {
        val name = Regex.escape(username)
        val idValue = "\"(?:id|pk)\"\\s*:\\s*\"?(\\d+)\"?"
        val patterns = listOf(
            Regex("\"username\"\\s*:\\s*\"$name\".{0,400}?$idValue", RegexOption.DOT_MATCHES_ALL),
            Regex("$idValue.{0,400}?\"username\"\\s*:\\s*\"$name\"", RegexOption.DOT_MATCHES_ALL),
            Regex("\"props\"\\s*:\\s*\\{\\s*\"id\"\\s*:\\s*\"?(\\d+)\"?", RegexOption.DOT_MATCHES_ALL),
            Regex("\"profile_id\"\\s*:\\s*\"?(\\d+)\"?", RegexOption.DOT_MATCHES_ALL),
            Regex("\"user_id\"\\s*:\\s*\"?(\\d+)\"?", RegexOption.DOT_MATCHES_ALL)
        )
        for (pattern in patterns) {
            val match = pattern.find(html) ?: continue
            val value = match.groupValues.getOrNull(1).orEmpty()
            if (value.isNotBlank()) return value
        }
        return null
    }

    suspend fun downloadFile(url: String, cookies: String): ByteArray? =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", INSTAGRAM_IOS_USER_AGENT)
                .header("Cookie", cookies)
                .header("Accept", "*/*")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw InstagramApiException(response.code, "HTTP ${response.code}")
                response.body?.bytes()
            }
        }

    private fun execute(request: Request): String {
        okHttpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                Log.w("InstagramApiClient", "Request failed: ${request.url} -> HTTP ${response.code}: ${body.take(500)}")
                throw InstagramApiException(response.code, body.take(500))
            }
            if (body.isBlank()) {
                Log.w("InstagramApiClient", "Empty response: ${request.url}")
                throw InstagramApiException(response.code, "Empty response")
            }
            Log.d("InstagramApiClient", "Request OK: ${request.url} (${body.length} chars)")
            return body
        }
    }
}

const val INSTAGRAM_IOS_USER_AGENT =
    "Instagram 275.0.0.27.98 (iPhone14,3; iOS 15_5; en_US; en-US; scale=3.00; 1284x2778; 458234631) AppleWebKit/420+"

const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

const val X_ASBD_ID = 359341
const val X_IG_APP_ID = 124024574287414L
const val X_IG_WWW_CLAIM = 0

fun createOkHttpClient(debugLogging: Boolean = false): OkHttpClient {
    // Request logging is opt-in: it used to log every request for every platform.
    val logging = HttpLoggingInterceptor().apply {
        level = if (debugLogging) {
            HttpLoggingInterceptor.Level.BASIC
        } else {
            HttpLoggingInterceptor.Level.NONE
        }
    }

    // Persistent cookie jar to store anonymous cookies (mid, ig_did, datr, rur)
    // across requests - required for Instagram public API access.
    // Cookies are merged by name: replacing the whole list on every response used
    // to drop cookies set earlier in the same session.
    val cookieJar = object : okhttp3.CookieJar {
        private val cookieStore = java.util.concurrent.ConcurrentHashMap<String, List<okhttp3.Cookie>>()

        override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
            if (cookies.isEmpty()) return
            val merged = LinkedHashMap<String, okhttp3.Cookie>()
            cookieStore[url.host]?.forEach { merged[it.name] = it }
            cookies.forEach { merged[it.name] = it }
            cookieStore[url.host] = merged.values.toList()
        }

        override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
            val now = System.currentTimeMillis()
            return cookieStore[url.host].orEmpty().filter { it.expiresAt > now }
        }
    }

    return OkHttpClient.Builder()
        .addInterceptor(logging)
        .cookieJar(cookieJar)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

fun createJson(): Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = false
}
