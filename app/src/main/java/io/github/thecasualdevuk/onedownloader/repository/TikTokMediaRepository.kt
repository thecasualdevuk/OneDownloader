package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.model.FetchResult
import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.network.SnapTikClient
import io.github.thecasualdevuk.onedownloader.network.TikTokApiClient
import io.github.thecasualdevuk.onedownloader.network.TikTokFallbackClient
import io.github.thecasualdevuk.onedownloader.network.TikTokFallbackException
import io.github.thecasualdevuk.onedownloader.network.TikTokLinkResolver
import io.github.thecasualdevuk.onedownloader.network.TikTokResultParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * TikTok fetching.
 *
 * Tier 1 (primary): https://snaptik.app driven in a WebView. Handles public
 * videos, photo posts and photo slideshows without any TikTok account.
 *
 * Tier 2 (optional): a public, account-free downloader service, used only when
 * the user enables "Use public fallback" in Settings and the primary flow
 * fails. No TikTok cookies or session are ever sent, so there is no
 * account-lockout risk.
 *
 * Private content is not supported by either tier; it is gated server-side by
 * TikTok and cannot be fetched without the owner's/follower's session.
 */
class TikTokMediaRepository(
    private val tikTokApiClient: TikTokApiClient,
    private val snapTikClient: SnapTikClient,
    private val fallbackClient: TikTokFallbackClient,
    private val linkResolver: TikTokLinkResolver,
    private val settingsRepository: SettingsRepository
) {

    suspend fun fetchTikTokMedia(url: String): FetchResult = withContext(Dispatchers.IO) {
        if (!tikTokApiClient.isTikTokUrl(url)) {
            return@withContext FetchResult.Error(
                "That doesn't look like a TikTok link. Paste a video, photo post, or share URL."
            )
        }

        // Share links (vt.tiktok.com, vm.tiktok.com, /t/...) are not post URLs;
        // resolve them to the canonical link first, or the tiers below fail.
        val resolvedUrl = linkResolver.resolve(url)

        var primaryError: Exception? = null
        try {
            val items = snapTikClient.fetch(resolvedUrl)
            if (items.isNotEmpty()) {
                return@withContext success(items)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            primaryError = e
        }

        if (settingsRepository.isTikTokPublicFallbackEnabled()) {
            try {
                val fallback = fallbackClient.fetch(resolvedUrl)
                val items = TikTokResultParser.toMediaItems(
                    items = fallback.items,
                    sourceUrl = fallback.sourceUrl,
                    author = fallback.author
                )
                if (items.isNotEmpty()) {
                    return@withContext success(items)
                }
                return@withContext FetchResult.Error(
                    errorMessage(primaryError, TikTokFallbackException("no media"))
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                return@withContext FetchResult.Error(errorMessage(primaryError, e))
            }
        }

        FetchResult.Error(errorMessage(primaryError, null))
    }

    private fun success(items: List<MediaItem>): FetchResult =
        FetchResult.Success(items, items.first().ownerHandle.ifBlank { "tiktok" })

    private fun errorMessage(primary: Exception?, fallback: Exception?): String {
        val fallbackDetail = fallback?.message.orEmpty().trim()
        if (fallbackDetail.contains("limit", ignoreCase = true) ||
            fallbackDetail.contains("busy", ignoreCase = true)
        ) {
            return "The public fallback is busy right now. Try again in a moment."
        }

        val detail = (primary?.message ?: fallbackDetail).orEmpty().trim()
        return when {
            detail.contains("not found", ignoreCase = true) ||
                detail.contains("unavailable", ignoreCase = true) ->
                "TikTok could not find this post. It may have been deleted, private, or the link is wrong."
            detail.contains("private", ignoreCase = true) ||
                detail.contains("login", ignoreCase = true) ->
                "This TikTok post is not publicly available."
            detail.contains("too long", ignoreCase = true) ||
                detail.contains("timed out", ignoreCase = true) ->
                "The TikTok lookup took too long. Try again in a moment."
            detail.contains("verification", ignoreCase = true) ->
                "TikTok could not verify the request. Try again in a moment."
            detail.contains("connection", ignoreCase = true) ||
                detail.contains("network", ignoreCase = true) ->
                "Couldn't reach the download service. Check your internet connection and try again."
            detail.isNotBlank() && detail.length <= 160 -> detail
            else -> "Couldn't read this TikTok link. It may be private, deleted, " +
                "or the service is busy. Try again in a moment."
        }
    }
}
