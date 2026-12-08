package io.github.thecasualdevuk.onedownloader.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CobaltTunnelUrlsTest {

    private val tunnel = "https://cobalt-api.meowing.de/tunnel?id=abc&exp=1796604997501&sig=x"

    @Test
    fun `reads the expiry in milliseconds`() {
        assertEquals(1796604997501L, CobaltTunnelUrls.expiryEpochMillis(tunnel))
    }

    @Test
    fun `tolerates a seconds expiry from an older build`() {
        val url = "https://cobalt-api.meowing.de/tunnel?id=abc&exp=1796604997"
        assertEquals(1796604997000L, CobaltTunnelUrls.expiryEpochMillis(url))
    }

    @Test
    fun `returns null when there is no expiry`() {
        assertNull(CobaltTunnelUrls.expiryEpochMillis("https://cdn.example.com/clip.mp4"))
        assertNull(CobaltTunnelUrls.expiryEpochMillis(null))
    }

    @Test
    fun `marks a tunnel stale once it is inside the skew window`() {
        val now = 1796604997501L
        assertTrue(CobaltTunnelUrls.isStale(tunnel, nowMs = now - 10_000L))
        assertTrue(CobaltTunnelUrls.isStale(tunnel, nowMs = now + 1_000L))
        assertFalse(CobaltTunnelUrls.isStale(tunnel, nowMs = now - 30_000L))
    }

    @Test
    fun `a direct url is never stale`() {
        assertFalse(
            CobaltTunnelUrls.isStale(
                "https://v1.pinimg.com/videos/iht/720p/clip.mp4",
                nowMs = Long.MAX_VALUE
            )
        )
    }
}
