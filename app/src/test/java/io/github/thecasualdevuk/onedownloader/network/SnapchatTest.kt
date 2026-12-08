package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.Platform
import io.github.thecasualdevuk.onedownloader.model.PlatformDetector
import io.github.thecasualdevuk.onedownloader.repository.CobaltPlatformProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SnapchatTest {

    private val spotlightRule = CobaltPlatformProfiles.require(Platform.SNAPCHAT).extraValidation

    @Test
    fun recognizesSnapchatComDomains() {
        assertEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://snapchat.com/spotlight/abc123"))
        assertEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://www.snapchat.com/spotlight/xyz789"))
        assertEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://snapchat.com/add/user"))
        assertEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://snapchat.com/stories/user/123"))
        assertEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://snapchat.com/@username"))
        assertNotEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://www.tiktok.com/@user/video/123"))
        assertNotEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://vm.tiktok.com/ZYNq6rjqb/"))
        assertNotEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://twitter.com/user/status/1"))
        assertNotEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://x.com/user/status/1"))
        assertNotEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://www.instagram.com/p/abc"))
        assertNotEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://bsky.app/post/abc"))
        assertNotEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://example.com/spotlight/abc"))
        assertNull(PlatformDetector.detect(""))
    }

    @Test
    fun spotlightUrlsPassGuard() {
        val spotlightUrl = "https://snapchat.com/spotlight/W7_abc123"
        assertNull(spotlightRule?.invoke(spotlightUrl))
    }

    @Test
    fun nonSpotlightSnapchatUrlsFailGuard() {
        val storyUrl = "https://snapchat.com/stories/user/123"
        val profileUrl = "https://snapchat.com/@username"
        val addUrl = "https://snapchat.com/add/user123"

        assertNotNull(spotlightRule?.invoke(storyUrl))
        assertNotNull(spotlightRule?.invoke(profileUrl))
        assertNotNull(spotlightRule?.invoke(addUrl))
    }

    @Test
    fun spotlightUrlsWithQueryParamsAreStillSpotlight() {
        assertNull(spotlightRule?.invoke("https://snapchat.com/spotlight/abc123?utm_source=share"))
        assertNull(spotlightRule?.invoke("https://www.snapchat.com/spotlight/xyz789?ref=spotlight"))
    }
}
