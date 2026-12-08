package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.model.Platform
import io.github.thecasualdevuk.onedownloader.network.CobaltException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CobaltErrorMapperTest {

    private val youtube = CobaltPlatformProfiles.require(Platform.YOUTUBE)
    private val tumblr = CobaltPlatformProfiles.require(Platform.TUMBLR)
    private val vimeo = CobaltPlatformProfiles.require(Platform.VIMEO)

    @Test
    fun `youtube bot check is not worded as a private video`() {
        val message = CobaltErrorMapper.message(
            "YouTube",
            youtube,
            CobaltException(
                "The download service failed (error.api.youtube.login).",
                code = "error.api.youtube.login"
            )
        )

        assertTrue(message.contains("bot check", ignoreCase = true))
        assertFalse(message.contains("private", ignoreCase = true))
    }

    @Test
    fun `a real private video keeps the platform wording`() {
        val message = CobaltErrorMapper.message(
            "YouTube",
            youtube,
            CobaltException(
                "This video is private.",
                code = "error.api.content.video.private"
            )
        )

        assertEquals(youtube.privateMessage, message)
    }

    @Test
    fun `an unsupported post type uses the platform message`() {
        val message = CobaltErrorMapper.message(
            "Tumblr",
            tumblr,
            CobaltException(
                "This link isn't supported by the download service.",
                code = "error.api.link.unsupported"
            )
        )

        assertEquals(tumblr.unsupportedMessage, message)
    }

    @Test
    fun `an empty result uses the platform empty message`() {
        val message = CobaltErrorMapper.message(
            "Tumblr",
            tumblr,
            CobaltException(
                "No downloadable media was found in this post.",
                code = "error.api.fetch.empty"
            )
        )

        assertEquals(tumblr.emptyMessage, message)
    }

    @Test
    fun `a plain connection failure mentions the platform`() {
        val message = CobaltErrorMapper.message(
            "YouTube",
            youtube,
            IllegalArgumentException(
                "Couldn't reach the download service. Check your internet connection."
            )
        )

        assertTrue(message.contains("YouTube"))
        assertTrue(message.contains("connection", ignoreCase = true))
    }

    @Test
    fun `a Vimeo empty result names the causes cobalt collapses into one code`() {
        val message = CobaltErrorMapper.message(
            "Vimeo",
            vimeo,
            CobaltException(
                "The download service returned no media.",
                code = "error.api.fetch.empty"
            )
        )

        assertEquals(vimeo.emptyMessage, message)
        // Cobalt reports removed, private/password and region-restricted videos the same way.
        assertTrue(message.contains("removed"))
        assertTrue(message.contains("password"))
        assertTrue(message.contains("region"))
    }

    @Test
    fun `a Vimeo fetch failure is worded for a video, not a post`() {
        val message = CobaltErrorMapper.message(
            "Vimeo",
            vimeo,
            CobaltException(
                "The download service had a problem fetching this post.",
                code = "error.api.fetch.fail"
            )
        )

        assertEquals(vimeo.fallbackMessage, message)
        assertTrue(message.contains("Vimeo"))
        assertFalse(message.contains("post", ignoreCase = true))
    }

    @Test
    fun `a Vimeo region block is reported as a region block`() {
        val message = CobaltErrorMapper.message(
            "Vimeo",
            vimeo,
            CobaltException(
                "This video is blocked in the download service's region.",
                code = "error.api.content.video.region"
            )
        )

        assertTrue(message.contains("region"))
    }
}
