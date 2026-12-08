package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.ParsedMedia
import io.github.thecasualdevuk.onedownloader.model.ParsedMediaItem
import io.github.thecasualdevuk.onedownloader.model.ParsedMediaKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.util.ArrayList
import java.util.Collection
import java.util.Iterator
import java.util.LinkedHashSet

/**
 * Parses the non-API Instagram sources:
 *
 *  - the public `/embed/captioned/` HTML page (photos and the first video),
 *  - the JSON produced by [InstagramFetchActivity]'s injected JavaScript,
 *  - URL normalization/avatar filtering for WebView-captured media.
 *
 * Everything here is pure Kotlin so it can be unit tested without Android.
 */
object InstagramHtmlParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val videoUrlRegex = Regex("\"video_url\"\\s*:\\s*\"([^\"]+)\"")
    private val displayUrlRegex = Regex("\"display_url\"\\s*:\\s*\"([^\"]+)\"")
    private val ogImageRegex = Regex(
        "<meta[^>]+property=\"og:image\"[^>]+content=\"([^\"]+)\"",
        RegexOption.IGNORE_CASE
    )
    private val ogVideoRegex = Regex(
        "<meta[^>]+property=\"og:video\"[^>]+content=\"([^\"]+)\"",
        RegexOption.IGNORE_CASE
    )
    private val embeddedImgRegex = Regex(
        "<img[^>]+class=\"[^\"]*EmbeddedMediaImage[^\"]*\"[^>]*>",
        RegexOption.IGNORE_CASE
    )
    private val srcAttrRegex = Regex("src=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val videoTagRegex = Regex("<video[^>]+src=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val ownerAltRegex = Regex(
        "alt=\"Instagram post shared by (?:&#064;|&#x40;|@)([A-Za-z0-9._]+)\"",
        RegexOption.IGNORE_CASE
    )
    private val ownerProfileRegex = Regex(
        "instagram\\.com/([A-Za-z0-9._]+)/\\?utm_source=ig_embed",
        RegexOption.IGNORE_CASE
    )

    /** Media yielded by the injected JavaScript. */
    @Serializable
    data class JsMedia(
        val type: String = "",
        val url: String = "",
        val width: Int = 0,
        val height: Int = 0
    )

    @Serializable
    data class JsExtraction(
        val owner: String? = null,
        val media: List<JsMedia> = emptyList(),
        val loginWall: Boolean = false
    )

    fun unescape(raw: String): String = raw
        .replace("\\u0026", "&")
        .replace("\\/", "/")
        .replace("&amp;", "&")
        .replace("&#064;", "@")
        .replace("&#x40;", "@")
        .replace("&quot;", "\"")
        .replace("\\\"", "\"")

    /**
     * Extracts the first photo or video from a public embed page.
     *
     * Embed pages only expose the first slide of a carousel, but they are a useful
     * last-resort fallback for single-photo posts when the WebView is rate-limited.
     */
    fun parseEmbedHtml(html: String): ParsedMedia {
        val video = firstGroup(videoUrlRegex, html) ?: firstGroup(videoTagRegex, html)
        val image = embeddedImgRegex.find(html)?.value
            ?.let { firstGroup(srcAttrRegex, it) }
            ?: firstGroup(displayUrlRegex, html)
            ?: firstGroup(ogImageRegex, html)
        val ogVideo = firstGroup(ogVideoRegex, html)
        val owner = firstGroup(ownerAltRegex, html) ?: firstGroup(ownerProfileRegex, html)

        val items = mutableListOf<ParsedMediaItem>()
        val preview = image?.let(::unescape)

        if (!video.isNullOrBlank()) {
            items += ParsedMediaItem(
                url = unescape(video),
                kind = ParsedMediaKind.VIDEO,
                previewUrl = preview
            )
        } else if (!image.isNullOrBlank()) {
            items += ParsedMediaItem(
                url = unescape(image),
                kind = ParsedMediaKind.IMAGE
            )
        }

        if (!ogVideo.isNullOrBlank() && ogVideo != video) {
            val url = unescape(ogVideo)
            if (items.none { it.url == url }) {
                items += ParsedMediaItem(url, ParsedMediaKind.VIDEO, previewUrl = preview)
            }
        }

        return ParsedMedia(media = items, ownerHandle = owner)
    }

    fun parseJsPayload(payload: String?): JsExtraction? {
        if (payload.isNullOrBlank() || payload == "null" || payload == "undefined") return null
        return runCatching { json.decodeFromString<JsExtraction>(payload) }.getOrNull()
    }

    fun toParsedMedia(extraction: JsExtraction): ParsedMedia {
        val items = extraction.media.mapNotNull { item ->
            val url = normalizeUrl(item.url) ?: return@mapNotNull null
            val kind = if (item.type.equals("video", true) || isVideoUrl(url)) {
                ParsedMediaKind.VIDEO
            } else {
                ParsedMediaKind.IMAGE
            }
            ParsedMediaItem(url, kind, item.width, item.height)
        }
        return ParsedMedia(media = dedupe(items), ownerHandle = extraction.owner)
    }

    /** Unescapes a URL and rejects blobs, data URLs, avatars and tiny profile images. */
    fun normalizeUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val url = unescape(raw).trim()
        if (url.startsWith("blob:") || url.startsWith("data:")) return null
        if (!url.startsWith("http")) return null
        if (isAvatarUrl(url)) return null
        return url
    }

    fun isVideoUrl(url: String): Boolean = url.contains(".mp4", ignoreCase = true)

    fun isImageUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains(".jpg") ||
            lower.contains(".jpeg") ||
            lower.contains(".webp") ||
            lower.contains(".png")
    }

    fun isAvatarUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("s150x150") ||
            lower.contains("s100x100") ||
            lower.contains("s320x320") ||
            lower.contains("profile_pic") ||
            lower.contains("/t51.2885-19/")
    }

    fun dedupe(items: List<ParsedMediaItem>): List<ParsedMediaItem> {
        val seen = HashSet<String>()
        val out = ArrayList<ParsedMediaItem>(items.size)
        for (item in items) {
            val key = item.url.substringBefore('?')
            if (seen.add(key)) out += item
        }
        return out
    }

    /**
     * Extracts user PK from a story/profile page HTML.
     * Mirrors FastDL's extractIdFromTray logic: finds JSON blocks with username and extracts id/pk.
     */
    fun extractUserIdFromStoryPage(html: String, username: String): String? {
        if (html.isBlank() || username.isBlank()) return null

        val blocks = JsonExtractor.extractJsonBlocks(html, JsonExtractor.JsonBlock.Object, "\"id\":", "\"pk\":", "\"username\":")
        for (block in blocks) {
            try {
                // Quick check: does this block contain our username?
                if (!block.contains(username)) continue

                // Extract id or pk
                val idRegex = Regex("\"(?:id|pk)\"\\s*:\\s*\"?(\\d+)\"?")
                val match = idRegex.find(block)
                if (match != null) {
                    val value = match.groupValues[1]
                    if (value.isNotBlank()) return value
                }
            } catch (e: Exception) {
                // Ignore malformed JSON blocks
            }
        }
        return null
    }

    private fun firstGroup(regex: Regex, input: String): String? =
        regex.find(input)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
}

/**
 * Extracts JSON objects from HTML, mirroring FastDL's JsonExtractor.
 * Used to find user PK/id in story/page HTML by scanning for JSON blocks.
 */
object JsonExtractor {

    /** Represents a JSON block type to extract. */
    enum class JsonBlock {
        Object, // { ... }
        Array   // [ ... ]
    }

    /**
     * Extracts top-level JSON blocks (objects or arrays) from a string.
     * Looks for starting markers and balances braces/brackets.
     *
     * @param input The HTML/JS source to search.
     * @param blockType Whether to extract objects ({...}) or arrays ([...]).
     * @param startingMarkers Strings that indicate the start of a relevant block (e.g., "\"id\":", "\"pk\":", "\"username\":").
     * @return Iterable of JSON block strings (including outer braces/brackets).
     */
    fun extractJsonBlocks(
        input: String,
        blockType: JsonBlock,
        vararg startingMarkers: String
    ): Iterable<String> {
        val results = LinkedHashSet<String>()
        val openChar = if (blockType == JsonBlock.Object) '{' else '['
        val closeChar = if (blockType == JsonBlock.Object) '}' else ']'

        // Find all occurrences of starting markers
        val searchStrings = if (startingMarkers.isEmpty()) listOf("\"$openChar") else startingMarkers.toList()

        for (marker in searchStrings) {
            var searchFrom = 0
            while (true) {
                val markerIdx = input.indexOf(marker, searchFrom)
                if (markerIdx == -1) break

                // Find the opening brace/bracket before or at the marker
                var openIdx = -1
                for (i in markerIdx downTo 0) {
                    if (input[i] == openChar) {
                        openIdx = i
                        break
                    }
                    // Don't cross line boundaries too far back
                    if (markerIdx - i > 2000) break
                }
                if (openIdx == -1) {
                    searchFrom = markerIdx + marker.length
                    continue
                }

                // Balance braces/brackets to find the matching close
                var depth = 0
                var inString = false
                var escapeNext = false
                var closeIdx = -1
                for (i in openIdx until input.length) {
                    val c = input[i]
                    if (escapeNext) {
                        escapeNext = false
                        continue
                    }
                    if (c == '\\') {
                        escapeNext = true
                        continue
                    }
                    if (c == '"' && !escapeNext) {
                        inString = !inString
                        continue
                    }
                    if (inString) continue

                    if (c == openChar) depth++
                    else if (c == closeChar) {
                        depth--
                        if (depth == 0) {
                            closeIdx = i
                            break
                        }
                    }
                }

                if (closeIdx != -1) {
                    val block = input.substring(openIdx, closeIdx + 1)
                    // Verify it contains at least one of our markers
                    if (startingMarkers.isEmpty() || startingMarkers.any { block.contains(it) }) {
                        results.add(block)
                    }
                }
                searchFrom = markerIdx + marker.length
            }
        }

        return results
    }
}


