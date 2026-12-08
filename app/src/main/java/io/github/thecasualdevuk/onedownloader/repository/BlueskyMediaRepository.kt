package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.model.FetchResult
import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.model.Platform
import io.github.thecasualdevuk.onedownloader.network.BlueskyApiClient
import io.github.thecasualdevuk.onedownloader.network.BlueskyException
import io.github.thecasualdevuk.onedownloader.network.BlueskyResultParser
import io.github.thecasualdevuk.onedownloader.network.CobaltClient
import io.github.thecasualdevuk.onedownloader.network.CobaltResultMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Bluesky fetching.
 *
 * Tier 1 (primary): the official public AT Protocol API. No account, token or
 * WebView is involved; public posts and record the original uploads.
 *
 * Tier 2: the public cobalt downloader, used only if the native lookup fails.
 * No Bluesky credentials are ever sent, so there is no account risk.
 *
 * Private/blocked posts are not supported by either tier: the API cannot read
 * them and cobalt only resolves public links.
 */
class BlueskyMediaRepository(
    private val blueskyApiClient: BlueskyApiClient,
    private val cobaltClient: CobaltClient
) {

    suspend fun fetchBlueskyMedia(url: String): FetchResult = withContext(Dispatchers.IO) {
        if (!blueskyApiClient.isBlueskyUrl(url)) {
            return@withContext FetchResult.Error(
                "That doesn't look like a Bluesky post link. Paste a bsky.app post URL."
            )
        }

        var primaryError: Exception? = null

        try {
            val post = blueskyApiClient.fetchPost(url)
            if (post.media.isNotEmpty()) {
                val pds = blueskyApiClient.resolvePds(post.did)
                val items = BlueskyResultParser.toMediaItems(post, pds, url)
                if (items.isNotEmpty()) {
                    return@withContext success(items)
                }
            }
            primaryError = BlueskyException("No media found in this post.")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            primaryError = e
        }

        try {
            val cobaltItems = cobaltClient.fetch(url)
            val items = CobaltResultMapper.toMediaItems(cobaltItems, url, Platform.BLUESKY)
            if (items.isNotEmpty()) {
                return@withContext success(items)
            }
            return@withContext FetchResult.Error(
                errorMessage(primaryError, BlueskyException("no media"))
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            return@withContext FetchResult.Error(errorMessage(primaryError, e))
        }
    }

    private fun success(items: List<MediaItem>): FetchResult =
        FetchResult.Success(items, items.first().ownerHandle.ifBlank { "bluesky" })

    private fun errorMessage(primary: Exception?, fallback: Exception?): String {
        val detail = (primary?.message ?: fallback?.message).orEmpty().trim()

        return when {
            detail.contains("couldn't find this post", ignoreCase = true) ||
                detail.contains("not found", ignoreCase = true) ->
                "Bluesky couldn't find this post. It may have been deleted or made private."
            detail.contains("couldn't find that bluesky account", ignoreCase = true) ->
                "Couldn't find that Bluesky account. Check the link."
            detail.contains("no media", ignoreCase = true) ->
                "No downloadable images or video were found in this post."
            detail.contains("blocked", ignoreCase = true) ||
                detail.contains("private", ignoreCase = true) ->
                "This Bluesky post isn't publicly available."
            detail.contains("busy", ignoreCase = true) ||
                detail.contains("rate", ignoreCase = true) ->
                "Bluesky is busy right now. Try again in a moment."
            detail.contains("connection", ignoreCase = true) ||
                detail.contains("network", ignoreCase = true) ||
                detail.contains("reach", ignoreCase = true) ->
                "Couldn't reach Bluesky. Check your internet connection and try again."
            detail.isNotBlank() && detail.length <= 160 -> detail
            else -> "Couldn't fetch this Bluesky post. It may be private, deleted, " +
                "or the service is busy. Try again in a moment."
        }
    }
}
