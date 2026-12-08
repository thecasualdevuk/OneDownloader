package io.github.thecasualdevuk.onedownloader.download

import kotlinx.serialization.Serializable

/** One selected media item, flattened for the download service. */
@Serializable
data class DownloadEntry(
    val id: String,
    /** Direct Instagram CDN URL (for metadata/preview). */
    val url: String,
    /** Signed fastdl.app URL (media.fastdl.app) for actual download.
     * Bypasses CORS, rate limits, and CDN URL expiration. */
    val proxyUrl: String? = null,
    /** 1-based position in the download batch, used for the -NN filename suffix. */
    val index: Int,
    val extension: String,
    /** Audio tunnel for cobalt local-processing merge results; muxed after download. */
    val audioUrl: String? = null
)

/** Everything the foreground service needs to run one sequential batch. */
@Serializable
data class DownloadPayload(
    val treeUri: String,
    val handle: String,
    val platform: String = "Instagram",
    /** Captured once per batch so every item shares the same timestamp. */
    val timestampMs: Long,
    /** When false the batch runs without a foreground service or any notifications. */
    val showNotifications: Boolean = true,
    /** CDN referer required by the source platform. */
    val referer: String = "https://www.instagram.com/",
    val items: List<DownloadEntry>
)
