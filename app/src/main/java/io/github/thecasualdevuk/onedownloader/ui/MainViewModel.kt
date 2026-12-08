package io.github.thecasualdevuk.onedownloader.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.thecasualdevuk.onedownloader.download.DownloadBus
import io.github.thecasualdevuk.onedownloader.download.DownloadEntry
import io.github.thecasualdevuk.onedownloader.download.DownloadPayload
import io.github.thecasualdevuk.onedownloader.download.DownloadStarter
import io.github.thecasualdevuk.onedownloader.download.FileNameBuilder
import io.github.thecasualdevuk.onedownloader.model.DownloadStatus
import io.github.thecasualdevuk.onedownloader.model.FetchResult
import io.github.thecasualdevuk.onedownloader.model.FetchState
import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.model.Platform
import io.github.thecasualdevuk.onedownloader.model.PlatformDetector
import io.github.thecasualdevuk.onedownloader.model.ThemeMode
import io.github.thecasualdevuk.onedownloader.model.DownloadMode
import io.github.thecasualdevuk.onedownloader.network.CobaltTunnelUrls
import io.github.thecasualdevuk.onedownloader.network.CobaltInstanceConfig
import io.github.thecasualdevuk.onedownloader.network.CookieManager
import io.github.thecasualdevuk.onedownloader.network.MediaSizeProbe
import io.github.thecasualdevuk.onedownloader.network.TwitterCookieManager
import io.github.thecasualdevuk.onedownloader.repository.MediaRepository
import io.github.thecasualdevuk.onedownloader.repository.BlueskyMediaRepository
import io.github.thecasualdevuk.onedownloader.repository.MediaSource
import io.github.thecasualdevuk.onedownloader.repository.SettingsRepository
import io.github.thecasualdevuk.onedownloader.repository.TikTokMediaRepository
import io.github.thecasualdevuk.onedownloader.repository.TwitterMediaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.Result

class MainViewModel(
    private val mediaRepository: MediaRepository,
    private val twitterMediaRepository: TwitterMediaRepository,
    private val tikTokMediaRepository: TikTokMediaRepository,
    private val blueskyMediaRepository: BlueskyMediaRepository,
    /** Every platform handled by the shared cobalt-only path, keyed by platform. */
    private val cobaltMediaSources: Map<Platform, MediaSource>,
    private val settingsRepository: SettingsRepository,
    private val downloadStarter: DownloadStarter,
    private val cookieManager: CookieManager,
    private val twitterCookieManager: TwitterCookieManager,
    /** Reads Twitter/X's exact file sizes without downloading the media. */
    private val mediaSizeProbe: MediaSizeProbe
) : ViewModel() {

    // URL Input State
    var urlInput by mutableStateOf("")
        private set

    // Fetch State
    var fetchState by mutableStateOf(FetchState.IDLE)
        private set
    var fetchError by mutableStateOf<String?>(null)
        private set

    // Media Items State
    var mediaItems by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var ownerHandle by mutableStateOf<String>("")
        private set

    /**
     * False when [ownerHandle] is a post id standing in for an account (cobalt
     * platforms whose link and oEmbed expose no author). The header then shows
     * [ownerPlatformLabel] instead of a fake `@handle`.
     */
    var ownerIsAccount by mutableStateOf(true)
        private set

    /** Platform name shown in the selection header when there is no account. */
    var ownerPlatformLabel by mutableStateOf("")
        private set

    // Selection State
    var selectedCount by mutableStateOf(0)
        private set

    /** Background Twitter/X size lookups; cancelled when results are replaced. */
    private var sizeProbeJob: Job? = null

    // Download State
    var isDownloading by mutableStateOf(false)
        private set
    var downloadProgress by mutableStateOf(0f)
        private set
    var downloadMessage by mutableStateOf("")
        private set
    var failedCount by mutableStateOf(0)
        private set

    /** True once a batch has finished; the Download button stays disabled until the next fetch. */
    var downloadCompleted by mutableStateOf(false)
        private set

    // Session State
    var isLoggedIn by mutableStateOf(false)
        private set
    var isTwitterLoggedIn by mutableStateOf(false)
        private set

    /** True when Instagram indicated the content is private and an account retry might help. */
    var privateRetryAvailable by mutableStateOf(false)
        private set

    // Profile Choice State (shown when profile URL is pasted)
    var showProfileChoice by mutableStateOf(false)
        private set
    var pendingProfileUrl by mutableStateOf<String?>(null)
        private set
    var pendingProfileUsername by mutableStateOf<String?>(null)
        private set

    // Loading message for profile photo/stories fetch
    var fetchLoadingMessage by mutableStateOf<String?>(null)
        private set

    // Settings State
    var themeMode by mutableStateOf(ThemeMode.DARK)
        private set
    var downloadDirectory by mutableStateOf("")
        private set
    var downloadTreeUri by mutableStateOf("")
        private set
    var showNotifications by mutableStateOf(true)
        private set
    var showDebugWebView by mutableStateOf(false)
        private set
    var saveDebugLogs by mutableStateOf(false)
        private set
    var tiktokUsePublicFallback by mutableStateOf(false)
        private set
    var downloadMode by mutableStateOf(DownloadMode.NON_LOGIN)
        private set
    var pasteAndFetch by mutableStateOf(false)
        private set
    var showFileSizes by mutableStateOf(true)
        private set
    var blockAdsAndTrackers by mutableStateOf(false)
        private set

    /** Optional self-hosted cobalt API base; blank means the public instances. */
    var cobaltInstanceUrl by mutableStateOf("")
        private set

    /** True when the last instance address was rejected as unusable. */
    var cobaltInstanceInvalid by mutableStateOf(false)
        private set

    init {
        refreshLoginState()
        loadSettings()
        viewModelScope.launch {
            DownloadBus.state.collectLatest { applyDownloadState(it) }
        }
    }

    private fun loadSettings() {
        viewModelScope.launch {
            val settings = withContext(Dispatchers.IO) { settingsRepository.getSettings() }
            themeMode = settings.themeMode
            downloadDirectory = settings.downloadDirectory
            downloadTreeUri = settings.downloadTreeUri
            showNotifications = settings.showNotifications
            showDebugWebView = settings.showDebugWebView
            saveDebugLogs = settings.saveDebugLogs
            tiktokUsePublicFallback = settings.tiktokUsePublicFallback
            downloadMode = settings.downloadMode
            pasteAndFetch = settings.pasteAndFetch
            showFileSizes = settings.showFileSizes
            blockAdsAndTrackers = settings.blockAdsAndTrackers
            cobaltInstanceUrl = settings.cobaltInstanceUrl
        }
    }

    fun refreshLoginState() {
        isLoggedIn = cookieManager.hasSession()
        isTwitterLoggedIn = twitterCookieManager.hasSession()
    }

    fun logout() {
        cookieManager.clearCookies()
        isLoggedIn = false
        clearResults()
    }

    fun logoutTwitter() {
        twitterCookieManager.clearCookies()
        isTwitterLoggedIn = false
        clearResults()
    }

    fun updateUrlInput(newUrl: String) {
        val trimmed = newUrl.trim()
        if (trimmed == urlInput) return

        urlInput = trimmed
        fetchError = null

        // A new/edited URL belongs to a different post: drop any previous selection and
        // download summary so the user starts from a clean slate.
        if (!isDownloading) {
            clearResults()
            dismissDownloadSummary()
        }
    }

    fun clearUrlInput() {
        urlInput = ""
        fetchError = null
        clearResults()
        if (!isDownloading) {
            dismissDownloadSummary()
        }
    }

    fun dismissDownloadSummary() {
        if (isDownloading) return
        downloadMessage = ""
        failedCount = 0
        downloadProgress = 0f
        DownloadBus.reset()
    }

    private fun clearResults() {
        sizeProbeJob?.cancel()
        sizeProbeJob = null
        mediaItems = emptyList()
        ownerHandle = ""
        ownerIsAccount = true
        ownerPlatformLabel = ""
        selectedCount = 0
        fetchError = null
        privateRetryAvailable = false
        fetchState = FetchState.IDLE
        showProfileChoice = false
        pendingProfileUrl = null
        pendingProfileUsername = null
    }

    fun fetchMedia() {
        if (isDownloading) {
            fetchError = "Wait for the current download to finish, or cancel it."
            fetchState = FetchState.ERROR
            return
        }

        val url = urlInput.trim()
        if (url.isBlank()) {
            fetchError = "Please enter a URL"
            fetchState = FetchState.ERROR
            return
        }

        clearResults()
        fetchState = FetchState.LOADING

        viewModelScope.launch(Dispatchers.IO) {
            val platform = PlatformDetector.detect(url)
            val result = try {
                if (platform == null) {
                    FetchResult.Error(
                        "Unsupported URL format. Please use a link from " +
                            "${PlatformDetector.supportedLabels()}."
                    )
                } else {
                    // Cobalt-only platforms are resolved by the shared source map; adding a
                    // profile entry is enough, no branch here or in DI is needed.
                    val cobaltSource = cobaltMediaSources[platform]
                    when {
                        cobaltSource != null -> cobaltSource.fetch(url)
                        platform == Platform.INSTAGRAM ->
                            mediaRepository.fetchMedia(
                                url = url,
                                cookies = cookieManager.getCookies(),
                                mode = downloadMode
                            )
                        platform == Platform.TWITTER_X ->
                            twitterMediaRepository.fetchTwitterMedia(url)
                        platform == Platform.TIKTOK -> tikTokMediaRepository.fetchTikTokMedia(url)
                        platform == Platform.BLUESKY -> blueskyMediaRepository.fetchBlueskyMedia(url)
                        else -> FetchResult.Error("Unsupported URL format.")
                    }
                }
            } catch (e: Exception) {
                FetchResult.Error(e.message ?: "Something went wrong while fetching. Please try again.")
            }

            withContext(Dispatchers.Main) {
                // Ignore results if the URL changed while the request was in flight.
                if (urlInput.trim() != url) return@withContext

                when (result) {
                    is FetchResult.Success -> {
                        mediaItems = result.items
                        ownerHandle = result.ownerHandle
                        ownerIsAccount = result.ownerIsAccount
                        ownerPlatformLabel = platform?.label.orEmpty()
                        selectedCount = result.items.count { it.isSelected }
                        fetchState = FetchState.SUCCESS
                        downloadMessage = ""
                        failedCount = 0
                        downloadCompleted = false
                        DownloadBus.reset()
                        // X is the only platform with a cheap header lookup; the
                        // list above is already visible while sizes arrive.
                        if (platform == Platform.TWITTER_X) {
                            startSizeProbe(result.items, url)
                        }
                    }
                    is FetchResult.Error -> {
                        fetchError = result.message
                        fetchState = FetchState.ERROR
                        // Only offer the account retry where an account could actually help.
                        // In Login mode the account was already used, so nothing to retry.
                        privateRetryAvailable = when (platform) {
                            Platform.TWITTER_X -> isTwitterLoggedIn &&
                                downloadMode != DownloadMode.USE_LOGIN &&
                                looksAccountRelated(result.message)
                            Platform.INSTAGRAM -> isLoggedIn &&
                                downloadMode != DownloadMode.USE_LOGIN &&
                                looksAccountRelated(result.message)
                            else -> false
                        }
                    }
                    FetchResult.Cancelled -> {
                        fetchError = "Fetch cancelled"
                        fetchState = FetchState.ERROR
                        privateRetryAvailable = false
                    }
                    is FetchResult.ProfileChoiceRequired -> {
                        // Show bottom sheet for user to choose Profile Photo or Stories
                        pendingProfileUrl = result.profileUrl
                        pendingProfileUsername = result.username
                        showProfileChoice = true
                        fetchState = FetchState.IDLE // Reset to idle while choice is shown
                    }
                }
            }
        }
    }

    /**
     * Explicit, user-initiated retry with the saved session. Public fetches never
     * touch the account; this is the only path that injects it.
     */
    fun retryWithAccount() {
        if (isDownloading) return
        val url = urlInput.trim()
        if (url.isBlank()) return

        clearResults()
        fetchState = FetchState.LOADING

        viewModelScope.launch(Dispatchers.IO) {
            val platform = PlatformDetector.detect(url)
            // Only the platform being retried needs a saved session.
            if (platform == Platform.INSTAGRAM && cookieManager.getCookies().isBlank()) {
                withContext(Dispatchers.Main) {
                    fetchError = "No saved Instagram account. Sign in first in Settings."
                    fetchState = FetchState.ERROR
                    privateRetryAvailable = false
                }
                return@launch
            }
            if (platform == Platform.TWITTER_X && twitterCookieManager.getCookies().isBlank()) {
                withContext(Dispatchers.Main) {
                    fetchError = "No saved Twitter/X account. Sign in first in Settings."
                    fetchState = FetchState.ERROR
                    privateRetryAvailable = false
                }
                return@launch
            }

            val result = try {
                if (platform == null) {
                    FetchResult.Error("Unsupported URL format.")
                } else {
                    val cobaltSource = cobaltMediaSources[platform]
                    when {
                        cobaltSource != null -> cobaltSource.fetch(url)
                        platform == Platform.INSTAGRAM -> mediaRepository.fetchMedia(
                            url = url,
                            cookies = cookieManager.getCookies(),
                            forceAccount = true
                        )
                        platform == Platform.TWITTER_X ->
                            twitterMediaRepository.fetchTwitterMedia(url, forceLogin = true)
                        platform == Platform.TIKTOK -> tikTokMediaRepository.fetchTikTokMedia(url)
                        platform == Platform.BLUESKY -> blueskyMediaRepository.fetchBlueskyMedia(url)
                        else -> FetchResult.Error("Unsupported URL format.")
                    }
                }
            } catch (e: Exception) {
                FetchResult.Error(e.message ?: "Something went wrong while fetching. Please try again.")
            }

            withContext(Dispatchers.Main) {
                if (urlInput.trim() != url) return@withContext

                when (result) {
                    is FetchResult.Success -> {
                        mediaItems = result.items
                        ownerHandle = result.ownerHandle
                        ownerIsAccount = result.ownerIsAccount
                        ownerPlatformLabel = platform?.label.orEmpty()
                        selectedCount = result.items.count { it.isSelected }
                        fetchState = FetchState.SUCCESS
                        downloadMessage = ""
                        failedCount = 0
                        downloadCompleted = false
                        privateRetryAvailable = false
                        DownloadBus.reset()
                        if (platform == Platform.TWITTER_X) {
                            startSizeProbe(result.items, url)
                        }
                    }
                    is FetchResult.Error -> {
                        fetchError = result.message
                        fetchState = FetchState.ERROR
                        // The account path was already tried; don't offer it again.
                        privateRetryAvailable = false
                    }
                    FetchResult.Cancelled -> {
                        fetchError = "Fetch cancelled"
                        fetchState = FetchState.ERROR
                        privateRetryAvailable = false
                    }
                    is FetchResult.ProfileChoiceRequired -> {
                        // This shouldn't happen here as we handle it in fetchMedia's when block
                        // but we handle it for exhaustiveness
                        pendingProfileUrl = result.profileUrl
                        pendingProfileUsername = result.username
                        showProfileChoice = true
                        fetchState = FetchState.IDLE
                    }
                }
            }
        }
    }

    /** User chose "Profile Photo" from the profile choice bottom sheet. */
    fun onProfilePhotoChosen() {
        val url = pendingProfileUrl ?: return
        pendingProfileUrl = null
        pendingProfileUsername = null
        showProfileChoice = false
        fetchLoadingMessage = "Loading profile photo…"
        fetchProfilePhoto(url)
    }

    /** User chose "Stories" from the profile choice bottom sheet. */
    fun onStoriesChosen() {
        val url = pendingProfileUrl ?: return
        pendingProfileUrl = null
        pendingProfileUsername = null
        showProfileChoice = false
        fetchLoadingMessage = "Loading stories…"
        fetchStories(url)
    }

    /** User dismissed the profile choice bottom sheet. */
    fun onProfileChoiceDismissed() {
        pendingProfileUrl = null
        pendingProfileUsername = null
        showProfileChoice = false
        fetchState = FetchState.IDLE
        fetchError = null
        fetchLoadingMessage = null
    }

    private fun fetchProfilePhoto(url: String) {
        clearResults()
        fetchState = FetchState.LOADING

        viewModelScope.launch(Dispatchers.IO) {
            // Small delay to ensure loading card renders before fetch starts
            delay(500)
            val result = try {
                mediaRepository.fetchProfilePhoto(url, cookieManager.getCookies())
            } catch (e: Exception) {
                FetchResult.Error(e.message ?: "Something went wrong while fetching. Please try again.")
            }

            withContext(Dispatchers.Main) {
                if (urlInput.trim() != url) return@withContext
                handleFetchResult(result, url)
            }
        }
    }

    private fun fetchStories(url: String) {
        clearResults()
        fetchState = FetchState.LOADING

        viewModelScope.launch(Dispatchers.IO) {
            // Small delay to ensure loading card renders before fetch starts
            delay(500)
            val result = try {
                mediaRepository.fetchStories(url, cookieManager.getCookies(), downloadMode)
            } catch (e: Exception) {
                FetchResult.Error(e.message ?: "Something went wrong while fetching. Please try again.")
            }

            withContext(Dispatchers.Main) {
                if (urlInput.trim() != url) return@withContext
                handleFetchResult(result, url)
            }
        }
    }

    private fun handleFetchResult(result: FetchResult, url: String) {
        fetchLoadingMessage = null // Clear loading message on any terminal state
        when (result) {
            is FetchResult.Success -> {
                mediaItems = result.items
                ownerHandle = result.ownerHandle
                ownerIsAccount = result.ownerIsAccount
                ownerPlatformLabel = PlatformDetector.detect(url)?.label.orEmpty()
                selectedCount = result.items.count { it.isSelected }
                fetchState = FetchState.SUCCESS
                downloadMessage = ""
                failedCount = 0
                downloadCompleted = false
                DownloadBus.reset()
            }
            is FetchResult.Error -> {
                fetchError = result.message
                fetchState = FetchState.ERROR
                // These paths only run for Instagram, so the account retry is the only option.
                privateRetryAvailable = isLoggedIn &&
                    downloadMode != DownloadMode.USE_LOGIN &&
                    looksAccountRelated(result.message)
            }
            FetchResult.Cancelled -> {
                fetchError = "Fetch cancelled"
                fetchState = FetchState.ERROR
                privateRetryAvailable = false
            }
            // ProfileChoiceRequired shouldn't happen here since we're explicitly choosing
            is FetchResult.ProfileChoiceRequired -> {
                fetchError = "Unexpected profile choice required"
                fetchState = FetchState.ERROR
            }
        }
    }

    /**
     * Fills in exact file sizes for a finished fetch in the background. Only
     * Twitter/X reaches here: its CDN answers HEAD in one round trip, while the
     * other platforms either expose no length or would stall the lookup.
     */
    private fun startSizeProbe(items: List<MediaItem>, sourceUrl: String) {
        sizeProbeJob?.cancel()
        sizeProbeJob = null
        // No labels means no reason to spend a request per item.
        if (!showFileSizes) return
        // Only X has a cheap header lookup; never probe other platforms' links.
        if (PlatformDetector.detect(sourceUrl) != Platform.TWITTER_X) return
        val pending = items.filter { it.sizeBytes == null && it.downloadUrl.isNotBlank() }
        if (pending.isEmpty()) return

        val referer = PlatformDetector.detect(sourceUrl)?.referer
        sizeProbeJob = viewModelScope.launch {
            for (batch in pending.chunked(3)) {
                val sizes = batch.map { item ->
                    async(Dispatchers.IO) {
                        item.id to mediaSizeProbe.sizeOf(item.downloadUrl, referer)
                    }
                }.awaitAll()

                withContext(Dispatchers.Main) {
                    // A new link means these updates belong to an old list.
                    if (urlInput.trim() != sourceUrl) return@withContext
                    val known = sizes.mapNotNull { (id, size) -> size?.let { id to it } }.toMap()
                    if (known.isEmpty()) return@withContext
                    mediaItems = mediaItems.map { item ->
                        val size = known[item.id]
                        if (size != null && item.sizeBytes == null) {
                            item.copy(sizeBytes = size)
                        } else {
                            item
                        }
                    }
                }
            }
        }
    }

    fun toggleSelection(index: Int) {
        mediaItems = mediaItems.mapIndexed { i, item ->
            if (i == index) {
                item.copyWithSelection(!item.isSelected)
            } else item
        }
        selectedCount = mediaItems.count { it.isSelected }
    }

    fun selectAll() {
        mediaItems = mediaItems.map { it.copyWithSelection(true) }
        selectedCount = mediaItems.size
    }

    fun deselectAll() {
        mediaItems = mediaItems.map { it.copyWithSelection(false) }
        selectedCount = 0
    }

    fun startDownload() {
        if (isDownloading || downloadCompleted) return

        // Stop header lookups so they can't compete with the actual transfer.
        sizeProbeJob?.cancel()
        sizeProbeJob = null

        val selected = mediaItems.filter { it.isSelected }
        if (selected.isEmpty()) {
            downloadMessage = "Select at least one item first."
            return
        }

        viewModelScope.launch {
            val platform = PlatformDetector.detect(urlInput) ?: Platform.INSTAGRAM
            val sourceUrl = urlInput.trim()

            // Cobalt tunnel links expire after ~90 seconds. If the user took a
            // while to pick items, resolve the link again so the service gets a
            // fresh URL instead of a dead one.
            val refreshed = refreshExpiredCobaltLinks(sourceUrl, platform, selected)

            val entries = selected.mapIndexed { position, item ->
                val fresh = refreshed?.get(item.id)
                DownloadEntry(
                    id = item.id,
                    url = fresh?.downloadUrl ?: item.downloadUrl,
                    proxyUrl = fresh?.proxyUrl ?: item.proxyUrl,
                    index = position + 1,
                    extension = (fresh ?: item).extension.ifBlank {
                        FileNameBuilder.extensionFromUrl(
                            fresh?.downloadUrl ?: item.downloadUrl,
                            (fresh ?: item).type
                        )
                    },
                    audioUrl = fresh?.audioUrl ?: item.audioUrl
                )
            }

            val payload = DownloadPayload(
                treeUri = downloadTreeUri,
                handle = ownerHandle,
                platform = platform.folder,
                timestampMs = System.currentTimeMillis(),
                showNotifications = showNotifications,
                referer = platform.referer,
                items = entries
            )

            mediaItems = mediaItems.map { item ->
                if (item.isSelected) {
                    item.copy(
                        downloadStatus = DownloadStatus.PENDING,
                        downloadProgress = 0f,
                        errorMessage = null
                    )
                } else item
            }

            DownloadBus.reset()
            downloadStarter.start(payload)
        }
    }

    /**
     * Re-resolves a cobalt link only when one of the selected tunnels has expired.
     *
     * The normal path makes no extra call, so the Turnstile session is not
     * touched unless the user actually waited past the tunnel lifespan.
     * Returns fresh items keyed by the stable media id, or null to keep the
     * current URLs.
     */
    private suspend fun refreshExpiredCobaltLinks(
        sourceUrl: String,
        platform: Platform,
        selected: List<MediaItem>
    ): Map<String, MediaItem>? {
        val source = cobaltMediaSources[platform] ?: return null
        val expired = selected.any { item ->
            CobaltTunnelUrls.isStale(item.downloadUrl) || CobaltTunnelUrls.isStale(item.proxyUrl)
        }
        if (!expired) return null

        return when (val result = withContext(Dispatchers.IO) { source.fetch(sourceUrl) }) {
            is FetchResult.Success -> result.items.associateBy { it.id }
            else -> null
        }
    }

    fun retryFailed() {
        if (isDownloading) return
        val state = DownloadBus.state.value
        val payload = state.payload ?: return
        val failed = state.failed
        if (failed.isEmpty()) return

        val failedIds = failed.map { it.id }.toSet()
        mediaItems = mediaItems.map { item ->
            if (item.id in failedIds) {
                item.copy(
                    downloadStatus = DownloadStatus.PENDING,
                    downloadProgress = 0f,
                    errorMessage = null
                )
            } else item
        }

        DownloadBus.reset()
        downloadStarter.start(payload.copy(items = failed, showNotifications = showNotifications))
    }

    fun cancelDownload() {
        if (!isDownloading) return
        downloadStarter.cancel()
    }

    private fun applyDownloadState(state: DownloadBus.State) {
        isDownloading = state.isRunning
        // A cancelled batch is not a completed one: leave the button usable.
        if (state.finished && !state.cancelled) downloadCompleted = true
        downloadProgress = state.progress
        if (state.message.isNotBlank()) {
            downloadMessage = state.message
        }
        failedCount = state.failed.size

        if (state.items.isNotEmpty()) {
            mediaItems = mediaItems.map { item ->
                val update = state.items[item.id] ?: return@map item
                item.copy(
                    downloadStatus = update.status,
                    downloadProgress = update.progress,
                    errorMessage = update.error,
                    localPath = update.fileName ?: item.localPath
                )
            }
        }
    }

    fun updateThemeMode(mode: ThemeMode) {
        themeMode = mode
        viewModelScope.launch(Dispatchers.IO) { settingsRepository.updateThemeMode(mode) }
    }

    fun setDownloadFolder(uri: String, displayName: String) {
        downloadTreeUri = uri
        downloadDirectory = displayName
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.updateDownloadTree(uri, displayName)
        }
    }

    fun resetDownloadFolder() {
        downloadTreeUri = ""
        downloadDirectory = "OneDownloader"
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.clearDownloadTree()
        }
    }

    fun updateDownloadDirectory(dir: String) {
        downloadDirectory = dir
        viewModelScope.launch(Dispatchers.IO) { settingsRepository.updateDownloadDirectory(dir) }
    }

    fun updateNotifications(enabled: Boolean) {
        showNotifications = enabled
        viewModelScope.launch(Dispatchers.IO) { settingsRepository.updateNotifications(enabled) }
    }

    fun updateDebugWebView(enabled: Boolean) {
        showDebugWebView = enabled
        viewModelScope.launch(Dispatchers.IO) { settingsRepository.updateDebugWebView(enabled) }
    }

    fun updateSaveDebugLogs(enabled: Boolean) {
        saveDebugLogs = enabled
        viewModelScope.launch(Dispatchers.IO) { settingsRepository.updateSaveDebugLogs(enabled) }
    }

    fun updateTikTokPublicFallback(enabled: Boolean) {
        tiktokUsePublicFallback = enabled
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.updateTikTokPublicFallback(enabled)
        }
    }

    fun updateDownloadMode(mode: DownloadMode) {
        downloadMode = mode
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.updateDownloadMode(mode)
        }
    }

    fun updatePasteAndFetch(enabled: Boolean) {
        pasteAndFetch = enabled
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.updatePasteAndFetch(enabled)
        }
    }

    fun updateShowFileSizes(enabled: Boolean) {
        showFileSizes = enabled
        if (!enabled) {
            // Stop any in-flight X lookups; their results would never be shown.
            sizeProbeJob?.cancel()
            sizeProbeJob = null
        } else if (mediaItems.isNotEmpty()) {
            // Turning labels back on should fill in whatever is still missing.
            startSizeProbe(mediaItems, urlInput.trim())
        }
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.updateShowFileSizes(enabled)
        }
    }

    fun updateBlockAdsAndTrackers(enabled: Boolean) {
        blockAdsAndTrackers = enabled
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.updateBlockAdsAndTrackers(enabled)
        }
    }

    /** Saves a self-hosted cobalt address, or clears it when [raw] is blank. */
    fun saveCobaltInstance(raw: String) {
        if (raw.isBlank()) {
            resetCobaltInstance()
            return
        }
        val normalized = CobaltInstanceConfig.normalize(raw)
        if (normalized == null) {
            cobaltInstanceInvalid = true
            return
        }
        cobaltInstanceUrl = normalized
        cobaltInstanceInvalid = false
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.updateCobaltInstanceUrl(normalized)
        }
    }

    fun resetCobaltInstance() {
        cobaltInstanceUrl = ""
        cobaltInstanceInvalid = false
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.updateCobaltInstanceUrl("")
        }
    }

    /** True when the error suggests that a saved account could unlock the content. */
    private fun looksAccountRelated(message: String): Boolean =
        message.contains("login", ignoreCase = true) ||
            message.contains("private", ignoreCase = true) ||
            message.contains("age", ignoreCase = true)

    fun clearCache() {
        mediaItems = emptyList()
        ownerHandle = ""
        ownerIsAccount = true
        ownerPlatformLabel = ""
        urlInput = ""
        downloadMessage = ""
        failedCount = 0
        downloadCompleted = false
        DownloadBus.reset()
    }
}