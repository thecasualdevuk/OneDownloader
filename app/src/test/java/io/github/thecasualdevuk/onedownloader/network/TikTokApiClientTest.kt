package io.github.thecasualdevuk.onedownloader.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokApiClientTest {

    private val client = TikTokApiClient()

    @Test
    fun `recognises canonical and share links`() {
        assertTrue(client.isTikTokUrl("https://www.tiktok.com/@user/video/123"))
        assertTrue(client.isTikTokUrl("https://vm.tiktok.com/ZYNq6rjqb/"))
        assertTrue(client.isTikTokUrl("https://vt.tiktok.com/abc/"))
        assertFalse(client.isTikTokUrl("https://www.instagram.com/p/abc/"))
        assertFalse(client.isTikTokUrl("https://x.com/user/status/1"))
    }

    @Test
    fun `extracts the post id from a video link`() {
        assertEquals(
            "6718335390845095173",
            client.extractPostId("https://www.tiktok.com/@scout2015/video/6718335390845095173?is_from_webapp=1")
        )
    }

    @Test
    fun `extracts the post id from a photo link`() {
        assertEquals(
            "7654129500443217170",
            client.extractPostId("https://www.tiktok.com/@user9474560203227/photo/7654129500443217170")
        )
    }

    @Test
    fun `extracts the short code from a share link`() {
        assertEquals("ZYNq6rjqb", client.extractPostId("https://vm.tiktok.com/ZYNq6rjqb/"))
    }

    @Test
    fun `extracts the handle from a canonical link`() {
        assertEquals("scout2015", client.extractHandle("https://www.tiktok.com/@scout2015/video/123"))
    }

    @Test
    fun `returns null when there is no handle or id`() {
        assertNull(client.extractHandle("https://vm.tiktok.com/ZYNq6rjqb/"))
        assertNull(client.extractPostId("https://www.tiktok.com/@user/"))
    }
}
