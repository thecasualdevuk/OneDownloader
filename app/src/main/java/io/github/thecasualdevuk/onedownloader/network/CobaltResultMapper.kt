package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.model.MediaType
import io.github.thecasualdevuk.onedownloader.model.Platform

/**
 * Maps [CobaltMedia] entries to the app's [MediaItem] model.
 *
 * Cobalt does not return the author, so the name shown in the filename and the
 * selection header comes from [OwnerResolver]: the link's own account, an
 * oEmbed lookup, or the post id. This mapper only needs the resulting [owner]
 * name plus the post id, which it reads from the pasted link with
 * [OwnerResolver.postId].
 */
object CobaltResultMapper {

    private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "webm", "mkv")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "gif", "avif")

    fun toMediaItems(
        items: List<CobaltMedia>,
        sourceUrl: String,
        platform: Platform = Platform.TWITTER_X,
        owner: OwnerResolver.Owner? = null
    ): List<MediaItem> {
        if (items.isEmpty()) return emptyList()

        val postId = OwnerResolver.postId(sourceUrl, platform)
        // Without a resolved owner the post id stands in for the account, so the
        // name never degenerates into a duplicate of the platform name.
        val handle = owner?.name?.takeIf { it.isNotBlank() } ?: postId
        val isCarousel = items.size > 1
        val timestamp = System.currentTimeMillis()

        return items.mapIndexed { index, media ->
            val extension = extensionOf(media.fileName, media.url, media.isVideo)
            val isVideo = media.isVideo || extension in VIDEO_EXTENSIONS
            val type = when {
                isVideo -> MediaType.VIDEO
                isCarousel -> MediaType.CAROUSEL
                else -> MediaType.IMAGE
            }

            MediaItem(
                id = "${postId}_$index",
                type = type,
                previewUrl = if (isVideo) {
                    media.thumbUrl ?: thumbnailFallback(platform, postId) ?: ""
                } else {
                    media.thumbUrl ?: media.url
                },
                downloadUrl = media.url,
                proxyUrl = null,
                width = 0,
                height = 0,
                ownerHandle = handle,
                timestamp = timestamp,
                index = index,
                extension = extension,
                audioUrl = media.audioUrl
            )
        }
    }

    /** YouTube often omits the thumbnail; derive one from the video id. */
    private fun thumbnailFallback(platform: Platform, postId: String): String? =
        if (platform == Platform.YOUTUBE && postId.length == 11) {
            "https://i.ytimg.com/vi/$postId/hqdefault.jpg"
        } else {
            null
        }

    private fun extensionOf(fileName: String?, url: String, isVideo: Boolean): String {
        extensionFromName(fileName)?.let { return it }
        extensionFromName(url.substringBefore('?'))?.let { return it }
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
}
