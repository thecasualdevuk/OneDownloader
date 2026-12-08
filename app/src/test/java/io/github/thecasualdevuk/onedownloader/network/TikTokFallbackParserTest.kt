package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokFallbackParserTest {

    private val sourceUrl = "https://www.tiktok.com/@scout2015/video/6718335390845095173"

    @Test
    fun `parses a video response`() {
        val body = """
            {"code":0,"msg":"success","data":{
              "id":"6718335390845095173",
              "play":"https://cdn.example/video.mp4",
              "cover":"https://cdn.example/cover.jpg",
              "author":{"unique_id":"scout2015"}
            }}
        """.trimIndent()

        val result = TikTokFallbackParser.parse(body, sourceUrl)

        val item = result.items.single()
        assertEquals("https://cdn.example/video.mp4", item.downloadUrl)
        assertEquals("https://cdn.example/cover.jpg", item.thumbUrl)
        assertTrue(item.isVideo)
        assertEquals("scout2015", result.author)
        assertEquals(sourceUrl, result.sourceUrl)
    }

    @Test
    fun `parses a photo carousel into individual images`() {
        val body = """
            {"code":0,"msg":"success","data":{
              "id":"999",
              "images":["https://cdn.example/1.jpeg","https://cdn.example/2.jpeg"],
              "author":{"unique_id":"someone"}
            }}
        """.trimIndent()

        val result = TikTokFallbackParser.parse(body, sourceUrl)

        assertEquals(2, result.items.size)
        assertTrue(result.items.all { !it.isVideo })
        assertEquals(
            listOf("https://cdn.example/1.jpeg", "https://cdn.example/2.jpeg"),
            result.items.map { it.downloadUrl }
        )
        assertEquals("someone", result.author)
    }

    @Test
    fun `prefixes a relative play url with the service host`() {
        val body = """
            {"code":0,"msg":"success","data":{
              "id":"1",
              "play":"/video/abc.mp4",
              "author":{"unique_id":"x"}
            }}
        """.trimIndent()

        val result = TikTokFallbackParser.parse(body, sourceUrl)
        assertEquals("https://www.tikwm.com/video/abc.mp4", result.items.single().downloadUrl)
    }

    @Test
    fun `throws on a non-zero code`() {
        val body = """{"code":-1,"msg":"Free Api Limit: 1 request/second."}"""

        val error = assertThrows(TikTokFallbackException::class.java) {
            TikTokFallbackParser.parse(body, sourceUrl)
        }
        assertTrue(error.message!!.contains("Limit", ignoreCase = true))
    }

    @Test
    fun `throws when no media is present`() {
        val body = """{"code":0,"msg":"success","data":{"id":"1"}}"""

        assertThrows(TikTokFallbackException::class.java) {
            TikTokFallbackParser.parse(body, sourceUrl)
        }
    }

    @Test
    fun `falls back to the nickname when unique_id is missing`() {
        val body = """
            {"code":0,"msg":"success","data":{
              "id":"1",
              "play":"https://cdn.example/v.mp4",
              "author":{"nickname":"Scout & Suki"}
            }}
        """.trimIndent()

        val result = TikTokFallbackParser.parse(body, sourceUrl)
        assertEquals("Scout & Suki", result.author)
    }

    @Test
    fun `feeds the existing result parser for a video`() {
        val body = """
            {"code":0,"msg":"success","data":{
              "id":"1",
              "play":"https://cdn.example/v.mp4",
              "cover":"https://cdn.example/c.jpg",
              "author":{"unique_id":"scout2015"}
            }}
        """.trimIndent()

        val result = TikTokFallbackParser.parse(body, sourceUrl)
        val media = TikTokResultParser.toMediaItems(result.items, result.sourceUrl, result.author)

        val item = media.single()
        assertEquals(MediaType.VIDEO, item.type)
        assertEquals("scout2015", item.ownerHandle)
        assertEquals("mp4", item.extension)
    }

    @Test
    fun `feeds the existing result parser for a carousel`() {
        val body = """
            {"code":0,"msg":"success","data":{
              "id":"999",
              "images":["https://cdn.example/1.jpeg","https://cdn.example/2.jpeg"],
              "author":{"unique_id":"someone"}
            }}
        """.trimIndent()

        val result = TikTokFallbackParser.parse(body, sourceUrl)
        val media = TikTokResultParser.toMediaItems(result.items, result.sourceUrl, result.author)

        assertEquals(2, media.size)
        assertTrue(media.all { it.type == MediaType.CAROUSEL })
        assertTrue(media.all { it.extension == "jpeg" })
    }
}
