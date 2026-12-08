package io.github.thecasualdevuk.onedownloader.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/**
 * Fetches a tweet and its media.
 *
 * Strategy:
 *  1. The public syndication endpoint (`cdn.syndication.twimg.com`) needs no login and is
 *     the most stable source for public tweets. It returns a compact JSON payload with
 *     the author handle and all attached media.
 *  2. If that fails (e.g. the tweet is age-restricted) we fall back to the GraphQL
 *     `TweetResultByRestId` query, which can use the signed-in session cookies.
 *
 * Every failure is surfaced as an exception so callers can show an error instead of crashing.
 */
class TwitterApiClient(
    private val okHttpClient: OkHttpClient,
    private val json: Json
) {

    fun extractTweetId(url: String): String? {
        val patterns = listOf(
            "twitter\\.com/[^/]+/status(?:es)?/(\\d+)".toRegex(),
            "x\\.com/[^/]+/status(?:es)?/(\\d+)".toRegex(),
            "(?:twitter|x)\\.com/i/web/status/(\\d+)".toRegex(),
            "//(?:mobile\\.)?(?:twitter|x)\\.com/[^/]+/status(?:es)?/(\\d+)".toRegex()
        )
        for (pattern in patterns) {
            val match = pattern.find(url)
            if (match != null) return match.groupValues[1]
        }
        return null
    }

    /**
     * Public, no-auth lookup (syndication API). Throws [TwitterApiException] on failure.
     * Used by the "Non-login" path so no account is ever touched.
     */
    fun fetchPublic(tweetId: String): TweetFetchResult = fetchSyndication(tweetId)

    /**
     * Session-backed lookup (GraphQL). Throws [TwitterApiException] on failure.
     * Only used by the login paths.
     */
    fun fetchLoggedIn(tweetId: String, cookies: String): TweetFetchResult =
        fetchGraphQl(tweetId, cookies)

    // ---------------------------------------------------------------------------------
    // Syndication (public, no auth)
    // ---------------------------------------------------------------------------------

    private fun fetchSyndication(tweetId: String): TweetFetchResult {
        val url = "https://cdn.syndication.twimg.com/tweet-result?id=$tweetId&lang=en&token=a"
        TwitterApiLogger.d("[SYNDICATION] Request URL: $url")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", WEB_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        val result = parseSyndication(execute(request))
        TwitterApiLogger.d("[SYNDICATION] Response username: ${result.username}, mediaCount: ${result.media.size}")
        result.media.forEachIndexed { index, item ->
            TwitterApiLogger.d("[SYNDICATION] Media[$index]: id=${item.id}, type=${item.type}, preview=${item.previewUrl}, download=${item.downloadUrl}")
        }
        return result
    }

    internal fun parseSyndication(body: String): TweetFetchResult {
        TwitterApiLogger.d("[SYNDICATION_PARSE] Response body preview: ${body.take(500)}")
        val tweet = json.decodeFromString<SyndicationTweet>(body)
        TwitterApiLogger.d("[SYNDICATION_PARSE] typename=${tweet.__typename}, id=${tweet.id_str}, text=${tweet.text?.take(100)}")
        if (tweet.__typename != null && tweet.__typename != "Tweet") {
            TwitterApiLogger.w("[SYNDICATION_PARSE] Tweet unavailable, typename: ${tweet.__typename}")
            throw TwitterApiException(0, "Tweet is unavailable (${tweet.__typename})")
        }

        val username = tweet.user?.screen_name?.takeIf { it.isNotBlank() } ?: "unknown"
        val media = mutableListOf<TweetMediaItem>()

        TwitterApiLogger.d("[SYNDICATION_PARSE] mediaDetails count: ${tweet.mediaDetails?.size}, photos count: ${tweet.photos?.size}")
        tweet.mediaDetails?.forEach { item ->
            TwitterApiLogger.d("[SYNDICATION_PARSE] Media item: type=${item.type}, url=${item.media_url_https}, id=${item.id_str}, key=${item.media_key}")
            val type = item.type.orEmpty()
            when (type) {
                "photo" -> {
                    val src = item.media_url_https
                    if (!src.isNullOrBlank()) {
                        TwitterApiLogger.d("[SYNDICATION_PHOTO] Creating media item with src=$src, originalUrl=${originalPhotoUrl(src)}")
                        media += TweetMediaItem(
                            id = item.id_str ?: item.media_key ?: "",
                            type = "photo",
                            previewUrl = src,
                            downloadUrl = originalPhotoUrl(src),
                            width = item.original_info?.width ?: 0,
                            height = item.original_info?.height ?: 0
                        )
                    }
                }
                "video", "animated_gif" -> {
                    val mp4 = bestMp4(item.video_info?.variants)
                    TwitterApiLogger.d("[SYNDICATION_VIDEO] MP4 URL: $mp4")
                    if (!mp4.isNullOrBlank()) {
                        media += TweetMediaItem(
                            id = item.id_str ?: item.media_key ?: "",
                            type = "video",
                            previewUrl = item.media_url_https ?: "",
                            downloadUrl = mp4,
                            width = item.original_info?.width ?: 0,
                            height = item.original_info?.height ?: 0
                        )
                    }
                }
            }
        }

        // Fallback to the summary lists when `mediaDetails` is absent.
        if (media.isEmpty()) {
            TwitterApiLogger.d("[SYNDICATION_FALLBACK] No mediaDetails, using photos/video fallback")
            tweet.photos.orEmpty().forEach { photo ->
                val src = photo.url
                TwitterApiLogger.d("[SYNDICATION_PHOTO_FALLBACK] Photo url: $src, w=${photo.width}, h=${photo.height}")
                if (!src.isNullOrBlank()) {
                    media += TweetMediaItem(
                        id = "",
                        type = "photo",
                        previewUrl = src,
                        downloadUrl = originalPhotoUrl(src),
                        width = photo.width ?: 0,
                        height = photo.height ?: 0
                    )
                }
            }
            val mp4 = bestMp4(tweet.video?.variants)
            if (!mp4.isNullOrBlank()) {
                media += TweetMediaItem(
                    id = "",
                    type = "video",
                    previewUrl = tweet.video?.poster ?: "",
                    downloadUrl = mp4,
                    width = 0,
                    height = 0
                )
            }
        }

        TwitterApiLogger.d("[SYNDICATION_PARSE] Final media count: ${media.size}")
        return TweetFetchResult(username, media)
    }

    private fun bestMp4(variants: List<SyndicationVariant>?): String? {
        if (variants.isNullOrEmpty()) return null
        val mp4 = variants.filter { it.content_type == "video/mp4" && !it.url.isNullOrBlank() }
        val pool = mp4.ifEmpty { variants.filter { it.url?.contains(".mp4") == true } }
        return pool.maxByOrNull { it.bitrate ?: 0 }?.url
    }

    /** Request the original, full-resolution photo from pbs.twimg.com. */
    internal fun originalPhotoUrl(raw: String): String {
        if (raw.isBlank()) return raw
        val base = raw.substringBefore("?")
        // Twitter's ?format=jpg&name=orig only works reliably for JPEG images.
        // For PNG, GIF, WebP - the thumbnail URL IS the original (Twitter doesn't provide
        // higher resolution versions through this endpoint anymore).
        val lowerBase = base.lowercase()
        return when {
            lowerBase.endsWith(".jpg") || lowerBase.endsWith(".jpeg") -> {
                "$base?format=jpg&name=orig"
            }
            else -> base // Use as-is for PNG, GIF, WebP and other formats
        }
    }

    // ---------------------------------------------------------------------------------
    // GraphQL fallback (uses session cookies when present)
    // ---------------------------------------------------------------------------------

    private fun fetchGraphQl(tweetId: String, cookies: String): TweetFetchResult {
        val csrfToken = Regex("(?:^|;\\s*)ct0=([^;]+)").find(cookies)?.groupValues?.getOrNull(1).orEmpty()

        val variables = buildString {
            append("{\"tweetId\":\"").append(tweetId).append("\",")
            append("\"withCommunity\":false,\"includePromotedContent\":false,\"withVoice\":false}")
        }
        val features = "{\"creator_subscriptions_tweet_preview_api_enabled\":true," +
            "\"tweetypie_unmention_optimization_enabled\":true," +
            "\"responsive_web_edit_tweet_api_enabled\":true," +
            "\"graphql_is_translatable_rweb_tweet_is_translatable_enabled\":true," +
            "\"view_counts_everywhere_api_enabled\":true," +
            "\"longform_notetweets_consumption_enabled\":true," +
            "\"responsive_web_twitter_article_tweet_consumption_enabled\":false," +
            "\"tweet_awards_web_tipping_enabled\":false," +
            "\"freedom_of_speech_not_reach_fetch_enabled\":true," +
            "\"standardized_nudges_misinfo\":true," +
            "\"tweet_with_visibility_results_prefer_gql_limited_actions_policy_enabled\":true," +
            "\"longform_notetweets_rich_text_read_enabled\":true," +
            "\"longform_notetweets_inline_media_enabled\":true," +
            "\"responsive_web_graphql_exclude_directive_enabled\":true," +
            "\"verified_phone_label_enabled\":false," +
            "\"responsive_web_graphql_skip_user_profile_image_extensions_enabled\":false," +
            "\"responsive_web_graphql_timeline_navigation_enabled\":true," +
            "\"responsive_web_enhance_cards_enabled\":false}"

        val url = "https://twitter.com/i/api/graphql/DJS3BdhUhcaEpZ7B7irJDg/TweetResultByRestId" +
            "?variables=${enc(variables)}&features=${enc(features)}"
        TwitterApiLogger.d("[GRAPHQL] Request URL: $url")
        // Never log the cookie jar or CSRF token: both grant access to the saved account.

        val request = Request.Builder()
            .url(url)
            .header(
                "Authorization",
                "Bearer AAAAAAAAAAAAAAAAAAAAAANRILgAAAAAAnNwIzUejRCOuH5E6I8xnZz4puTs%3D1Zv7ttfk8LF81IUq16cHjhLTvJu4FA33AGWWjCpTnA"
            )
            .header("x-csrf-token", csrfToken)
            .header("cookie", cookies)
            .header("user-agent", WEB_USER_AGENT)
            .header("Referer", "https://twitter.com")
            .header("Origin", "https://twitter.com")
            .header("Accept", "*/*")
            .header("Accept-Language", "en-US")
            .build()

        val requestBody = execute(request)
        val result = json.decodeFromString<TweetResult>(requestBody)
        TwitterApiLogger.d("[GRAPHQL] Result username: ${result.username}, mediaCount: ${result.media.size}")
        result.media.forEachIndexed { index, item ->
            TwitterApiLogger.d("[GRAPHQL] Media[$index]: id=${item.id}, type=${item.type}, url=${item.url}, videoUrl=${item.videoUrl}, size=${item.width}x${item.height}")
        }
        val username = result.username ?: "unknown"
        val media = result.media.map { item ->
            TweetMediaItem(
                id = item.id,
                type = if (item.videoUrl.isNullOrBlank()) "photo" else "video",
                previewUrl = item.url,
                downloadUrl = item.videoUrl?.takeIf { it.isNotBlank() }
                    ?: originalPhotoUrl(item.url),
                width = item.width,
                height = item.height
            )
        }
        return TweetFetchResult(username, media)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    internal fun execute(request: Request): String = executeInternal(request)

    private fun executeInternal(request: Request): String {
        TwitterApiLogger.d("[HTTP_EXEC] Request URL: ${request.url}")
        TwitterApiLogger.d("[HTTP_EXEC] Request headers: ${request.headers.toMultimap()}")
        okHttpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            TwitterApiLogger.d("[HTTP_EXEC] Response code: ${response.code}, successful: ${response.isSuccessful}")
            if (!response.isSuccessful) {
                TwitterApiLogger.w("[HTTP_EXEC] Response NOT successful. Code: ${response.code}, Body: ${body.take(500)}")
                throw TwitterApiException(response.code, body.take(300))
            }
            if (body.isBlank()) {
                TwitterApiLogger.w("[HTTP_EXEC] Response body is blank")
                throw TwitterApiException(response.code, "Empty response")
            }
            if (body.trimStart().startsWith("<")) {
                TwitterApiLogger.w("[HTTP_EXEC] Unexpected HTML response: ${body.take(500)}")
                throw TwitterApiException(response.code, "Unexpected HTML response")
            }
            TwitterApiLogger.d("[HTTP_EXEC] Response body length: ${body.length}")
            return body
        }
    }

    private companion object {
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    }
}

/** Normalised tweet payload used by the repository. */
data class TweetFetchResult(
    val username: String,
    val media: List<TweetMediaItem>
)

data class TweetMediaItem(
    val id: String,
    val type: String,
    val previewUrl: String,
    val downloadUrl: String,
    val width: Int,
    val height: Int
)

// ---------------------------------------------------------------------------------------
// Syndication models
// ---------------------------------------------------------------------------------------

@Serializable
private data class SyndicationTweet(
    val __typename: String? = null,
    val id_str: String? = null,
    val text: String? = null,
    val user: SyndicationUser? = null,
    val mediaDetails: List<SyndicationMedia>? = null,
    val photos: List<SyndicationPhoto>? = null,
    val video: SyndicationVideo? = null
)

@Serializable
private data class SyndicationUser(
    val screen_name: String? = null
)

@Serializable
private data class SyndicationMedia(
    val id_str: String? = null,
    val media_key: String? = null,
    val type: String? = null,
    val media_url_https: String? = null,
    val original_info: SyndicationOriginalInfo? = null,
    val video_info: SyndicationVideoInfo? = null
)

@Serializable
private data class SyndicationOriginalInfo(
    val width: Int? = null,
    val height: Int? = null
)

@Serializable
private data class SyndicationVideoInfo(
    val variants: List<SyndicationVariant>? = null
)

@Serializable
private data class SyndicationVariant(
    val bitrate: Int? = null,
    val content_type: String? = null,
    val url: String? = null
)

@Serializable
private data class SyndicationPhoto(
    val url: String? = null,
    val width: Int? = null,
    val height: Int? = null
)

@Serializable
private data class SyndicationVideo(
    val variants: List<SyndicationVariant>? = null,
    val poster: String? = null
)

// ---------------------------------------------------------------------------------------
// GraphQL fallback models
// ---------------------------------------------------------------------------------------

@Serializable
data class TweetResult(
    val data: DataDTO? = null
) {
    val restId: String?
        get() = data?.tweetResult?.result?.rest_id

    val username: String?
        get() = data?.tweetResult?.result?.core?.user_results?.result?.legacy?.screen_name

    val media: List<TweetMedia>
        get() {
            val legacy = data?.tweetResult?.result?.legacy ?: return emptyList()
            val entities = legacy.extended_entities ?: return emptyList()
            return entities.media.orEmpty().mapNotNull { m ->
                val type = m.type ?: return@mapNotNull null
                val variants = m.video_info?.variants.orEmpty()
                val mp4Candidates = variants.filter { it.content_type == "video/mp4" }
                val pool = mp4Candidates.ifEmpty { variants.filter { it.url?.contains(".mp4") == true } }
                val mp4 = pool.maxByOrNull { it.bitrate }?.url
                if (type != "photo" && mp4.isNullOrBlank()) return@mapNotNull null
                TweetMedia(
                    id = m.id_str ?: m.media_id ?: "",
                    type = type,
                    url = m.media_url_https ?: "",
                    videoUrl = mp4,
                    width = m.sizes?.large?.w ?: 0,
                    height = m.sizes?.large?.h ?: 0
                )
            }
        }
}

@Serializable
data class DataDTO(
    val tweetResult: ResultDTO? = null
)

@Serializable
data class ResultDTO(
    val result: ResultBean? = null
)

@Serializable
data class ResultBean(
    val core: CoreModel? = null,
    val legacy: LegacyModel? = null,
    val rest_id: String? = null
)

@Serializable
data class CoreModel(
    val user_results: UserResults? = null
)

@Serializable
data class UserResults(
    val result: UserResult? = null
)

@Serializable
data class UserResult(
    val legacy: UserLegacy? = null
)

@Serializable
data class UserLegacy(
    val screen_name: String? = null
)

@Serializable
data class LegacyModel(
    val extended_entities: ExtendedEntities? = null,
    val full_text: String? = null,
    val created_at: String? = null
)

@Serializable
data class ExtendedEntities(
    val media: List<MediaEntity>? = null
)

@Serializable
data class MediaEntity(
    val id_str: String? = null,
    val media_id: String? = null,
    val type: String? = null,
    val media_url_https: String? = null,
    val sizes: Sizes? = null,
    val video_info: VideoInfo? = null
)

@Serializable
data class Sizes(
    val large: Size? = null
)

@Serializable
data class Size(
    val w: Int = 0,
    val h: Int = 0
)

@Serializable
data class VideoInfo(
    val variants: List<VideoVariant>? = null
)

@Serializable
data class VideoVariant(
    val bitrate: Int = 0,
    val content_type: String? = null,
    val url: String? = null
)

@Serializable
data class TweetMedia(
    val id: String,
    val type: String,
    val url: String,
    val videoUrl: String?,
    val width: Int,
    val height: Int
)

class TwitterApiException(val code: Int, message: String) : Exception(message)
