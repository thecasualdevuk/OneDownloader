package io.github.thecasualdevuk.onedownloader.model

import java.net.URI
import java.net.URL
import java.util.Locale

/**
 * A supported source platform.
 *
 * [folder] is the on-disk subfolder name passed to the download service; it is
 * run through `FileNameBuilder.sanitizePlatform`, which keeps `TWITTER_X` as
 * `twitter-X` and leaves the other names untouched.
 *
 * This enum is pure detection/folder metadata. Which platforms are served by the
 * shared cobalt-only path lives in `CobaltPlatformProfiles`.
 */
enum class Platform(
    val folder: String,
    val referer: String,
    val label: String,
    private val hosts: Set<String>,
    /** Optional full-host rule for platforms with many regional domains. */
    private val hostPattern: Regex? = null
) {
    INSTAGRAM(
        folder = "Instagram",
        referer = "https://www.instagram.com/",
        label = "Instagram",
        hosts = setOf("instagram.com")
    ),
    TWITTER_X(
        folder = "TWITTER_X",
        referer = "https://x.com/",
        label = "Twitter/X",
        hosts = setOf("twitter.com", "x.com")
    ),
    TIKTOK(
        folder = "TikTok",
        referer = "https://www.tiktok.com/",
        label = "TikTok",
        hosts = setOf("tiktok.com")
    ),
    SNAPCHAT(
        folder = "Snapchat",
        referer = "https://www.snapchat.com/",
        label = "Snapchat",
        hosts = setOf("snapchat.com")
    ),
    BLUESKY(
        folder = "Bluesky",
        referer = "https://bsky.app/",
        label = "Bluesky",
        hosts = setOf("bsky.app")
    ),
    FACEBOOK(
        folder = "Facebook",
        referer = "https://www.facebook.com/",
        label = "Facebook",
        hosts = setOf("facebook.com", "fb.watch", "fb.com")
    ),
    REDDIT(
        folder = "Reddit",
        referer = "https://www.reddit.com/",
        label = "Reddit",
        hosts = setOf("reddit.com", "redd.it")
    ),
    PINTEREST(
        folder = "Pinterest",
        referer = "https://www.pinterest.com/",
        label = "Pinterest",
        hosts = setOf("pin.it"),
        // Regional sites: pinterest.com, pinterest.de, pinterest.co.uk,
        // pinterest.com.au, plus any www./m. subdomain. Anchored to the whole
        // host, so pinterest.com.evil.example cannot match.
        hostPattern = Regex(
            "^(?:[a-z0-9-]+\\.)?pinterest\\.(?:[a-z]{2,3}|(?:com|co)\\.[a-z]{2})$",
            RegexOption.IGNORE_CASE
        )
    ),
    YOUTUBE(
        folder = "YouTube",
        referer = "https://www.youtube.com/",
        label = "YouTube",
        hosts = setOf("youtube.com", "youtu.be", "youtube-nocookie.com")
    ),
    VIMEO(
        folder = "Vimeo",
        referer = "https://vimeo.com/",
        label = "Vimeo",
        hosts = setOf("vimeo.com")
    ),
    TWITCH(
        folder = "Twitch",
        referer = "https://www.twitch.tv/",
        label = "Twitch",
        hosts = setOf("twitch.tv")
    ),
    TUMBLR(
        folder = "Tumblr",
        referer = "https://www.tumblr.com/",
        label = "Tumblr",
        hosts = setOf("tumblr.com")
    ),
    DAILYMOTION(
        folder = "Dailymotion",
        referer = "https://www.dailymotion.com/",
        label = "Dailymotion",
        hosts = setOf("dailymotion.com", "dai.ly")
    );

    /** True for the bare host and any subdomain, never for look-alikes such as `netflix.com`. */
    fun matchesHost(host: String): Boolean {
        val clean = host.lowercase(Locale.ROOT).removeSuffix(".")
        if (hosts.any { clean == it || clean.endsWith(".$it") }) return true
        return hostPattern?.matches(clean) == true
    }
}

/**
 * Maps a pasted or shared link to a [Platform].
 *
 * Detection is based on the parsed host, not on `String.contains`, so links like
 * `https://netflix.com/...` (which contain "x.com") or `instagram.com.evil.example`
 * are not misclassified.
 */
object PlatformDetector {

    fun detect(rawUrl: String?): Platform? {
        val host = hostOf(rawUrl) ?: return null
        return Platform.values().firstOrNull { it.matchesHost(host) }
    }

    /** Returns the lower-case host of [rawUrl], tolerating links without a scheme. */
    fun hostOf(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val host = runCatching { URI(candidate).host }.getOrNull()
            ?: runCatching { URL(candidate).host }.getOrNull()
            ?: return null

        return host.lowercase(Locale.ROOT).removeSuffix(".").takeIf { it.isNotBlank() }
    }

    /** "Instagram, Twitter/X, TikTok, Snapchat and Bluesky" — used in error messages. */
    fun supportedLabels(): String {
        val labels = Platform.values().map { it.label }
        return when (labels.size) {
            0 -> ""
            1 -> labels.first()
            else -> labels.dropLast(1).joinToString(", ") + " and " + labels.last()
        }
    }
}
