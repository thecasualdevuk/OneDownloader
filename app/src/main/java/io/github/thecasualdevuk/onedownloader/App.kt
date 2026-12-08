package io.github.thecasualdevuk.onedownloader

import android.app.Application
import io.github.thecasualdevuk.onedownloader.download.DownloadStarter
import io.github.thecasualdevuk.onedownloader.model.Platform
import io.github.thecasualdevuk.onedownloader.network.BlueskyApiClient
import io.github.thecasualdevuk.onedownloader.network.CobaltClient
import io.github.thecasualdevuk.onedownloader.network.CookieManager
import io.github.thecasualdevuk.onedownloader.network.FastDlClient
import io.github.thecasualdevuk.onedownloader.network.InstagramApiClient
import io.github.thecasualdevuk.onedownloader.network.MediaSizeProbe
import io.github.thecasualdevuk.onedownloader.network.OwnerResolver
import io.github.thecasualdevuk.onedownloader.network.SnapTikClient
import io.github.thecasualdevuk.onedownloader.network.TikTokApiClient
import io.github.thecasualdevuk.onedownloader.network.TikTokFallbackClient
import io.github.thecasualdevuk.onedownloader.network.TikTokLinkResolver
import io.github.thecasualdevuk.onedownloader.network.TwitterApiClient
import io.github.thecasualdevuk.onedownloader.network.TwitterCookieManager
import io.github.thecasualdevuk.onedownloader.network.createJson
import io.github.thecasualdevuk.onedownloader.network.createOkHttpClient
import io.github.thecasualdevuk.onedownloader.repository.MediaRepository
import io.github.thecasualdevuk.onedownloader.repository.BlueskyMediaRepository
import io.github.thecasualdevuk.onedownloader.repository.CobaltMediaRepository
import io.github.thecasualdevuk.onedownloader.repository.CobaltPlatformProfiles
import io.github.thecasualdevuk.onedownloader.repository.MediaSource
import io.github.thecasualdevuk.onedownloader.repository.SettingsRepository
import io.github.thecasualdevuk.onedownloader.repository.TikTokMediaRepository
import io.github.thecasualdevuk.onedownloader.repository.TwitterMediaRepository

class App : Application() {

    val cookieManager by lazy { CookieManager(this) }
    val twitterCookieManager by lazy { TwitterCookieManager(this) }

    val okHttpClient by lazy { createOkHttpClient(settingsRepository.isSaveDebugLogsEnabled()) }
    val json by lazy { createJson() }

    val apiClient by lazy { InstagramApiClient(okHttpClient, json) }
    val twitterApiClient by lazy { TwitterApiClient(okHttpClient, json) }
    val blueskyApiClient by lazy { BlueskyApiClient(okHttpClient, json) }
    val tikTokApiClient by lazy { TikTokApiClient() }

    val settingsRepository by lazy { SettingsRepository(this) }
    val cobaltClient by lazy { CobaltClient(this, okHttpClient, json, settingsRepository) }
    val fastDlClient by lazy { FastDlClient(this, settingsRepository) }
    val snapTikClient by lazy { SnapTikClient(this, settingsRepository) }
    val tikTokFallbackClient by lazy { TikTokFallbackClient(okHttpClient, json) }
    val tikTokLinkResolver by lazy { TikTokLinkResolver(okHttpClient, settingsRepository) }
    val mediaSizeProbe by lazy { MediaSizeProbe(okHttpClient) }
    val ownerResolver by lazy { OwnerResolver(okHttpClient) }
    val mediaRepository by lazy { MediaRepository(apiClient, fastDlClient) }
    val twitterMediaRepository by lazy {
        TwitterMediaRepository(twitterApiClient, twitterCookieManager, cobaltClient, settingsRepository)
    }
    val tikTokMediaRepository by lazy {
        TikTokMediaRepository(tikTokApiClient, snapTikClient, tikTokFallbackClient, tikTokLinkResolver, settingsRepository)
    }
    val blueskyMediaRepository by lazy {
        BlueskyMediaRepository(blueskyApiClient, cobaltClient)
    }
    /**
     * Every platform handled by the shared cobalt-only path.
     *
     * Adding an entry to [CobaltPlatformProfiles] is enough: the ViewModel looks
     * the platform up here, so no factory or `when` change is needed.
     */
    val cobaltMediaSources: Map<Platform, MediaSource> by lazy {
        CobaltPlatformProfiles.platforms.associateWith { platform ->
            CobaltMediaRepository(
                platform = platform,
                profile = CobaltPlatformProfiles.require(platform),
                cobaltClient = cobaltClient,
                ownerResolver = ownerResolver,
                settingsRepository = settingsRepository
            )
        }
    }

    val downloadStarter by lazy { DownloadStarter(this) }
}