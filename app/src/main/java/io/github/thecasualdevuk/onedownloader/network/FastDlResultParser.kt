package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.model.MediaType
import java.net.URLDecoder

/**
 * Turns the DOM data scraped from fastdl.app into the app's [MediaItem] model.
 *
 * fastdl.app hands out signed `media.fastdl.app/get?...` URLs that already
 * carry the original filename (`filename=`), so the extension is read from
 * there instead of guessing from the wrapper URL path.
 *
 * The author is usually part of the shared Instagram URL, but links copied from
 * the Instagram app look like `instagram.com/p/<code>/` and contain no handle.
 * In that case [toMediaItems] uses the handle that fastdl.app returned in its
 * own API payload (`meta.username`).
 */
object FastDlResultParser {

    private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "webm", "mkv")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "gif")

    private val SHORTCODE_PATTERN =
        Regex("instagram\\.com/(?:[^/]+/)?(?:p|reel|reels|tv)/([^/?#&]+)")
    private val STORY_USER_PATTERN = Regex("instagram\\.com/stories/([^/?#&]+)")
    private val HIGHLIGHT_PATTERN = Regex("instagram\\.com/stories/highlights/(\\d+)")
    private val PROFILE_SEGMENT_PATTERN = Regex("instagram\\.com/([^/?#&]+)")

    private val RESERVED_SEGMENTS = setOf(
        "p", "reel", "reels", "tv", "stories", "highlights", "explore", "accounts"
    )

    fun toMediaItems(
        items: List<ScrapedMedia>,
        sourceUrl: String,
        author: String? = null
    ): List<MediaItem> {
        if (items.isEmpty()) return emptyList()

        val isReel = sourceUrl.contains("/reel/") || sourceUrl.contains("/reels/")
        val isStory = sourceUrl.contains("/stories/") || sourceUrl.contains("/highlights/")
        val isCarousel = items.size > 1
        val shortcode = shortcodeOf(sourceUrl)
        val handle = handleOf(sourceUrl) ?: normalizeAuthor(author) ?: "instagram"

        return items.mapIndexed { index, scraped ->
            val extension = extensionOf(scraped.fileName, scraped.downloadUrl, scraped.isVideo)
            // Always check extension to detect videos (may be missed in JS extraction)
            val isVideo = scraped.isVideo || extension in VIDEO_EXTENSIONS

            val type = when {
                isStory -> MediaType.STORY
                isReel -> MediaType.REEL
                isVideo -> MediaType.VIDEO
                isCarousel -> MediaType.CAROUSEL
                else -> MediaType.IMAGE
            }

            MediaItem(
                id = "${shortcode}_$index",
                type = type,
                // For videos, don't fall back to downloadUrl (video URL) as preview - use thumbUrl only
                // If no thumbnail, previewUrl will be empty and UI shows placeholder
                previewUrl = if (isVideo) scraped.thumbUrl.orEmpty() else (scraped.thumbUrl ?: scraped.downloadUrl),
                downloadUrl = scraped.downloadUrl,
                proxyUrl = scraped.downloadUrl,
                width = 0,
                height = 0,
                ownerHandle = handle,
                timestamp = System.currentTimeMillis(),
                index = index,
                extension = extension
            )
        }
    }

    private fun extensionOf(fileName: String?, href: String, isVideo: Boolean): String {
        extensionFromName(fileName)?.let { return it }

        // The signed URL also embeds the original CDN URL in `uri=`.
        queryParameter(href, "uri")?.let { embedded ->
            extensionFromName(embedded)?.let { return it }
        }

        extensionFromName(href.substringBefore('?'))?.let { return it }

        return if (isVideo) "mp4" else "jpg"
    }

    private fun extensionFromName(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val candidate = value
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('.', "")
            .lowercase()
        if (candidate.isBlank() || candidate.length > 5) return null
        return candidate.takeIf { it in VIDEO_EXTENSIONS || it in IMAGE_EXTENSIONS }
    }

    /** Minimal query-string reader so this object stays testable on the JVM. */
    private fun queryParameter(url: String, name: String): String? {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isBlank()) return null
        for (pair in query.split('&')) {
            if (pair.substringBefore('=') != name) continue
            return decode(pair.substringAfter('=', ""))
        }
        return null
    }

    private fun decode(value: String): String =
        try {
            URLDecoder.decode(value, "UTF-8")
        } catch (e: Exception) {
            value
        }

    private fun normalizeAuthor(raw: String?): String? =
        raw?.trim()
            ?.removePrefix("@")
            ?.substringBefore(' ')
            ?.takeIf { it.isNotBlank() }

    private fun shortcodeOf(url: String): String {
        SHORTCODE_PATTERN.find(url)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?.let { return it }

        HIGHLIGHT_PATTERN.find(url)
            ?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?.let { return "highlight_$it" }

        STORY_USER_PATTERN.find(url)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() && it !in RESERVED_SEGMENTS }
            ?.let { return "story_$it" }

        // Profile URL: use username as shortcode for better ID
        PROFILE_SEGMENT_PATTERN.find(url)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() && it !in RESERVED_SEGMENTS }
            ?.let { return "profile_$it" }

        return "instagram"
    }

    /** Handle from the shared URL, or null when the URL is a bare `/p/<code>/` link. */
    private fun handleOf(url: String): String? {
        STORY_USER_PATTERN.find(url)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() && it !in RESERVED_SEGMENTS }
            ?.let { return it }

        return PROFILE_SEGMENT_PATTERN.find(url)
            ?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() && it !in RESERVED_SEGMENTS }
    }
}
