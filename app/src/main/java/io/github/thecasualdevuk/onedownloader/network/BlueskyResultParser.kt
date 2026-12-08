package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.model.MediaType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Parses the hydrated post from `app.bsky.feed.getPosts` and maps it to the app's
 * [MediaItem] model.
 *
 * Supported embeds:
 *  - `app.bsky.embed.images#view` – up to four photos (or the newer gallery format),
 *  - `app.bsky.embed.video#view` – a single video (original MP4 via the blob CID),
 *  - `app.bsky.embed.recordWithMedia#view` – a quote post that also carries media,
 *  - `app.bsky.embed.record#view` – a quote without media of its own; the quoted
 *    post's media is used when present.
 *
 * Link cards (`external#view`) carry no downloadable media and are ignored.
 */
object BlueskyResultParser {

    private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "webm", "mkv")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "gif", "avif")

    fun parsePost(
        body: String,
        requestedDid: String,
        json: Json = createJson()
    ): BlueskyPost {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            throw BlueskyException("Unexpected response from Bluesky.")
        }

        val posts = root["posts"]?.jsonArray
        val post = posts?.firstOrNull()?.let { element ->
            runCatching { element.jsonObject }.getOrNull()
        } ?: throw BlueskyException(
            "Bluesky couldn't find this post. It may have been deleted, or the link is wrong."
        )

        val author = post["author"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val did = author?.get("did")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: requestedDid
        val handle = author?.get("handle")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: did
        val uri = post["uri"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val createdAt = post["record"]?.let { runCatching { it.jsonObject }.getOrNull() }
            ?.get("createdAt")?.jsonPrimitive?.contentOrNull

        val viewEmbed = post["embed"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val recordEmbed = post["record"]?.let { runCatching { it.jsonObject }.getOrNull() }
            ?.get("embed")?.let { runCatching { it.jsonObject }.getOrNull() }

        val media = mutableListOf<BlueskyMedia>()
        collectEmbed(viewEmbed, recordEmbed, media, depth = 0)

        return BlueskyPost(
            handle = handle,
            did = did,
            postId = uri.substringAfterLast('/').ifBlank { "" },
            createdAt = createdAt,
            media = media
        )
    }

    /** Turns a parsed post into download-ready media items. */
    fun toMediaItems(
        post: BlueskyPost,
        pdsBaseUrl: String,
        sourceUrl: String
    ): List<MediaItem> {
        if (post.media.isEmpty()) return emptyList()

        val base = pdsBaseUrl.trimEnd('/')
        val postId = post.postId.ifBlank { postIdOf(sourceUrl) ?: "bluesky" }
        val fallbackHandle = post.handle.takeIf { it.isNotBlank() } ?: "bluesky"
        val timestamp = parseIsoTimestamp(post.createdAt)
        val isCarousel = post.media.count { !it.isVideo } > 1

        return post.media.mapIndexedNotNull { index, media ->
            val blobUrl = media.cid?.takeIf { it.isNotBlank() }?.let { cid ->
                "$base/xrpc/com.atproto.sync.getBlob" +
                    "?did=${enc(post.did)}&cid=${enc(cid)}"
            }

            // The downloader only supports jpg/png/webp/heic, so GIF/AVIF (and media
            // with an unknown type) are requested as a CDN JPEG instead of a
            // mislabelled blob.
            val useBlob = blobUrl != null &&
                (media.isVideo || isSupportedImageMime(media.mimeType))

            val downloadUrl = when {
                media.isVideo -> blobUrl
                useBlob -> blobUrl
                else -> media.downloadUrl?.let(::normalizeCdnImageUrl)
            }

            if (downloadUrl.isNullOrBlank()) return@mapIndexedNotNull null

            val extension = when {
                media.isVideo -> "mp4"
                useBlob -> extensionOf(media.mimeType, downloadUrl)
                else -> "jpg"
            }

            val previewUrl = when {
                media.previewUrl.isNotBlank() -> media.previewUrl
                media.isVideo -> ""
                else -> media.downloadUrl.orEmpty()
            }

            MediaItem(
                id = "${postId}_$index",
                type = when {
                    media.isVideo -> MediaType.VIDEO
                    isCarousel -> MediaType.CAROUSEL
                    else -> MediaType.IMAGE
                },
                previewUrl = previewUrl,
                downloadUrl = downloadUrl,
                proxyUrl = null,
                width = media.width,
                height = media.height,
                // Only the original blob's size is exact; the CDN JPEG fallback
                // is a different, re-encoded file.
                sizeBytes = if (useBlob) media.sizeBytes else null,
                ownerHandle = media.author?.takeIf { it.isNotBlank() } ?: fallbackHandle,
                timestamp = timestamp,
                index = index,
                extension = extension
            )
        }
    }

    // ------------------------------------------------------------------ embeds

    private fun collectEmbed(
        view: JsonObject?,
        record: JsonObject?,
        out: MutableList<BlueskyMedia>,
        depth: Int
    ) {
        if (view == null || depth > 3) return
        val type = view["\$type"]?.jsonPrimitive?.contentOrNull.orEmpty()

        when (type) {
            "app.bsky.embed.images#view" -> collectImages(view, record, out)
            "app.bsky.embed.video#view" -> collectVideo(view, record, out)
            "app.bsky.embed.recordWithMedia#view" -> {
                val mediaView = view["media"]?.let { runCatching { it.jsonObject }.getOrNull() }
                val mediaRecord = record?.get("media")?.let {
                    runCatching { it.jsonObject }.getOrNull()
                }
                collectEmbed(mediaView, mediaRecord, out, depth + 1)
            }
            "app.bsky.embed.record#view" -> {
                // Quoted post: take its media when the quoting post has none of its own.
                val quoted = view["record"]?.let { runCatching { it.jsonObject }.getOrNull() }
                    ?: return
                val quotedAuthor = quoted["author"]?.let { runCatching { it.jsonObject }.getOrNull() }
                    ?.get("handle")?.jsonPrimitive?.contentOrNull
                val before = out.size
                quoted["embeds"]?.let { runCatching { it.jsonArray }.getOrNull() }
                    ?.forEach { element ->
                        val child = runCatching { element.jsonObject }.getOrNull() ?: return@forEach
                        collectEmbed(child, null, out, depth + 1)
                    }
                if (quotedAuthor != null && out.size > before) {
                    for (i in before until out.size) {
                        out[i] = out[i].copy(author = quotedAuthor)
                    }
                }
            }
            else -> Unit
        }
    }

    private fun collectImages(
        view: JsonObject,
        record: JsonObject?,
        out: MutableList<BlueskyMedia>
    ) {
        val viewImages = view["images"]?.let { runCatching { it.jsonArray }.getOrNull() }
            ?: return
        val recordImages = record?.get("images")?.let { runCatching { it.jsonArray }.getOrNull() }

        viewImages.forEachIndexed { index, element ->
            val image = runCatching { element.jsonObject }.getOrNull() ?: return@forEachIndexed
            val fullsize = image["fullsize"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
            val thumb = image["thumb"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
            if (fullsize == null && thumb == null) return@forEachIndexed

            val blob = recordImages?.getOrNull(index)
                ?.let { runCatching { it.jsonObject }.getOrNull() }
                ?.get("image")?.let { runCatching { it.jsonObject }.getOrNull() }
            val cid = blob?.get("ref")?.let { runCatching { it.jsonObject }.getOrNull() }
                ?.get("\$link")?.jsonPrimitive?.contentOrNull
            val mimeType = blob?.get("mimeType")?.jsonPrimitive?.contentOrNull
            val sizeBytes = blob?.get("size")?.jsonPrimitive?.contentOrNull?.toLongOrNull()

            val aspect = image["aspectRatio"]?.let { runCatching { it.jsonObject }.getOrNull() }

            out += BlueskyMedia(
                cid = cid,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                previewUrl = thumb ?: fullsize.orEmpty(),
                downloadUrl = fullsize,
                isVideo = false,
                width = aspect?.get("width")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                height = aspect?.get("height")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            )
        }
    }

    private fun collectVideo(
        view: JsonObject,
        record: JsonObject?,
        out: MutableList<BlueskyMedia>
    ) {
        val cid = view["cid"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return
        val thumbnail = view["thumbnail"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val aspect = view["aspectRatio"]?.let { runCatching { it.jsonObject }.getOrNull() }
        // The record carries the original upload's size; the view never does.
        val sizeBytes = record?.get("video")?.let { runCatching { it.jsonObject }.getOrNull() }
            ?.get("size")?.jsonPrimitive?.contentOrNull?.toLongOrNull()

        out += BlueskyMedia(
            cid = cid,
            mimeType = "video/mp4",
            sizeBytes = sizeBytes,
            previewUrl = thumbnail,
            // Prefer the original MP4 via getBlob; the HLS playlist is not downloadable here.
            downloadUrl = null,
            isVideo = true,
            width = aspect?.get("width")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
            height = aspect?.get("height")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
        )
    }

    // ------------------------------------------------------------------ helpers

    private fun extensionOf(mimeType: String?, url: String): String {
        when (mimeType?.lowercase(Locale.ROOT)) {
            "image/jpeg", "image/jpg" -> return "jpg"
            "image/png" -> return "png"
            "image/webp" -> return "webp"
            "image/gif" -> return "gif"
            "image/heic", "image/heif" -> return "heic"
            "image/avif" -> return "avif"
        }
        extensionFromName(url.substringBefore('?'))?.let { return it }
        return "jpg"
    }

    private fun isSupportedImageMime(mimeType: String?): Boolean =
        mimeType?.lowercase(Locale.ROOT) in setOf(
            "image/jpeg", "image/jpg", "image/png", "image/webp", "image/heic", "image/heif"
        )

    private fun extensionFromName(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val candidate = value
            .substringBefore('#')
            .substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
        if (candidate.isBlank() || candidate.length > 5) return null
        return candidate.takeIf { it in VIDEO_EXTENSIONS || it in IMAGE_EXTENSIONS }
    }

    /**
     * `cdn.bsky.app` serves the bare `fullsize` URL as WebP. When the original
     * blob is unavailable, request the JPEG variant so the file extension and
     * bytes agree.
     */
    private fun normalizeCdnImageUrl(url: String): String {
        val isBskyCdn = url.contains("cdn.bsky.app/img/", ignoreCase = true)
        if (!isBskyCdn || url.contains('@')) return url
        return "$url@jpg"
    }

    private fun postIdOf(url: String): String? =
        Regex("bsky\\.app/profile/[^/?#]+/post/([^/?#]+)", RegexOption.IGNORE_CASE)
            .find(url)
            ?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }

    private fun parseIsoTimestamp(raw: String?): Long {
        if (raw.isNullOrBlank()) return System.currentTimeMillis()
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                format.parse(raw)?.let { return it.time }
            } catch (_: Exception) {
                // try the next pattern
            }
        }
        return System.currentTimeMillis()
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
