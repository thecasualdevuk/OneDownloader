package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.model.MediaType

/**
 * Turns the media entries scraped from snaptik.app into the app's [MediaItem]
 * model.
 *
 * snaptik.app returns a single `downloadUrl` for videos and an `images[]` array
 * for photo posts / slideshows. The WebView normalises both shapes into
 * [ScrapedMedia] entries, so this parser only has to derive the TikTok handle,
 * post id, media type and file extension.
 */
object TikTokResultParser {

    private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "webm", "mkv")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "gif")

    private val POST_ID_PATTERNS = listOf(
        Regex("tiktok\\.com/@[^/]+/(?:video|photo)/(\\d+)"),
        Regex("tiktok\\.com/(?:v|embed)/(\\d+)"),
        Regex("vm\\.tiktok\\.com/([A-Za-z0-9]+)"),
        Regex("vt\\.tiktok\\.com/([A-Za-z0-9]+)"),
        Regex("tiktok\\.com/t/([A-Za-z0-9]+)")
    )

    private val HANDLE_PATTERN = Regex("tiktok\\.com/@([^/?#&]+)")

    fun toMediaItems(
        items: List<ScrapedMedia>,
        sourceUrl: String,
        author: String? = null
    ): List<MediaItem> {
        if (items.isEmpty()) return emptyList()

        val handle = handleOf(sourceUrl) ?: normalizeAuthor(author) ?: "tiktok"
        val postId = postIdOf(sourceUrl) ?: "tiktok"
        val isCarousel = items.size > 1

        return items.mapIndexed { index, scraped ->
            val extension = extensionOf(scraped.fileName, scraped.downloadUrl, scraped.isVideo)
            // Check the extension too, in case the JS extractor missed the video flag.
            val isVideo = scraped.isVideo || extension in VIDEO_EXTENSIONS

            val type = when {
                isVideo -> MediaType.VIDEO
                isCarousel -> MediaType.CAROUSEL
                else -> MediaType.IMAGE
            }

            MediaItem(
                id = "${postId}_$index",
                type = type,
                // Videos should not fall back to the video URL as a preview image.
                previewUrl = if (isVideo) {
                    scraped.thumbUrl.orEmpty()
                } else {
                    scraped.thumbUrl ?: scraped.downloadUrl
                },
                downloadUrl = scraped.downloadUrl,
                proxyUrl = null,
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

    private fun normalizeAuthor(raw: String?): String? =
        raw?.trim()
            ?.removePrefix("@")
            ?.substringBefore(' ')
            ?.takeIf { it.isNotBlank() }

    private fun postIdOf(url: String): String? {
        for (pattern in POST_ID_PATTERNS) {
            val match = pattern.find(url) ?: continue
            val value = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
            if (value != null) return value
        }
        return null
    }

    /** Handle from a canonical `tiktok.com/@user/...` link, if present. */
    private fun handleOf(url: String): String? =
        HANDLE_PATTERN.find(url)
            ?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
}
