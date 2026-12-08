package io.github.thecasualdevuk.onedownloader.model

import io.github.thecasualdevuk.onedownloader.network.createJson
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramModelsTest {

    private val json = createJson()

    @Test
    fun `decodes a single photo without carousel or video fields`() {
        val body = """
            {
              "items": [
                {
                  "id": "111_222",
                  "pk": "111",
                  "media_type": 1,
                  "taken_at": 1795000000.0,
                  "user": {"username": "f1"},
                  "image_versions2": {
                    "candidates": [
                      {"width": 1080, "height": 1350, "url": "https://cdn.example/a.jpg"},
                      {"width": 640, "height": 800, "url": "https://cdn.example/a-small.jpg"}
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val info = json.decodeFromString<InstagramMediaInfo>(body)
        val item = info.items!!.single()

        assertEquals("f1", item.ownerHandle)
        assertEquals("https://cdn.example/a.jpg", item.bestImageUrl)
        assertNull(item.bestVideoUrl)
        assertNull(item.carousel_media)
        assertNull(item.video_versions)
        assertTrue(item.isImage)
    }

    @Test
    fun `decodes a reel with video versions only`() {
        val body = """
            {
              "items": [
                {
                  "id": "333_444",
                  "pk": "333",
                  "media_type": 2,
                  "user": {"username": "f1"},
                  "image_versions2": {"candidates": [{"width": 1080, "height": 1920, "url": "https://cdn.example/thumb.jpg"}]},
                  "video_versions": [
                    {"width": 720, "height": 1280, "url": "https://cdn.example/v720.mp4"},
                    {"width": 1080, "height": 1920, "url": "https://cdn.example/v1080.mp4"}
                  ]
                }
              ]
            }
        """.trimIndent()

        val item = json.decodeFromString<InstagramMediaInfo>(body).items!!.single()

        assertTrue(item.isVideo)
        assertEquals("https://cdn.example/v1080.mp4", item.bestVideoUrl)
        assertEquals(1080, item.bestVideoVersion?.width)
        assertEquals("https://cdn.example/thumb.jpg", item.bestImageUrl)
    }

    @Test
    fun `decodes a carousel with mixed children`() {
        val body = """
            {
              "items": [
                {
                  "id": "555_666",
                  "media_type": 8,
                  "user": {"username": "f1"},
                  "carousel_media": [
                    {"id": "555_1", "media_type": 1, "image_versions2": {"candidates": [{"width": 1080, "height": 1080, "url": "https://cdn.example/1.jpg"}]}},
                    {"id": "555_2", "media_type": 2, "image_versions2": {"candidates": [{"width": 1080, "height": 1920, "url": "https://cdn.example/2.jpg"}]}, "video_versions": [{"width": 1080, "height": 1920, "url": "https://cdn.example/2.mp4"}]}
                  ]
                }
              ]
            }
        """.trimIndent()

        val item = json.decodeFromString<InstagramMediaInfo>(body).items!!.single()

        assertTrue(item.isCarousel)
        assertEquals(2, item.carousel_media!!.size)
        assertTrue(item.carousel_media!![1].isVideo)
    }

    @Test
    fun `decodes a story reel wrapper`() {
        val body = """
            {
              "reels_media": [
                {
                  "user": {"username": "chuucandoit"},
                  "items": [
                    {"id": "777_1", "pk": "777", "media_type": 1, "image_versions2": {"candidates": [{"width": 720, "height": 1280, "url": "https://cdn.example/s.jpg"}]}}
                  ]
                }
              ]
            }
        """.trimIndent()

        val stories = json.decodeFromString<InstagramStories>(body)
        val reel = stories.reels_media!!.single()

        assertEquals("chuucandoit", reel.user?.username)
        assertEquals(1, reel.items!!.size)
    }

    @Test
    fun `decodes an empty media info`() {
        val info = json.decodeFromString<InstagramMediaInfo>("{}")
        assertNull(info.items)
    }
}
