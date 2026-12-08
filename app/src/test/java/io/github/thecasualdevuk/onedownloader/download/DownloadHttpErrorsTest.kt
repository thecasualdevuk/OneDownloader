package io.github.thecasualdevuk.onedownloader.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadHttpErrorsTest {

    private val vimeoReferer = "https://vimeo.com/"

    @Test
    fun `a 403 from Vimeo is reported as Vimeo's restriction`() {
        val message = DownloadHttpErrors.messageFor(
            "https://player.vimeo.com/progressive_redirect/playback/863362136/container/x/file.mp4",
            403,
            vimeoReferer
        )
        assertTrue(message.startsWith("Vimeo refused this download (HTTP 403)"))
        assertTrue(message.contains("rather than an app error"))
    }

    @Test
    fun `the Vimeo CDN is treated as Vimeo`() {
        val message = DownloadHttpErrors.messageFor(
            "https://vod-adaptive-ak.vimeocdn.com/exp=1~acl=/x/media.m3u8",
            403
        )
        assertTrue(message.startsWith("Vimeo refused this download"))
    }

    @Test
    fun `a tunnel link uses the batch referer to pick the wording`() {
        val message = DownloadHttpErrors.messageFor(
            "https://cobalt-api.meowing.de/tunnel?id=abc&exp=1796604997501&sig=x",
            403,
            vimeoReferer
        )
        assertTrue(message.startsWith("Vimeo refused this download"))
    }

    @Test
    fun `other platforms keep the plain status code`() {
        assertEquals(
            "HTTP 403",
            DownloadHttpErrors.messageFor("https://cdn.example.com/clip.mp4", 403)
        )
        assertEquals(
            "HTTP 403",
            DownloadHttpErrors.messageFor("https://scontent.cdninstagram.com/x.jpg", 403, "https://www.instagram.com/")
        )
    }

    @Test
    fun `lookalike hosts are not Vimeo`() {
        assertFalse(DownloadHttpErrors.isVimeo("https://vimeo.com.evil.example/clip.mp4"))
        assertEquals(
            "HTTP 403",
            DownloadHttpErrors.messageFor("https://vimeo.com.evil.example/clip.mp4", 403)
        )
    }

    @Test
    fun `removed, throttled and failing Vimeo files get distinct wording`() {
        assertTrue(
            DownloadHttpErrors.messageFor("https://player.vimeo.com/x.mp4", 410)
                .startsWith("Vimeo no longer serves this file")
        )
        assertTrue(
            DownloadHttpErrors.messageFor("https://player.vimeo.com/x.mp4", 429)
                .startsWith("Vimeo is limiting downloads from this network")
        )
        assertTrue(
            DownloadHttpErrors.messageFor("https://player.vimeo.com/x.mp4", 503)
                .startsWith("Vimeo's servers returned HTTP 503")
        )
    }

    @Test
    fun `blank links fall back to the referer`() {
        assertTrue(DownloadHttpErrors.messageFor(null, 403, vimeoReferer).startsWith("Vimeo refused"))
        assertTrue(DownloadHttpErrors.messageFor("  ", 403, vimeoReferer).startsWith("Vimeo refused"))
        assertEquals("HTTP 403", DownloadHttpErrors.messageFor(null, 403))
    }

    @Test
    fun `host matching ignores case and a trailing dot`() {
        assertTrue(DownloadHttpErrors.isVimeo("https://PLAYER.VIMEO.COM/x.mp4"))
        assertTrue(DownloadHttpErrors.isVimeo("https://vimeo.com./x.mp4"))
        assertTrue(DownloadHttpErrors.isVimeo("vimeo.com/863362136"))
    }

    @Test
    fun `a Vimeo refusal is not retried`() {
        val error = DownloadHttpErrors.exceptionFor("https://player.vimeo.com/x.mp4", 403)
        assertTrue(error is DownloadHttpErrors.PermanentDownloadException)
        assertTrue(error.message!!.startsWith("Vimeo refused this download"))
    }

    @Test
    fun `a tunnel carrying a Vimeo refusal is not retried either`() {
        val error = DownloadHttpErrors.exceptionFor(
            "https://cobalt-api.meowing.de/tunnel?id=abc&exp=1&sig=x",
            403,
            "https://vimeo.com/"
        )
        assertTrue(error is DownloadHttpErrors.PermanentDownloadException)
    }

    @Test
    fun `transient Vimeo failures are still retried`() {
        listOf(408, 429, 500, 502, 503).forEach { code ->
            val error = DownloadHttpErrors.exceptionFor("https://player.vimeo.com/x.mp4", code)
            assertFalse(
                "HTTP $code should stay retryable",
                error is DownloadHttpErrors.PermanentDownloadException
            )
        }
    }

    @Test
    fun `other platforms keep the existing retry behaviour`() {
        val error = DownloadHttpErrors.exceptionFor("https://cdn.example.com/clip.mp4", 403)
        assertFalse(error is DownloadHttpErrors.PermanentDownloadException)
        assertEquals("HTTP 403", error.message)
    }
}
