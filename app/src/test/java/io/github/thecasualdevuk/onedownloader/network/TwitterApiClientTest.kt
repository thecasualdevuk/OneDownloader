package io.github.thecasualdevuk.onedownloader.network

import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TwitterApiClientTest {

    private val client = TwitterApiClient(
        OkHttpClient(),
        createJson()
    )

    @After
    fun tearDown() {
        // Reset logger after each test
        TwitterApiLogger.setMockHandler(null)
    }

    @Test
    fun `extracts tweet id from x and twitter links`() {
        assertEquals(
            "1580000000000000000",
            client.extractTweetId("https://x.com/someone/status/1580000000000000000?s=20")
        )
        assertEquals(
            "1580000000001",
            client.extractTweetId("https://twitter.com/someone/status/1580000000001")
        )
        assertEquals(
            "1580000000002",
            client.extractTweetId("https://mobile.twitter.com/someone/status/1580000000002")
        )
    }

    @Test
    fun `returns null for a non tweet link`() {
        assertEquals(null, client.extractTweetId("https://x.com/someone"))
    }

    @Test
    fun `parses photos and videos from syndication payload`() {
        TwitterApiLogger.setMockHandler { tag, message -> /* no-op in tests */ }
        val body = """
            {
              "__typename": "Tweet",
              "id_str": "123",
              "user": { "screen_name": "NASA" },
              "mediaDetails": [
                {
                  "id_str": "m1",
                  "type": "photo",
                  "media_url_https": "https://pbs.twimg.com/media/ABC.jpg",
                  "original_info": { "width": 1200, "height": 800 }
                },
                {
                  "id_str": "m2",
                  "type": "video",
                  "media_url_https": "https://pbs.twimg.com/thumb.jpg",
                  "original_info": { "width": 1280, "height": 720 },
                  "video_info": {
                    "variants": [
                      { "content_type": "application/x-mpegURL", "url": "https://video.twimg.com/x.m3u8" },
                      { "bitrate": 832000, "content_type": "video/mp4", "url": "https://video.twimg.com/x-720.mp4" },
                      { "bitrate": 2176000, "content_type": "video/mp4", "url": "https://video.twimg.com/x-1080.mp4" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val result = client.parseSyndication(body)

        assertEquals("NASA", result.username)
        assertEquals(2, result.media.size)
        assertEquals("photo", result.media[0].type)
        assertEquals("https://pbs.twimg.com/media/ABC.jpg?format=jpg&name=orig", result.media[0].downloadUrl)
        assertEquals("video", result.media[1].type)
        assertEquals("https://video.twimg.com/x-1080.mp4", result.media[1].downloadUrl)
    }

    @Test
    fun `falls back to summary photos when media details are absent`() {
        TwitterApiLogger.setMockHandler { tag, message -> /* no-op in tests */ }
        val body = """
            {
              "__typename": "Tweet",
              "user": { "screen_name": "jack" },
              "photos": [
                { "url": "https://pbs.twimg.com/media/ONE.jpg", "width": 100, "height": 100 }
              ]
            }
        """.trimIndent()

        val result = client.parseSyndication(body)

        assertEquals(1, result.media.size)
        assertTrue(result.media[0].downloadUrl.startsWith("https://pbs.twimg.com/media/ONE.jpg"))
    }

    @Test
    fun `tombstone payload throws instead of returning empty media`() {
        TwitterApiLogger.setMockHandler { tag, message -> /* no-op in tests */ }
        val body = """{ "__typename": "TweetTombstone" }"""
        assertThrows(TwitterApiException::class.java) {
            client.parseSyndication(body)
        }
    }

    @Test
    fun `originalPhotoUrl adds transformation for jpg images`() {
        TwitterApiLogger.setMockHandler { tag, message -> /* no-op in tests */ }
        assertEquals("https://pbs.twimg.com/media/ABC.jpg?format=jpg&name=orig", client.originalPhotoUrl("https://pbs.twimg.com/media/ABC.jpg"))
    }

    @Test
    fun `originalPhotoUrl leaves png images unchanged`() {
        TwitterApiLogger.setMockHandler { tag, message -> /* no-op in tests */ }
        assertEquals("https://pbs.twimg.com/media/HYn0FcXXAAAaWTU.png", client.originalPhotoUrl("https://pbs.twimg.com/media/HYn0FcXXAAAaWTU.png"))
    }
}