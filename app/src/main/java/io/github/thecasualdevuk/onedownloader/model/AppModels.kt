package io.github.thecasualdevuk.onedownloader.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable

enum class MediaType {
    IMAGE, VIDEO, CAROUSEL, STORY, REEL
}

enum class DownloadStatus {
    PENDING, DOWNLOADING, COMPLETED, FAILED, PAUSED
}

enum class FetchState {
    IDLE, LOADING, SUCCESS, ERROR
}

@Serializable
data class MediaItem(
    val id: String,
    val type: MediaType,
    /** Direct Instagram CDN URL (for preview/display in WebView). */
    val previewUrl: String,
    /** Direct Instagram CDN URL (fallback if proxy fetch fails). */
    val downloadUrl: String,
    /** Signed fastdl.app URL (media.fastdl.app) for actual download.
     * Bypasses CORS, rate limits, and CDN URL expiration. */
    val proxyUrl: String? = null,
    val width: Int,
    val height: Int,
    val ownerHandle: String,
    val timestamp: Long,
    val index: Int,
    val extension: String = "",
    /** Second stream (audio) for cobalt local-processing merge results. */
    val audioUrl: String? = null,
    /** Exact file size in bytes when the source provides it; null when unknown. */
    val sizeBytes: Long? = null,
    val isSelected: Boolean = true,
    var downloadStatus: DownloadStatus = DownloadStatus.PENDING,
    var downloadProgress: Float = 0f,
    var localPath: String? = null,
    var errorMessage: String? = null
) {
    fun copyWithSelection(selected: Boolean): MediaItem = copy(isSelected = selected)
    fun copyWithStatus(status: DownloadStatus): MediaItem = copy(downloadStatus = status)
    fun copyWithProgress(progress: Float): MediaItem = copy(downloadProgress = progress)
    fun copyWithLocalPath(path: String): MediaItem = copy(localPath = path, downloadStatus = DownloadStatus.COMPLETED)
    fun copyWithError(error: String): MediaItem = copy(errorMessage = error, downloadStatus = DownloadStatus.FAILED)

    /** Returns the best URL for downloading: proxy URL if available, else direct URL. */
    val effectiveDownloadUrl: String
        get() = proxyUrl ?: downloadUrl
}

enum class ThemeMode {
    SYSTEM, LIGHT, DARK, AMOLED
}

/**
 * How account-capable downloads are fetched. Shared by Instagram and Twitter/X,
 * so the user picks one strategy for both.
 *
 * - [NON_LOGIN]: public sources only. A saved account is never used.
 * - [USE_LOGIN]: the saved session only.
 * - [NON_LOGIN_WITH_FALLBACK]: public sources first, then the saved session if they fail.
 */
enum class DownloadMode {
    NON_LOGIN,
    USE_LOGIN,
    NON_LOGIN_WITH_FALLBACK;

    companion object {
        fun fromPref(value: String?): DownloadMode =
            values().firstOrNull { it.name == value } ?: NON_LOGIN
    }
}

@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val downloadDirectory: String = "Download/OneDownloader",
    val downloadTreeUri: String = "",
    val showNotifications: Boolean = true,
    val showDebugWebView: Boolean = false,
    val saveDebugLogs: Boolean = false,
    /** When true, TikTok falls back to a public (account-free) downloader if snaptik.app fails. */
    val tiktokUsePublicFallback: Boolean = false,
    /** Shared fetch strategy for Instagram and Twitter/X. */
    val downloadMode: DownloadMode = DownloadMode.NON_LOGIN,
    /** When true, tapping the paste button also starts the fetch. Off by default. */
    val pasteAndFetch: Boolean = false,
    /** When true, exact sizes appear on media cards and in the selection header. */
    val showFileSizes: Boolean = true,
    /** When true, the public downloader WebViews block ad and tracker hosts. */
    val blockAdsAndTrackers: Boolean = false,
    /** Optional self-hosted cobalt API base URL; blank uses the public instances. */
    val cobaltInstanceUrl: String = ""
)

sealed class FetchResult {
    /**
     * [ownerIsAccount] is false when [ownerHandle] is a post id standing in for
     * an account (cobalt platforms whose link and oEmbed expose no author), so
     * the UI shows the platform name instead of a fake `@handle`.
     */
    data class Success(
        val items: List<MediaItem>,
        val ownerHandle: String,
        val ownerIsAccount: Boolean = true
    ) : FetchResult()
    data class Error(val message: String) : FetchResult()
    object Cancelled : FetchResult()
    /** Profile URL detected - user must choose Profile Photo or Stories */
    data class ProfileChoiceRequired(
        val profileUrl: String,
        val username: String
    ) : FetchResult()
}