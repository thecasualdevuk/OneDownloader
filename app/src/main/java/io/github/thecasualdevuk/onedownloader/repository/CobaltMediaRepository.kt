package io.github.thecasualdevuk.onedownloader.repository

import android.util.Log
import io.github.thecasualdevuk.onedownloader.model.FetchResult
import io.github.thecasualdevuk.onedownloader.model.Platform
import io.github.thecasualdevuk.onedownloader.model.PlatformDetector
import io.github.thecasualdevuk.onedownloader.network.CobaltClient
import io.github.thecasualdevuk.onedownloader.network.CobaltResultMapper
import io.github.thecasualdevuk.onedownloader.network.OwnerResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * One implementation for every platform that is fetched through the public
 * cobalt downloader only (Snapchat, Facebook, Reddit, Pinterest, ...).
 *
 * No account or WebView is involved; only public links can be resolved. The
 * per-platform wording lives in [CobaltPlatformProfile], so a new site needs a
 * profile entry rather than another copy of this class.
 */
class CobaltMediaRepository(
    private val platform: Platform,
    private val profile: CobaltPlatformProfile,
    private val cobaltClient: CobaltClient,
    private val ownerResolver: OwnerResolver,
    private val settingsRepository: SettingsRepository
) : MediaSource {

    private val tag = "${platform.folder}Repo"

    override suspend fun fetch(url: String): FetchResult = withContext(Dispatchers.IO) {
        debugLog("Fetch requested for URL: $url")

        if (PlatformDetector.detect(url) != platform) {
            debugLog("Rejected: not a ${platform.label} URL")
            return@withContext FetchResult.Error(profile.invalidUrlMessage)
        }

        profile.extraValidation?.invoke(url)?.let { message ->
            debugLog("Rejected: $message")
            return@withContext FetchResult.Error(message)
        }

        try {
            // The owner lookup runs next to the cobalt request: oEmbed is a tiny
            // JSON GET, so it never becomes the slow part of a fetch.
            val (cobaltItems, owner) = coroutineScope {
                val ownerAsync = async { ownerResolver.resolve(url, platform) }
                val fetched = cobaltClient.fetch(url)
                fetched to ownerAsync.await()
            }
            val items = CobaltResultMapper.toMediaItems(cobaltItems, url, platform, owner)
            if (items.isNotEmpty()) {
                debugLog("Fetch succeeded: ${items.size} item(s), owner=${owner.name}")
                return@withContext FetchResult.Success(
                    items = items,
                    ownerHandle = owner.name,
                    ownerIsAccount = owner.isAccount
                )
            }
            debugLog("Fetch succeeded but no media items found")
            return@withContext FetchResult.Error(profile.emptyMessage)
        } catch (ce: CancellationException) {
            debugLog("Fetch cancelled")
            throw ce
        } catch (e: Exception) {
            val msg = CobaltErrorMapper.message(platform.label, profile, e)
            debugLog("Fetch failed: $msg")
            return@withContext FetchResult.Error(msg)
        }
    }

    private fun debugLog(message: String) {
        if (settingsRepository.isSaveDebugLogsEnabled()) Log.d(tag, message)
    }
}
