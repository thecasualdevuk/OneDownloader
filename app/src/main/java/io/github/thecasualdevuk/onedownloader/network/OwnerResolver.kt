package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Finds the name that goes in front of a download (`{name}_{platform}_…`).
 *
 * Cobalt returns media URLs plus a title-only `filename`, never the account, so
 * the name used to fall back to the platform itself (`vimeo_Vimeo_…`,
 * `@vimeo`). It is now resolved in three best-effort steps:
 *
 * 1. the pasted link — free and deterministic (Reddit `/r/…`, Tumblr blog,
 *    Twitch channel, YouTube `@handle`, …);
 * 2. the platform's public oEmbed endpoint, where one exists;
 * 3. the post id, which is unique and never repeats the platform name
 *    (`863362136_Vimeo_20261207_020315-01.mp4`).
 *
 * A failed lookup is not an error: it falls through to the next step, so
 * resolving never blocks a download that would otherwise succeed.
 */
class OwnerResolver(
    okHttpClient: OkHttpClient
) {

    /** [isAccount] is false when [name] is a post id standing in for an account. */
    data class Owner(val name: String, val isAccount: Boolean)

    /** oEmbed is a tiny JSON GET; a slow endpoint must not hold up the list. */
    private val client = okHttpClient.newBuilder()
        .callTimeout(OEMBED_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    suspend fun resolve(url: String, platform: Platform): Owner {
        usableName(accountFromUrl(url, platform))?.let { return Owner(it, isAccount = true) }
        oEmbedEndpoint(url, platform)?.let { endpoint ->
            usableName(fetchAuthor(endpoint))?.let { return Owner(it, isAccount = true) }
        }
        return Owner(postId(url, platform), isAccount = false)
    }

    private suspend fun fetchAuthor(endpoint: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(endpoint)
                .header("User-Agent", EMBED_USER_AGENT)
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else authorName(response.body?.string())
            }
        }.getOrNull()
    }

    companion object {

        /** The account name already present in the link, when the platform puts one there. */
        fun accountFromUrl(url: String, platform: Platform): String? {
            val found = when (platform) {
                Platform.YOUTUBE -> YOUTUBE_ACCOUNT.find(url)?.groupValues?.drop(1)
                    ?.firstOrNull { it.isNotBlank() }
                Platform.REDDIT -> REDDIT_ACCOUNT.find(url)?.groupValues?.getOrNull(1)
                Platform.TUMBLR -> TUMBLR_ACCOUNT.find(url)?.groupValues?.getOrNull(1)
                Platform.TWITCH -> TWITCH_ACCOUNT.find(url)?.groupValues?.getOrNull(1)
                Platform.FACEBOOK -> FACEBOOK_ACCOUNT.find(url)?.groupValues?.getOrNull(1)
                Platform.DAILYMOTION -> DAILYMOTION_ACCOUNT.find(url)?.groupValues?.getOrNull(1)
                Platform.VIMEO -> VIMEO_ACCOUNT.find(url)?.groupValues?.getOrNull(1)
                // These links carry no account, or the account is added by the
                // native repositories rather than this resolver.
                Platform.PINTEREST,
                Platform.SNAPCHAT,
                Platform.TWITTER_X,
                Platform.BLUESKY,
                Platform.INSTAGRAM,
                Platform.TIKTOK -> null
            }
            // Links copied from a browser can carry percent-encoded handles
            // (`%@ED%8C%9D…`), so decode before using the segment as a name.
            return found?.removePrefix("@")?.let(::decodeSegment)?.takeIf { raw ->
                raw.isNotBlank() && raw.lowercase(Locale.ROOT) !in RESERVED_ACCOUNTS
            }
        }

        private fun decodeSegment(raw: String): String =
            runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)

        /** Post ids are short; anything longer just eats the visible filename. */
        private const val MAX_NAME_LENGTH = 24
        private const val OEMBED_TIMEOUT_SECONDS = 4L

        private const val EMBED_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        /** Segments that look like a user but are site routes. */
        private val RESERVED_ACCOUNTS = setOf(
            "www", "watch", "reel", "reels", "share", "sharing", "story", "stories",
            "groups", "videos", "video", "photo", "photos", "media", "plugins",
            "events", "live", "gaming", "marketplace", "pages", "profile.php",
            "permalink.php", "ondemand", "channels", "user", "users", "c"
        )

        private val YOUTUBE_ACCOUNT = Regex(
            "youtube\\.com/(?:@([^/?#]+)|c/([^/?#]+)|user/([^/?#]+)|channel/([^/?#]+))",
            RegexOption.IGNORE_CASE
        )
        private val REDDIT_ACCOUNT = Regex(
            "reddit\\.com/(?:r|user|u)/([^/?#]+)",
            RegexOption.IGNORE_CASE
        )
        private val TUMBLR_ACCOUNT = Regex(
            "([a-z0-9-]+)\\.tumblr\\.com/",
            RegexOption.IGNORE_CASE
        )
        private val TWITCH_ACCOUNT = Regex(
            "twitch\\.tv/([^/?#]+)/clip/",
            RegexOption.IGNORE_CASE
        )
        private val FACEBOOK_ACCOUNT = Regex(
            "facebook\\.com/([^/?#]+)/videos/",
            RegexOption.IGNORE_CASE
        )
        private val DAILYMOTION_ACCOUNT = Regex(
            "dailymotion\\.com/([^/?#]+)/video/",
            RegexOption.IGNORE_CASE
        )
        private val VIMEO_ACCOUNT = Regex(
            "vimeo\\.com/(?:channels|groups|ondemand)/([^/?#]+)",
            RegexOption.IGNORE_CASE
        )

        private val TWITTER_POST_ID = Regex(
            "(?:twitter|x)\\.com/[^/?#]+/status(?:es)?/(\\d+)",
            RegexOption.IGNORE_CASE
        )
        private val BLUESKY_POST = Regex(
            "bsky\\.app/profile/([^/?#]+)/post/([^/?#]+)",
            RegexOption.IGNORE_CASE
        )
        private val SNAPCHAT_SPOTLIGHT = Regex(
            "snapchat\\.com/spotlight/([^/?#]+)",
            RegexOption.IGNORE_CASE
        )
        private val FACEBOOK_VIDEO = listOf(
            Regex("[?&]v=(\\d+)", RegexOption.IGNORE_CASE),
            Regex("facebook\\.com/reel/(\\d+)", RegexOption.IGNORE_CASE),
            Regex("facebook\\.com/[^/?#]+/videos/(?:[^/?#]+/)?(\\d+)", RegexOption.IGNORE_CASE),
            Regex("fb\\.watch/([^/?#]+)", RegexOption.IGNORE_CASE)
        )
        private val REDDIT_POST = Regex(
            "reddit\\.com/r/([^/?#]+)/comments/([^/?#]+)",
            RegexOption.IGNORE_CASE
        )
        private val REDDIT_SHARE = Regex(
            "reddit\\.com/r/([^/?#]+)/s/([^/?#]+)",
            RegexOption.IGNORE_CASE
        )
        private val REDDIT_SHORT = Regex("redd\\.it/([^/?#]+)", RegexOption.IGNORE_CASE)
        private val PINTEREST_PIN = Regex(
            "pinterest\\.[a-z.]+/pin/(\\d+)",
            RegexOption.IGNORE_CASE
        )
        private val PINTEREST_SHORT = Regex("pin\\.it/([^/?#]+)", RegexOption.IGNORE_CASE)
        private val YOUTUBE_ID = Regex(
            "(?:[?&]v=|youtu\\.be/|/shorts/|/embed/|/live/|/v/)([A-Za-z0-9_-]{11})",
            RegexOption.IGNORE_CASE
        )
        private val VIMEO_ID = Regex("vimeo\\.com/(?:video/)?(\\d+)", RegexOption.IGNORE_CASE)
        private val TWITCH_CLIP = Regex(
            "twitch\\.tv/([^/?#]+)/clip/([^/?#]+)",
            RegexOption.IGNORE_CASE
        )
        private val TWITCH_CLIPS_HOST = Regex(
            "clips\\.twitch\\.tv/([^/?#]+)",
            RegexOption.IGNORE_CASE
        )
        private val TUMBLR_POST = Regex(
            "([a-z0-9-]+)\\.tumblr\\.com/post/(\\d+)",
            RegexOption.IGNORE_CASE
        )
        private val TUMBLR_POST_ALT = Regex(
            "tumblr\\.com/([^/?#]+)/(\\d+)",
            RegexOption.IGNORE_CASE
        )
        private val DAILYMOTION_ID = Regex(
            "(?:dailymotion\\.com/video/|dai\\.ly/)([a-z0-9]+)",
            RegexOption.IGNORE_CASE
        )

        private val oEmbedJson = Json { ignoreUnknownKeys = true; isLenient = true }

        /** Post id used for the item id and as the last-resort filename name. */
        fun postId(url: String, platform: Platform): String = when (platform) {
            Platform.TWITTER_X -> TWITTER_POST_ID.find(url)?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotBlank() } ?: "media"
            Platform.BLUESKY -> BLUESKY_POST.find(url)?.groupValues?.getOrNull(2)
                ?.takeIf { it.isNotBlank() } ?: "media"
            Platform.SNAPCHAT -> SNAPCHAT_SPOTLIGHT.find(url)?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotBlank() } ?: "media"
            Platform.FACEBOOK -> FACEBOOK_VIDEO.firstNotNullOfOrNull { regex ->
                regex.find(url)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            } ?: "media"
            Platform.REDDIT -> {
                val post = REDDIT_POST.find(url)
                val share = REDDIT_SHARE.find(url)
                val short = REDDIT_SHORT.find(url)
                post?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() }
                    ?: share?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() }
                    ?: short?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: "media"
            }
            Platform.PINTEREST -> {
                val pin = PINTEREST_PIN.find(url)
                val short = PINTEREST_SHORT.find(url)
                pin?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: short?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: "media"
            }
            Platform.YOUTUBE -> YOUTUBE_ID.find(url)?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotBlank() } ?: "media"
            Platform.VIMEO -> VIMEO_ID.find(url)?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotBlank() } ?: "media"
            Platform.TWITCH -> {
                val clip = TWITCH_CLIP.find(url)
                val clipsHost = TWITCH_CLIPS_HOST.find(url)
                clip?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() }
                    ?: clipsHost?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: "media"
            }
            Platform.TUMBLR -> (TUMBLR_POST.find(url) ?: TUMBLR_POST_ALT.find(url))
                ?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() } ?: "media"
            Platform.DAILYMOTION -> DAILYMOTION_ID.find(url)?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotBlank() } ?: "media"
            Platform.INSTAGRAM, Platform.TIKTOK -> "media"
        }

        /** Public oEmbed endpoint for the platforms that publish one. */
        fun oEmbedEndpoint(url: String, platform: Platform): String? {
            val encoded = URLEncoder.encode(url, "UTF-8")
            return when (platform) {
                Platform.YOUTUBE -> "https://www.youtube.com/oembed?format=json&url=$encoded"
                Platform.VIMEO -> "https://vimeo.com/api/oembed.json?url=$encoded"
                Platform.DAILYMOTION ->
                    "https://www.dailymotion.com/services/oembed?format=json&url=$encoded"
                Platform.PINTEREST -> "https://www.pinterest.com/oembed.json?url=$encoded"
                Platform.REDDIT -> "https://www.reddit.com/oembed?format=json&url=$encoded"
                // Twitch answers with an HTML page, Facebook needs an app token,
                // Tumblr's endpoint is gone and Snapchat has none.
                else -> null
            }
        }

        /** Reads `author_name` out of an oEmbed payload. */
        fun authorName(payload: String?): String? {
            if (payload.isNullOrBlank()) return null
            return runCatching {
                oEmbedJson.parseToJsonElement(payload)
                    .jsonObject["author_name"]
                    ?.jsonPrimitive
                    ?.contentOrNull
            }.getOrNull()
        }

        /**
         * Rejects names that would sanitise down to nothing (emoji-only display
         * names) and caps the length so a UUID does not dominate the filename.
         * Any script counts: channel names are often non-Latin (`팝콘매거진`).
         */
        fun usableName(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            if (trimmed.none { Character.isLetterOrDigit(it) }) return null
            return capCodePoints(trimmed, MAX_NAME_LENGTH).trim().ifEmpty { null }
        }

        /** Caps by code point so a surrogate pair is never split. */
        private fun capCodePoints(value: String, max: Int): String =
            if (value.codePointCount(0, value.length) <= max) {
                value
            } else {
                value.substring(0, value.offsetByCodePoints(0, max))
            }
    }
}
