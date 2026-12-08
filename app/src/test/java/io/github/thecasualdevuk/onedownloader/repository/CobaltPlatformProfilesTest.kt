package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the registry wiring: the ViewModel looks platforms up in
 * [CobaltPlatformProfiles], so a platform with neither a cobalt profile nor a
 * dedicated native repository would fail at runtime instead of compile time.
 */
class CobaltPlatformProfilesTest {

    private val nativePlatforms = setOf(
        Platform.INSTAGRAM,
        Platform.TWITTER_X,
        Platform.TIKTOK,
        Platform.BLUESKY
    )

    @Test
    fun `every platform is either cobalt-only or explicitly native`() {
        val unhandled = Platform.values().filterNot { platform ->
            platform in nativePlatforms || CobaltPlatformProfiles.of(platform) != null
        }
        assertTrue("Platforms without a media source: $unhandled", unhandled.isEmpty())
    }

    @Test
    fun `cobalt-only platforms carry a profile`() {
        val expected = setOf(
            Platform.SNAPCHAT,
            Platform.FACEBOOK,
            Platform.REDDIT,
            Platform.PINTEREST,
            Platform.YOUTUBE,
            Platform.VIMEO,
            Platform.TWITCH,
            Platform.TUMBLR,
            Platform.DAILYMOTION
        )
        assertEquals(expected, CobaltPlatformProfiles.platforms)
    }

    @Test
    fun `native platforms are not routed through cobalt`() {
        nativePlatforms.forEach { platform ->
            assertNull(platform.name, CobaltPlatformProfiles.of(platform))
        }
    }
}
