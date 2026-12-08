package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.model.Platform
import io.github.thecasualdevuk.onedownloader.model.PlatformDetector

/**
 * The parts of a cobalt-only platform that actually differ: user-facing wording
 * and an optional link-shape rule.
 *
 * All the behaviour (cobalt call, mapper, cancellation, logging) lives in
 * [CobaltMediaRepository]; this type keeps that class free of per-site branches.
 */
data class CobaltPlatformProfile(
    /** Shown when the link is not from this platform at all. */
    val invalidUrlMessage: String,
    /** Shown when cobalt succeeded but returned nothing downloadable. */
    val emptyMessage: String,
    /** Shown when cobalt says the post/video cannot be found. */
    val notFoundMessage: String,
    /** Last-resort wording when the service error is not recognisable. */
    val fallbackMessage: String,
    /** Optional wording for private/login-only content; null keeps the raw detail. */
    val privateMessage: String? = null,
    /** Optional wording when cobalt says the post type is unsupported (e.g. Tumblr photos). */
    val unsupportedMessage: String? = null,
    /**
     * Optional extra rule for platforms that only support one link shape
     * (Snapchat: Spotlight only). Returns an error message to reject the link,
     * or null to accept it.
     */
    val extraValidation: ((String) -> String?)? = null
)

/**
 * The cobalt-only platforms and their wording.
 *
 * Adding a platform means adding an entry here (plus the enum, icon, manifest
 * filter and strings) — the ViewModel and DI pick it up automatically.
 */
object CobaltPlatformProfiles {

    private val profiles: Map<Platform, CobaltPlatformProfile> = mapOf(
        Platform.SNAPCHAT to CobaltPlatformProfile(
            invalidUrlMessage =
                "That doesn't look like a Snapchat link. Only Spotlight posts can be downloaded.",
            emptyMessage = "No media found in this Spotlight post.",
            notFoundMessage =
                "Snapchat couldn't find this Spotlight post. It may have been deleted or made private.",
            fallbackMessage =
                "Couldn't fetch this Spotlight post. It may be private, deleted, or the service is busy.",
            extraValidation = { url ->
                if (url.contains("/spotlight/")) {
                    null
                } else {
                    "Only Snapchat Spotlight links can be downloaded. " +
                        "Stories and private content need an account."
                }
            }
        ),
        Platform.FACEBOOK to CobaltPlatformProfile(
            invalidUrlMessage =
                "That doesn't look like a Facebook link. Paste a public video, reel or fb.watch link.",
            emptyMessage = "No video found in this Facebook post.",
            notFoundMessage =
                "Facebook couldn't find this video. It may have been deleted or made private.",
            fallbackMessage =
                "Couldn't fetch this Facebook video. It may be private, deleted, or the service is busy.",
            privateMessage =
                "This Facebook video is private or login-only. Only public videos can be downloaded."
        ),
        Platform.REDDIT to CobaltPlatformProfile(
            invalidUrlMessage =
                "That doesn't look like a Reddit link. Paste a post link from reddit.com.",
            emptyMessage = "No video found in this Reddit post. " +
                "Only video and GIF posts can be downloaded.",
            notFoundMessage =
                "Reddit couldn't find this post. It may have been deleted or made private.",
            fallbackMessage =
                "Couldn't fetch this Reddit post. It may be private, deleted, or the service is busy.",
            privateMessage =
                "This Reddit post is private, quarantined or login-only. " +
                    "Only public posts can be downloaded."
        ),
        Platform.PINTEREST to CobaltPlatformProfile(
            invalidUrlMessage =
                "That doesn't look like a Pinterest link. Paste a pin link from pinterest.com.",
            emptyMessage = "No media found in this pin.",
            notFoundMessage =
                "Pinterest couldn't find this pin. It may have been deleted or made private.",
            fallbackMessage =
                "Couldn't fetch this pin. It may be private, deleted, or the service is busy.",
            privateMessage =
                "This pin is private or login-only. Only public pins can be downloaded."
        ),
        Platform.YOUTUBE to CobaltPlatformProfile(
            invalidUrlMessage =
                "That doesn't look like a YouTube link. Paste a video, Shorts or youtu.be link.",
            emptyMessage = "No video found for this YouTube link.",
            notFoundMessage =
                "YouTube couldn't find this video. It may have been deleted or made private.",
            fallbackMessage =
                "Couldn't fetch this YouTube video. It may be private, age-restricted, " +
                    "or the service is busy.",
            privateMessage =
                "This YouTube video is private, age-restricted or members-only. " +
                    "Only public videos can be downloaded."
        ),
        Platform.VIMEO to CobaltPlatformProfile(
            invalidUrlMessage =
                "That doesn't look like a Vimeo link. Paste a video link from vimeo.com.",
            // Cobalt reports Vimeo's removed, private/password-protected and
            // region-restricted (API error_code 5451) videos all as fetch.empty,
            // so the wording names every cause instead of picking one.
            emptyMessage =
                "No video was returned for this Vimeo link. It may have been removed, made " +
                    "private or password-protected, or blocked in this region.",
            notFoundMessage =
                "Vimeo couldn't find this video. It may have been deleted or made private.",
            fallbackMessage =
                "Vimeo couldn't be reached by the download service. The video may be private " +
                    "or password-protected, Vimeo may be blocking the service, or the service " +
                    "may be busy.",
            privateMessage =
                "This Vimeo video is private or password-protected. " +
                    "Only public videos can be downloaded."
        ),
        Platform.TWITCH to CobaltPlatformProfile(
            invalidUrlMessage =
                "That doesn't look like a Twitch clip link. Paste a clip from twitch.tv.",
            emptyMessage = "No video found for this Twitch clip.",
            notFoundMessage = "Twitch couldn't find this clip. It may have been deleted.",
            fallbackMessage =
                "Couldn't fetch this Twitch clip. It may be unavailable or the service is busy.",
            extraValidation = { url ->
                val host = PlatformDetector.hostOf(url).orEmpty()
                if (host.startsWith("clips.twitch.tv") || url.contains("/clip/", ignoreCase = true)) {
                    null
                } else {
                    "Only Twitch clips can be downloaded. Live streams and VODs are not supported."
                }
            }
        ),
        Platform.TUMBLR to CobaltPlatformProfile(
            invalidUrlMessage =
                "That doesn't look like a Tumblr post link. Paste a post from tumblr.com.",
            emptyMessage = "No video found in this Tumblr post. " +
                "Only video posts can be downloaded.",
            notFoundMessage =
                "Tumblr couldn't find this post. It may have been deleted or made private.",
            fallbackMessage =
                "Couldn't fetch this Tumblr post. It may be private, deleted, " +
                    "or the service is busy.",
            privateMessage =
                "This Tumblr post is private or login-only. Only public video posts can be downloaded.",
            unsupportedMessage =
                "Only video posts from Tumblr can be downloaded. " +
                    "Photo and text posts aren't supported."
        ),
        Platform.DAILYMOTION to CobaltPlatformProfile(
            invalidUrlMessage =
                "That doesn't look like a Dailymotion link. " +
                    "Paste a video link from dailymotion.com or dai.ly.",
            emptyMessage = "No video found for this Dailymotion link.",
            notFoundMessage =
                "Dailymotion couldn't find this video. It may have been deleted or made private.",
            fallbackMessage =
                "Couldn't fetch this Dailymotion video. It may be private, deleted, " +
                    "or the service is busy.",
            privateMessage =
                "This Dailymotion video is private or login-only. " +
                    "Only public videos can be downloaded."
        )
    )

    fun of(platform: Platform): CobaltPlatformProfile? = profiles[platform]

    fun require(platform: Platform): CobaltPlatformProfile =
        profiles[platform] ?: error("No cobalt profile registered for $platform")

    /** Every platform handled by the generic cobalt path. */
    val platforms: Set<Platform> get() = profiles.keys
}
