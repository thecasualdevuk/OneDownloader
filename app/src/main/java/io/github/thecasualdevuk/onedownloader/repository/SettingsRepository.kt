package io.github.thecasualdevuk.onedownloader.repository

import android.content.Context
import android.content.SharedPreferences
import io.github.thecasualdevuk.onedownloader.model.AppSettings
import io.github.thecasualdevuk.onedownloader.model.DownloadMode
import io.github.thecasualdevuk.onedownloader.model.ThemeMode

class SettingsRepository(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("onedownloader_settings", Context.MODE_PRIVATE)

    private val THEME_MODE_KEY = "theme_mode"
    private val DOWNLOAD_DIR_KEY = "download_directory"
    private val DOWNLOAD_TREE_KEY = "download_tree_uri"
    private val NOTIFICATIONS_KEY = "show_notifications"
    private val DEBUG_WEBVIEW_KEY = "debug_webview_visible"
    private val SAVE_DEBUG_LOGS_KEY = "save_debug_logs"
    private val TIKTOK_PUBLIC_FALLBACK_KEY = "tiktok_public_fallback"
    private val DOWNLOAD_MODE_KEY = "download_mode"
    private val PASTE_AND_FETCH_KEY = "paste_and_fetch"
    private val SHOW_FILE_SIZES_KEY = "show_file_sizes"
    private val BLOCK_ADS_TRACKERS_KEY = "block_ads_and_trackers"
    private val COBALT_INSTANCE_KEY = "cobalt_instance_url"

    /** Read-only: the mode used to live under this key before Instagram shared it. */
    private val LEGACY_TWITTER_FETCH_MODE_KEY = "twitter_fetch_mode"

    suspend fun updateThemeMode(mode: ThemeMode) {
        prefs.edit().putString(THEME_MODE_KEY, mode.name).apply()
    }

    suspend fun updateDownloadDirectory(dir: String) {
        prefs.edit().putString(DOWNLOAD_DIR_KEY, dir).apply()
    }

    suspend fun updateDownloadTree(uri: String, displayName: String) {
        prefs.edit()
            .putString(DOWNLOAD_TREE_KEY, uri)
            .putString(DOWNLOAD_DIR_KEY, displayName)
            .apply()
    }

    suspend fun clearDownloadTree() {
        prefs.edit()
            .remove(DOWNLOAD_TREE_KEY)
            .putString(DOWNLOAD_DIR_KEY, "OneDownloader")
            .apply()
    }

    suspend fun updateNotifications(enabled: Boolean) {
        prefs.edit().putBoolean(NOTIFICATIONS_KEY, enabled).apply()
    }

    suspend fun updateDebugWebView(enabled: Boolean) {
        prefs.edit().putBoolean(DEBUG_WEBVIEW_KEY, enabled).apply()
    }

    /** Read synchronously so the fetch path can check it without a coroutine hop. */
    fun isDebugWebViewEnabled(): Boolean = prefs.getBoolean(DEBUG_WEBVIEW_KEY, false)

    suspend fun updateSaveDebugLogs(enabled: Boolean) {
        prefs.edit().putBoolean(SAVE_DEBUG_LOGS_KEY, enabled).apply()
    }

    /** Read synchronously so the fetch path can decide whether to create a log. */
    fun isSaveDebugLogsEnabled(): Boolean = prefs.getBoolean(SAVE_DEBUG_LOGS_KEY, false)

    fun getDownloadTreeUri(): String = prefs.getString(DOWNLOAD_TREE_KEY, "").orEmpty()

    suspend fun updateTikTokPublicFallback(enabled: Boolean) {
        prefs.edit().putBoolean(TIKTOK_PUBLIC_FALLBACK_KEY, enabled).apply()
    }

    /** Read synchronously so the fetch path can decide whether the fallback is allowed. */
    fun isTikTokPublicFallbackEnabled(): Boolean =
        prefs.getBoolean(TIKTOK_PUBLIC_FALLBACK_KEY, false)

    suspend fun updateDownloadMode(mode: DownloadMode) {
        prefs.edit()
            .putString(DOWNLOAD_MODE_KEY, mode.name)
            .remove(LEGACY_TWITTER_FETCH_MODE_KEY)
            .apply()
    }

    /** Read synchronously so the fetch paths can pick a strategy. */
    fun getDownloadMode(): DownloadMode {
        val stored = prefs.getString(DOWNLOAD_MODE_KEY, null)
            ?: prefs.getString(LEGACY_TWITTER_FETCH_MODE_KEY, null)
        return DownloadMode.fromPref(stored)
    }

    /** Read synchronously so the paste button can decide whether to start a fetch. */
    fun isPasteAndFetchEnabled(): Boolean = prefs.getBoolean(PASTE_AND_FETCH_KEY, false)

    suspend fun updatePasteAndFetch(enabled: Boolean) {
        prefs.edit().putBoolean(PASTE_AND_FETCH_KEY, enabled).apply()
    }

    /** Read synchronously so the size probe can be skipped when labels are hidden. */
    fun isShowFileSizesEnabled(): Boolean = prefs.getBoolean(SHOW_FILE_SIZES_KEY, true)

    suspend fun updateShowFileSizes(enabled: Boolean) {
        prefs.edit().putBoolean(SHOW_FILE_SIZES_KEY, enabled).apply()
    }

    /** Read synchronously so the WebView fetch path can honour the toggle. */
    fun isBlockAdsAndTrackersEnabled(): Boolean =
        prefs.getBoolean(BLOCK_ADS_TRACKERS_KEY, false)

    suspend fun updateBlockAdsAndTrackers(enabled: Boolean) {
        prefs.edit().putBoolean(BLOCK_ADS_TRACKERS_KEY, enabled).apply()
    }

    /** Read synchronously so every cobalt fetch picks up a change immediately. */
    fun getCobaltInstanceUrl(): String = prefs.getString(COBALT_INSTANCE_KEY, "").orEmpty()

    suspend fun updateCobaltInstanceUrl(url: String) {
        prefs.edit().putString(COBALT_INSTANCE_KEY, url).apply()
    }

    suspend fun getSettings(): AppSettings {
        return AppSettings(
            themeMode = ThemeMode.valueOf(prefs.getString(THEME_MODE_KEY, "DARK") ?: "DARK"),
            downloadDirectory = prefs.getString(DOWNLOAD_DIR_KEY, "OneDownloader")
                ?: "OneDownloader",
            downloadTreeUri = prefs.getString(DOWNLOAD_TREE_KEY, "").orEmpty(),
            showNotifications = prefs.getBoolean(NOTIFICATIONS_KEY, true),
            showDebugWebView = prefs.getBoolean(DEBUG_WEBVIEW_KEY, false),
            saveDebugLogs = prefs.getBoolean(SAVE_DEBUG_LOGS_KEY, false),
            tiktokUsePublicFallback = prefs.getBoolean(TIKTOK_PUBLIC_FALLBACK_KEY, false),
            downloadMode = getDownloadMode(),
            pasteAndFetch = isPasteAndFetchEnabled(),
            showFileSizes = isShowFileSizesEnabled(),
            blockAdsAndTrackers = isBlockAdsAndTrackersEnabled(),
            cobaltInstanceUrl = getCobaltInstanceUrl()
        )
    }
}
