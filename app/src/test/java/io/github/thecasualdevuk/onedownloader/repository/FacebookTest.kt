package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.model.Platform
import io.github.thecasualdevuk.onedownloader.model.PlatformDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FacebookTest {

    @Test
    fun recognizesFacebookDomains() {
        assertEquals(Platform.FACEBOOK, PlatformDetector.detect("https://www.facebook.com/watch/?v=123"))
        assertEquals(Platform.FACEBOOK, PlatformDetector.detect("https://facebook.com/user/videos/123"))
        assertEquals(Platform.FACEBOOK, PlatformDetector.detect("https://m.facebook.com/reel/123"))
        assertEquals(Platform.FACEBOOK, PlatformDetector.detect("https://fb.watch/abcDEF/"))
    }

    @Test
    fun rejectsOtherPlatforms() {
        assertNotEquals(Platform.FACEBOOK, PlatformDetector.detect("https://www.instagram.com/p/abc"))
        assertNotEquals(Platform.FACEBOOK, PlatformDetector.detect("https://x.com/user/status/1"))
        assertNotEquals(Platform.FACEBOOK, PlatformDetector.detect("https://www.snapchat.com/spotlight/abc"))
        assertNotEquals(Platform.FACEBOOK, PlatformDetector.detect("https://notfacebook.com/watch/?v=1"))
    }
}
