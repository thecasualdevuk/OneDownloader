package io.github.thecasualdevuk.onedownloader.network

import android.content.Context
import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.repository.SettingsRepository
import kotlinx.coroutines.CancellationException

class SnapTikException(message: String) : Exception(message)

/**
 * Fetches TikTok media by driving https://snaptik.app in a WebView.
 * Supports videos, photo posts and photo slideshows.
 */
class SnapTikClient(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {

    suspend fun fetch(url: String): List<MediaItem> {
        val outcome = SnapTikWebBridge.fetch(
            context = context,
            url = url,
            showWebView = settingsRepository.isDebugWebViewEnabled(),
            logEnabled = settingsRepository.isSaveDebugLogsEnabled(),
            blockAdsAndTrackers = settingsRepository.isBlockAdsAndTrackersEnabled()
        )
        return when (outcome) {
            is FastDlOutcome.Success -> {
                val items = TikTokResultParser.toMediaItems(
                    items = outcome.items,
                    sourceUrl = outcome.sourceUrl,
                    author = outcome.author
                )
                if (items.isEmpty()) {
                    throw SnapTikException("snaptik.app returned no downloadable media.")
                }
                items
            }
            is FastDlOutcome.Error -> throw SnapTikException(outcome.message)
            FastDlOutcome.Cancelled -> throw CancellationException("snaptik fetch cancelled")
        }
    }
}
