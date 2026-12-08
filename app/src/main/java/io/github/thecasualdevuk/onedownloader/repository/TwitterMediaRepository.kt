package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.model.FetchResult
import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.model.MediaType
import io.github.thecasualdevuk.onedownloader.model.Platform
import io.github.thecasualdevuk.onedownloader.model.DownloadMode
import io.github.thecasualdevuk.onedownloader.network.CobaltClient
import io.github.thecasualdevuk.onedownloader.network.CobaltMedia
import io.github.thecasualdevuk.onedownloader.network.CobaltResultMapper
import io.github.thecasualdevuk.onedownloader.network.TweetFetchResult
import io.github.thecasualdevuk.onedownloader.network.TwitterApiClient
import io.github.thecasualdevuk.onedownloader.network.TwitterCookieManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Twitter/X fetching with the user-selected [DownloadMode] (shared with Instagram).
 *
 * - [DownloadMode.NON_LOGIN]: public syndication, then the cobalt proxy.
 *   No account or cookies are ever used.
 * - [DownloadMode.USE_LOGIN]: the saved session (GraphQL) only.
 * - [DownloadMode.NON_LOGIN_WITH_FALLBACK]: public sources first, then the
 *   saved session if it exists.
 *
 * [forceLogin] overrides the setting for the explicit "Try with my account" retry.
 */
class TwitterMediaRepository(
    private val twitterApiClient: TwitterApiClient,
    private val twitterCookieManager: TwitterCookieManager,
    private val cobaltClient: CobaltClient,
    private val settingsRepository: SettingsRepository
) {

    suspend fun fetchTwitterMedia(
        url: String,
        forceLogin: Boolean = false
    ): FetchResult = withContext(Dispatchers.IO) {
        val tweetId = twitterApiClient.extractTweetId(url)
            ?: return@withContext FetchResult.Error("Could not read the tweet ID from that link.")

        val mode = if (forceLogin) {
            DownloadMode.USE_LOGIN
        } else {
            settingsRepository.getDownloadMode()
        }
        val cookies = twitterCookieManager.getCookies()
        val hasSession = cookies.isNotBlank()
        val attempts = mutableListOf<String>()

        // ---- Public, account-free sources -------------------------------------
        if (mode != DownloadMode.USE_LOGIN) {
            val syndication = try {
                twitterApiClient.fetchPublic(tweetId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                attempts += e.message ?: "syndication failed"
                null
            }

            if (syndication != null) {
                if (syndication.media.isNotEmpty()) {
                    return@withContext successFromTweet(syndication, tweetId)
                }
                attempts += "no media found"
            }

            val cobalt = try {
                cobaltClient.fetch(url)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                attempts += e.message ?: "cobalt failed"
                null
            }

            if (cobalt != null) {
                if (cobalt.isNotEmpty()) {
                    return@withContext successFromCobalt(cobalt, url)
                }
                attempts += "no media found"
            }
        }

        // ---- Session-backed source -------------------------------------------
        val loginWanted = forceLogin ||
            mode == DownloadMode.USE_LOGIN ||
            (mode == DownloadMode.NON_LOGIN_WITH_FALLBACK && hasSession)

        if (loginWanted) {
            if (!hasSession) {
                return@withContext FetchResult.Error(
                    "Twitter/X login is required for this mode. Sign in from Settings, " +
                        "or switch to Non-login."
                )
            }

            val login = try {
                twitterApiClient.fetchLoggedIn(tweetId, cookies)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                attempts += e.message ?: "login fetch failed"
                null
            }

            if (login != null) {
                if (login.media.isNotEmpty()) {
                    return@withContext successFromTweet(login, tweetId)
                }
                attempts += "no media found"
            }
        }

        FetchResult.Error(errorMessage(mode, hasSession, attempts))
    }

    private fun successFromTweet(tweet: TweetFetchResult, tweetId: String): FetchResult {
        val ownerHandle = tweet.username.takeIf { it.isNotBlank() } ?: "unknown"
        val timestamp = System.currentTimeMillis()

        val mediaItems = tweet.media.mapIndexed { index, media ->
            val isVideo = media.type != "photo"
            MediaItem(
                id = media.id.ifBlank { "${tweetId}_$index" },
                type = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
                previewUrl = media.previewUrl,
                downloadUrl = media.downloadUrl,
                width = media.width,
                height = media.height,
                ownerHandle = ownerHandle,
                timestamp = timestamp,
                index = index + 1,
                extension = if (isVideo) "mp4" else "jpg"
            )
        }

        return FetchResult.Success(mediaItems, ownerHandle)
    }

    private fun successFromCobalt(items: List<CobaltMedia>, url: String): FetchResult {
        val media = CobaltResultMapper.toMediaItems(items, url, Platform.TWITTER_X)
        if (media.isEmpty()) {
            return FetchResult.Error("No media found in this tweet.")
        }
        return FetchResult.Success(media, media.first().ownerHandle.ifBlank { "twitter" })
    }

    private fun errorMessage(
        mode: DownloadMode,
        hasSession: Boolean,
        attempts: List<String>
    ): String {
        if (attempts.isNotEmpty() && attempts.all { it == "no media found" }) {
            return "No media found in this tweet."
        }

        if (mode == DownloadMode.USE_LOGIN && !hasSession) {
            return "Twitter/X login is required for this mode. Sign in from Settings, " +
                "or switch to Non-login."
        }

        val detail = attempts.lastOrNull { it != "no media found" }.orEmpty()

        if (mode == DownloadMode.NON_LOGIN_WITH_FALLBACK && !hasSession) {
            return "Public sources couldn't fetch this post. Sign in from Settings to try " +
                "with your account."
        }

        return when {
            detail.contains("private", ignoreCase = true) ||
                detail.contains("unavailable", ignoreCase = true) ||
                detail.contains("login", ignoreCase = true) ->
                "This post is private or unavailable. Public posts download without an account."
            detail.isNotBlank() -> detail
            else -> "Couldn't fetch this post. It may be private, age-restricted, or the link is wrong."
        }
    }
}
