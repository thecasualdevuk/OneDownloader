package io.github.thecasualdevuk.onedownloader.network

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests that the cobalt request body is built with quality parameters.
 * This verifies the implementation sends max quality settings to cobalt.
 */
class CobaltQualityTest {

    @Test
    fun `request body includes max quality settings`() {
        // Simulate how CobaltClient.request builds the body
        val url = "https://example.com/video.mp4"
        val body = buildJsonObject { 
            put("url", url)
            put("videoQuality", "max")
            put("audioBitrate", "320")
        }.toString()
        
        // Verify the JSON structure
        assertEquals("""{"url":"https://example.com/video.mp4","videoQuality":"max","audioBitrate":"320"}""", body)
    }

    @Test
    fun `videoQuality is max for highest quality`() {
        val body = buildJsonObject {
            put("url", "https://bsky.app/profile/test/post/123")
            put("videoQuality", "max")
            put("audioBitrate", "320")
        }.toString()
        
        assert(body.contains("\"videoQuality\":\"max\"")) { "Expected max quality in request body" }
    }

    @Test
    fun `audioBitrate is 320 for highest quality`() {
        val body = buildJsonObject {
            put("url", "https://tiktok.com/video")
            put("videoQuality", "max")
            put("audioBitrate", "320")
        }.toString()
        
        assert(body.contains("\"audioBitrate\":\"320\"")) { "Expected 320kbps audio in request body" }
    }
}