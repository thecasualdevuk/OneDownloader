package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.download.FileNameBuilder
import io.github.thecasualdevuk.onedownloader.model.DownloadMode
import io.github.thecasualdevuk.onedownloader.model.FetchResult
import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.model.MediaType
import io.github.thecasualdevuk.onedownloader.network.FastDlClient
import io.github.thecasualdevuk.onedownloader.network.InstagramApiClient
import io.github.thecasualdevuk.onedownloader.network.InstagramApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Instagram fetching driven by https://fastdl.app (PRIMARY).
 *
 * - Public posts, reels, carousels and public stories are resolved by loading
 *   fastdl.app in a WebView and reading its signed media links. No Instagram
 *   API is involved in the public flow.
 * - The direct Instagram API is the account route. [DownloadMode] decides when
 *   it runs: never (NON_LOGIN), always (USE_LOGIN), or only after the public
 *   path fails (NON_LOGIN_WITH_FALLBACK).
 */
class MediaRepository(
    private val apiClient: InstagramApiClient,
    private val fastDlClient: FastDlClient
) {

    suspend fun fetchMedia(
        url: String,
        cookies: String,
        resolvedUserId: String? = null,
        mode: DownloadMode = DownloadMode.NON_LOGIN,
        forceAccount: Boolean = false
    ): FetchResult = withContext(Dispatchers.IO) {
        val startWithAccount = startsWithAccount(mode, forceAccount)
        val allowFallback = allowsAccountFallback(mode, forceAccount)
        when {
            extractShortcode(url) != null ->
                fetchPost(url, cookies, startWithAccount, allowFallback)
            extractStoryTarget(url) != null ->
                fetchStory(url, cookies, resolvedUserId, startWithAccount, allowFallback)
            extractUsername(url) != null -> FetchResult.ProfileChoiceRequired(
                profileUrl = url,
                username = extractUsername(url)!!
            )
            else -> FetchResult.Error(
                "That doesn't look like an Instagram link. Paste a post, reel, story, or profile URL."
            )
        }
    }

    /**
     * Fetches post/reel/carousel via fastdl.app (PRIMARY).
     * The direct Instagram API runs only when the mode allows the account.
     */
    private suspend fun fetchPost(
        url: String,
        cookies: String,
        startWithAccount: Boolean,
        allowAccountFallback: Boolean
    ): FetchResult {
        if (!startWithAccount) {
            try {
                val items = fastDlClient.fetch(url)
                if (items.isNotEmpty()) {
                    return FetchResult.Success(items, items.first().ownerHandle.ifBlank { "instagram" })
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (allowAccountFallback && hasAccountCookies(cookies)) {
                    return fetchPostDirectApi(url, cookies)
                }
                return FetchResult.Error(fastDlErrorMessage(e))
            }

            // fastdl answered but found nothing; the session may still see it.
            if (allowAccountFallback && hasAccountCookies(cookies)) {
                return fetchPostDirectApi(url, cookies)
            }
            return FetchResult.Error(
                if (allowAccountFallback) {
                    "Sign in to Instagram from Settings first, or fetch the link without an account."
                } else {
                    "fastdl.app returned no media for this post."
                }
            )
        }

        if (!hasAccountCookies(cookies)) {
            return FetchResult.Error(
                "Sign in to Instagram from Settings first, or fetch the link without an account."
            )
        }
        return fetchPostDirectApi(url, cookies)
    }

    /**
     * Fetches profile photo via fastdl.app viewer page (PRIMARY).
     * Public method for explicit profile photo fetch after user choice.
     *
     * A saved account does not help here (the direct Instagram API has no
     * profile-photo endpoint), so the public path is always used.
     */
    suspend fun fetchProfilePhoto(
        url: String,
        cookies: String
    ): FetchResult = withContext(Dispatchers.IO) {
        try {
            val items = fastDlClient.fetchProfilePhoto(url)
            if (items.isNotEmpty()) {
                FetchResult.Success(items, items.first().ownerHandle.ifBlank { "instagram" })
            } else {
                FetchResult.Error("fastdl.app returned no profile photo.")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            FetchResult.Error(fastDlErrorMessage(e))
        }
    }

    /**
     * Fetches stories via fastdl.app viewer page (PRIMARY).
     * Public method for explicit stories fetch after user choice.
     *
     * [DownloadMode] decides whether the saved account is used, exactly like
     * [fetchMedia], so the public path is never removed unless the user asks.
     */
    suspend fun fetchStories(
        url: String,
        cookies: String,
        mode: DownloadMode = DownloadMode.NON_LOGIN
    ): FetchResult = withContext(Dispatchers.IO) {
        val startWithAccount = startsWithAccount(mode, forceAccount = false)
        val allowFallback = allowsAccountFallback(mode, forceAccount = false)

        if (!startWithAccount) {
            try {
                val items = fastDlClient.fetchStories(url)
                if (items.isNotEmpty()) {
                    return@withContext FetchResult.Success(
                        items,
                        items.first().ownerHandle.ifBlank { "instagram" }
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (allowFallback && hasAccountCookies(cookies)) {
                    return@withContext fetchStoryDirectApi(url, cookies, null)
                }
                return@withContext FetchResult.Error(fastDlErrorMessage(e))
            }

            // fastdl answered but found nothing; the saved session may still see it.
            if (allowFallback && hasAccountCookies(cookies)) {
                return@withContext fetchStoryDirectApi(url, cookies, null)
            }
            return@withContext FetchResult.Error("fastdl.app returned no stories.")
        }

        if (!hasAccountCookies(cookies)) {
            return@withContext FetchResult.Error(
                "Sign in to Instagram from Settings first, or fetch the link without an account."
            )
        }
        return@withContext fetchStoryDirectApi(url, cookies, null)
    }

    /** Direct Instagram API fallback - ONLY for private content with account cookies. */
    private suspend fun fetchPostDirectApi(url: String, cookies: String): FetchResult {
        val shortcode = extractShortcode(url)
            ?: return FetchResult.Error("Could not read the post code from that link.")
        val isReel = url.contains("/reel/") || url.contains("/reels/")
        val defaultType = if (isReel) MediaType.REEL else MediaType.IMAGE

        var lastError: Exception? = null
        val attempts = listOf<suspend () -> io.github.thecasualdevuk.onedownloader.model.InstagramMediaInfo>(
            { apiClient.fetchPostInfo(shortcode, cookies) },
            { apiClient.fetchWebInfo(apiClient.shortcodeToMediaId(shortcode).toString(), cookies) }
        )

        for (attempt in attempts) {
            try {
                val info = attempt()
                val items = mapDirectApiResult(info, defaultType, extractUsername(url) ?: "instagram", shortcode)
                if (items.isNotEmpty()) {
                    return FetchResult.Success(items, items.first().ownerHandle.ifBlank { "instagram" })
                }
            } catch (e: Exception) {
                lastError = e
            }
        }

        return FetchResult.Error(mapError(lastError ?: Exception("No media found.")))
    }

    /**
     * Fetches story/highlight via fastdl.app (PRIMARY).
     * The direct Instagram API runs only when the mode allows the account.
     */
    private suspend fun fetchStory(
        url: String,
        cookies: String,
        resolvedUserId: String?,
        startWithAccount: Boolean,
        allowAccountFallback: Boolean
    ): FetchResult {
        if (!startWithAccount) {
            try {
                val items = fastDlClient.fetch(url)
                if (items.isNotEmpty()) {
                    return FetchResult.Success(items, items.first().ownerHandle.ifBlank { "instagram" })
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (allowAccountFallback && hasAccountCookies(cookies)) {
                    return fetchStoryDirectApi(url, cookies, resolvedUserId)
                }
                return FetchResult.Error(fastDlErrorMessage(e))
            }

            if (allowAccountFallback && hasAccountCookies(cookies)) {
                return fetchStoryDirectApi(url, cookies, resolvedUserId)
            }
            return FetchResult.Error(
                if (allowAccountFallback) {
                    "Sign in to Instagram from Settings first, or fetch the link without an account."
                } else {
                    "fastdl.app returned no media for this story."
                }
            )
        }

        if (!hasAccountCookies(cookies)) {
            return FetchResult.Error(
                "Sign in to Instagram from Settings first, or fetch the link without an account."
            )
        }
        return fetchStoryDirectApi(url, cookies, resolvedUserId)
    }

    /** Direct Instagram API fallback for stories - ONLY for private content with account cookies. */
    private suspend fun fetchStoryDirectApi(
        url: String,
        cookies: String,
        resolvedUserId: String?
    ): FetchResult {
        val target = extractStoryTarget(url)
            ?: return FetchResult.Error("Could not read the story username from that link.")

        if (target.isHighlight) {
            val highlightId = target.storyId
                ?: return FetchResult.Error("Could not read the highlight id from that link.")
            return try {
                val stories = apiClient.fetchStories("highlight:$highlightId", cookies)
                val items = mapStories(stories, null, "instagram")
                if (items.isEmpty()) {
                    FetchResult.Error("No media found in this highlight. It may be private or expired.")
                } else {
                    FetchResult.Success(items, items.first().ownerHandle.ifBlank { "instagram" })
                }
            } catch (e: Exception) {
                FetchResult.Error(mapError(e))
            }
        }

        val username = target.username
            ?: return FetchResult.Error("Could not read the story username from that link.")
        val storyId = target.storyId

        if (storyId != null) {
            val direct = runCatching { apiClient.fetchMediaInfoById(storyId, cookies) }.getOrNull()
            val directItems = direct?.let { mapDirectApiResult(it, MediaType.STORY, username, storyId) }.orEmpty()
            if (directItems.isNotEmpty()) {
                return FetchResult.Success(directItems, directItems.first().ownerHandle)
            }
        }

        val userId = try {
            resolvedUserId ?: apiClient.resolveUserId(username, cookies)
        } catch (e: Exception) {
            return FetchResult.Error(mapError(e))
        } ?: return FetchResult.Error(
            "Couldn't resolve @$username. Public stories usually work without an account; " +
                "if this one is private, sign in (optional) and try again."
        )

        return try {
            val stories = apiClient.fetchStories(userId, cookies)
            val items = mapStories(stories, storyId, username)
            if (items.isEmpty()) {
                FetchResult.Error(
                    "No active public stories for @$username. They may be private or expired."
                )
            } else {
                FetchResult.Success(items, items.first().ownerHandle.ifBlank { username })
            }
        } catch (e: Exception) {
            FetchResult.Error(mapError(e))
        }
    }

    /** Maps direct Instagram API result to MediaItem list. */
    private fun mapDirectApiResult(
        info: io.github.thecasualdevuk.onedownloader.model.InstagramMediaInfo,
        defaultType: MediaType,
        fallbackHandle: String,
        idPrefix: String
    ): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        var index = 0
        for (media in info.items.orEmpty()) {
            val children = if (media.isCarousel) {
                media.carousel_media.orEmpty()
            } else {
                listOf(media)
            }
            for (child in children) {
                mapApiMedia(child, index, fallbackHandle, defaultType)?.let {
                    items += it
                    index++
                }
            }
        }
        return items
    }

    /** Maps Instagram stories API result to MediaItem list. */
    private fun mapStories(
        stories: io.github.thecasualdevuk.onedownloader.model.InstagramStories,
        storyId: String?,
        fallbackHandle: String
    ): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        var index = 0
        for (reel in stories.reels_media.orEmpty()) {
            val handle = reel.user?.username ?: fallbackHandle
            var reelItems = reel.items.orEmpty()
            if (storyId != null) {
                val filtered = reelItems.filter { it.pk == storyId || it.id == storyId }
                if (filtered.isNotEmpty()) reelItems = filtered
            }
            for (media in reelItems) {
                mapApiMedia(media, index, handle, MediaType.STORY)?.let {
                    items += it
                    index++
                }
            }
        }
        return items
    }

    private fun mapApiMedia(
        media: io.github.thecasualdevuk.onedownloader.model.InstagramMedia,
        index: Int,
        fallbackHandle: String,
        defaultType: MediaType
    ): MediaItem? {
        val isVideo = media.isVideo
        val type = when (defaultType) {
            MediaType.STORY -> MediaType.STORY
            MediaType.REEL -> MediaType.REEL
            else -> if (isVideo) MediaType.VIDEO else MediaType.IMAGE
        }

        val imageVersion = media.bestImageVersion
        val videoVersion = media.bestVideoVersion
        val downloadUrl = when {
            isVideo -> videoVersion?.url ?: imageVersion?.url
            else -> imageVersion?.url ?: videoVersion?.url
        }?.takeIf { it.isNotBlank() } ?: return null

        val previewUrl = imageVersion?.url?.takeIf { it.isNotBlank() } ?: downloadUrl
        val chosenVersion = if (isVideo) videoVersion else imageVersion
        val timestamp = ((media.taken_at ?: (System.currentTimeMillis() / 1000.0)).toLong()) * 1000

        return MediaItem(
            id = "${media.id ?: media.pk ?: "media"}_$index",
            type = type,
            previewUrl = previewUrl,
            downloadUrl = downloadUrl,
            width = chosenVersion?.width ?: 0,
            height = chosenVersion?.height ?: 0,
            ownerHandle = media.ownerHandle ?: fallbackHandle,
            timestamp = timestamp,
            index = index,
            extension = FileNameBuilder.extensionFromUrl(
                downloadUrl,
                if (isVideo) MediaType.VIDEO else MediaType.IMAGE
            )
        )
    }

    private fun extractShortcode(url: String): String? = apiClient.extractShortcode(url)

    private fun extractStoryTarget(url: String): InstagramApiClient.StoryTarget? =
        apiClient.extractStoryTarget(url)

    private fun extractUsername(url: String): String? = apiClient.extractUsername(url)

    private fun mapError(e: Exception): String {
        val code = (e as? InstagramApiException)?.code
        return when {
            code == 401 || code == 403 ->
                "Instagram asked for a login for this content. Public download was tried first; " +
                    "if it's private, retry with your account."
            code == 404 ->
                "Content not found. It may have been deleted or the link is wrong."
            code == 429 ->
                "Instagram is rate-limiting requests. Wait a few minutes and try again."
            code != null && code >= 500 ->
                "Instagram is having trouble right now (HTTP $code). Try again shortly."
            e is IllegalArgumentException -> e.message ?: "Invalid link."
            !e.message.isNullOrBlank() -> e.message!!
            else -> "Something went wrong while fetching this link."
        }
    }

    private fun hasAccountCookies(cookies: String): Boolean =
        cookies.contains("ds_user_id") || cookies.contains("sessionid")

    private fun fastDlErrorMessage(e: Exception): String {
        val detail = e.message.orEmpty().trim()
        return when {
            detail.contains("private", ignoreCase = true) ||
                detail.contains("login", ignoreCase = true) ->
                "This content looks private. Sign in from Settings and retry with your account."
            detail.contains("too long", ignoreCase = true) ||
                detail.contains("timed out", ignoreCase = true) ->
                "fastdl.app took too long to respond. Try again in a moment."
            detail.contains("connection", ignoreCase = true) ||
                detail.contains("network", ignoreCase = true) ->
                "Couldn't reach fastdl.app. Check your internet connection and try again."
            detail.isNotBlank() && detail.length <= 160 -> "fastdl.app: $detail"
            else -> "fastdl.app couldn't read this link. It may be private, deleted, " +
                "or the service is busy. Try again in a moment."
        }
    }

    companion object {

        /** True when the fetch should start with the saved account instead of public sources. */
        internal fun startsWithAccount(mode: DownloadMode, forceAccount: Boolean): Boolean =
            forceAccount || mode == DownloadMode.USE_LOGIN

        /** True when a public-first fetch may quietly fall back to the saved account. */
        internal fun allowsAccountFallback(mode: DownloadMode, forceAccount: Boolean): Boolean =
            forceAccount || mode == DownloadMode.NON_LOGIN_WITH_FALLBACK
    }
}