package io.github.thecasualdevuk.onedownloader.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The network part of [TikTokLinkResolver] needs a live TikTok redirect, so
 * these tests cover the link-shape rules that decide when a request is made and
 * what URL is handed to the fetch tiers.
 */
class TikTokLinkResolverTest {

    @Test
    fun `recognises the share link shapes`() {
        assertTrue(TikTokLinkResolver.isShortLink("https://vt.tiktok.com/ZSsvJPehC/"))
        assertTrue(TikTokLinkResolver.isShortLink("vt.tiktok.com/ZSsvJPehC/"))
        assertTrue(TikTokLinkResolver.isShortLink("https://vm.tiktok.com/ZM6abc/"))
        assertTrue(TikTokLinkResolver.isShortLink("VM.TIKTOK.COM/ZM6abc/"))
        assertTrue(TikTokLinkResolver.isShortLink("https://www.tiktok.com/t/ZTabc/"))
        assertTrue(TikTokLinkResolver.isShortLink("tiktok.com/t/ZTabc"))
    }

    @Test
    fun `leaves canonical post links alone`() {
        assertFalse(
            TikTokLinkResolver.isShortLink(
                "https://www.tiktok.com/@chuuzme_/video/7716112803307801874"
            )
        )
        assertFalse(TikTokLinkResolver.isShortLink("https://example.com/vt.tiktok.com/ZSsvJPehC/"))
        assertFalse(TikTokLinkResolver.isShortLink("https://vm.tiktok.com.evil.example/ZSsvJPehC/"))
        assertFalse(TikTokLinkResolver.isShortLink(""))
    }

    @Test
    fun `adds a scheme when it is missing`() {
        assertEquals(
            "https://vt.tiktok.com/ZSsvJPehC/",
            TikTokLinkResolver.normalize("vt.tiktok.com/ZSsvJPehC/")
        )
        assertEquals(
            "https://www.tiktok.com/@a/video/1",
            TikTokLinkResolver.normalize("  https://www.tiktok.com/@a/video/1  ")
        )
        assertNull(TikTokLinkResolver.normalize("   "))
    }

    @Test
    fun `rebuilds the canonical post link without tracking parameters`() {
        assertEquals(
            "https://www.tiktok.com/@chuuzme_/video/7716112803307801874",
            TikTokLinkResolver.canonicalPostUrl(
                "https://www.tiktok.com/@chuuzme_/video/7716112803307801874" +
                    "?_r=1&_t=ZS-9BzsVENDIFL"
            )
        )
        assertEquals(
            "https://www.tiktok.com/@someone/photo/123456",
            TikTokLinkResolver.canonicalPostUrl("https://m.tiktok.com/@someone/photo/123456")
        )
    }

    @Test
    fun `rejects redirect targets that are not posts`() {
        assertNull(TikTokLinkResolver.canonicalPostUrl("https://www.tiktok.com/?_r=1"))
        assertNull(TikTokLinkResolver.canonicalPostUrl("https://www.tiktok.com/login"))
        assertNull(TikTokLinkResolver.canonicalPostUrl("https://vt.tiktok.com/ZSsvJPehC/"))
    }
}
