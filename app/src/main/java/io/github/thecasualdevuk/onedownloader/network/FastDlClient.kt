package io.github.thecasualdevuk.onedownloader.network

import android.content.Context
import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.repository.SettingsRepository
import kotlinx.coroutines.CancellationException

class FastDlException(message: String) : Exception(message)

/**
 * Fetches Instagram media by driving https://fastdl.app in a WebView.
 * No Instagram API is used for the public flow.
 */
class FastDlClient(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {

    suspend fun fetch(url: String): List<MediaItem> {
        val outcome = FastDlWebBridge.fetch(
            context = context,
            url = url,
            showWebView = settingsRepository.isDebugWebViewEnabled(),
            logEnabled = settingsRepository.isSaveDebugLogsEnabled(),
            blockAdsAndTrackers = settingsRepository.isBlockAdsAndTrackersEnabled()
        )
        return when (outcome) {
            is FastDlOutcome.Success -> {
                val items = FastDlResultParser.toMediaItems(
                    items = outcome.items,
                    sourceUrl = outcome.sourceUrl,
                    author = outcome.author
                )
                if (items.isEmpty()) {
                    throw FastDlException("fastdl.app returned no downloadable media.")
                }
                items
            }
            is FastDlOutcome.Error -> throw FastDlException(outcome.message)
            FastDlOutcome.Cancelled -> throw CancellationException("fastdl fetch cancelled")
        }
    }

    suspend fun fetchProfilePhoto(url: String): List<MediaItem> {
        val outcome = FastDlWebBridge.fetchProfilePhoto(
            context = context,
            url = url,
            showWebView = settingsRepository.isDebugWebViewEnabled(),
            logEnabled = settingsRepository.isSaveDebugLogsEnabled(),
            blockAdsAndTrackers = settingsRepository.isBlockAdsAndTrackersEnabled()
        )
        return when (outcome) {
            is FastDlOutcome.Success -> {
                val items = FastDlResultParser.toMediaItems(
                    items = outcome.items,
                    sourceUrl = outcome.sourceUrl,
                    author = outcome.author
                )
                if (items.isEmpty()) {
                    throw FastDlException("fastdl.app returned no profile photo.")
                }
                items
            }
            is FastDlOutcome.Error -> throw FastDlException(outcome.message)
            FastDlOutcome.Cancelled -> throw CancellationException("fastdl profile fetch cancelled")
        }
    }

    suspend fun fetchStories(url: String): List<MediaItem> {
        val outcome = FastDlWebBridge.fetchStories(
            context = context,
            url = url,
            showWebView = settingsRepository.isDebugWebViewEnabled(),
            logEnabled = settingsRepository.isSaveDebugLogsEnabled(),
            blockAdsAndTrackers = settingsRepository.isBlockAdsAndTrackersEnabled()
        )
        return when (outcome) {
            is FastDlOutcome.Success -> {
                val items = FastDlResultParser.toMediaItems(
                    items = outcome.items,
                    sourceUrl = outcome.sourceUrl,
                    author = outcome.author
                )
                if (items.isEmpty()) {
                    throw FastDlException("fastdl.app returned no stories.")
                }
                items
            }
            is FastDlOutcome.Error -> throw FastDlException(outcome.message)
            FastDlOutcome.Cancelled -> throw CancellationException("fastdl stories fetch cancelled")
        }
    }
}
