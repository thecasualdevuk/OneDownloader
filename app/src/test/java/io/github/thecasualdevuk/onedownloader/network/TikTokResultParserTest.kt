package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokResultParserTest {

    private fun scraped(
        href: String,
        thumb: String? = null,
        video: Boolean = false,
        fileName: String? = null
    ) = ScrapedMedia(
        downloadUrl = href,
        thumbUrl = thumb,
        isVideo = video,
        fileName = fileName
    )

    @Test
    fun `maps a video post to one video item`() {
        val items = TikTokResultParser.toMediaItems(
            items = listOf(
                scraped(
                    href = "https://d.rapidcdn.app/v2?token=abc&dl=1",
                    thumb = "https://cdn.example/thumb.jpeg",
                    video = true
                )
            ),
            sourceUrl = "https://www.tiktok.com/@scout2015/video/6718335390845095173",
            author = "scout2015"
        )

        val item = items.single()
        assertEquals("scout2015", item.ownerHandle)
        assertEquals("6718335390845095173_0", item.id)
        assertEquals(MediaType.VIDEO, item.type)
        assertEquals("mp4", item.extension)
        assertEquals("https://cdn.example/thumb.jpeg", item.previewUrl)
    }

    @Test
    fun `maps a photo post to a carousel of images`() {
        val items = TikTokResultParser.toMediaItems(
            items = listOf(
                scraped("https://cdn.example/slide-1.jpeg?x=1", "https://cdn.example/slide-1.jpeg?x=1"),
                scraped("https://cdn.example/slide-2.jpeg?x=2", "https://cdn.example/slide-2.jpeg?x=2")
            ),
            sourceUrl = "https://www.tiktok.com/@user9474560203227/photo/7654129500443217170",
            author = "user9474560203227"
        )

        assertEquals(2, items.size)
        assertTrue(items.all { it.type == MediaType.CAROUSEL })
        assertEquals(listOf("jpeg", "jpeg"), items.map { it.extension })
        assertEquals(
            listOf("7654129500443217170_0", "7654129500443217170_1"),
            items.map { it.id }
        )
    }

    @Test
    fun `single photo stays an image`() {
        val items = TikTokResultParser.toMediaItems(
            items = listOf(scraped("https://cdn.example/slide.jpeg")),
            sourceUrl = "https://www.tiktok.com/@someone/photo/7654129500443217170",
            author = "someone"
        )

        assertEquals(MediaType.IMAGE, items.single().type)
        assertEquals("jpeg", items.single().extension)
    }

    @Test
    fun `handle in the link wins over the author hint`() {
        val items = TikTokResultParser.toMediaItems(
            items = listOf(scraped("https://cdn.example/a.jpg")),
            sourceUrl = "https://www.tiktok.com/@linkuser/video/123",
            author = "authoruser"
        )

        assertEquals("linkuser", items.single().ownerHandle)
    }

    @Test
    fun `strips a leading at sign from the author hint`() {
        val items = TikTokResultParser.toMediaItems(
            items = listOf(scraped("https://cdn.example/a.jpg")),
            sourceUrl = "https://vm.tiktok.com/ZYNq6rjqb/",
            author = "@fallback"
        )

        assertEquals("fallback", items.single().ownerHandle)
    }

    @Test
    fun `short link uses the code as id`() {
        val items = TikTokResultParser.toMediaItems(
            items = listOf(scraped("https://d.rapidcdn.app/v2?token=abc", video = true)),
            sourceUrl = "https://vm.tiktok.com/ZYNq6rjqb/",
            author = "someone"
        )

        assertEquals("ZYNq6rjqb_0", items.single().id)
    }

    @Test
    fun `detects an image extension from the url`() {
        val items = TikTokResultParser.toMediaItems(
            items = listOf(scraped("https://cdn.example/path/pic.png?x=1")),
            sourceUrl = "https://www.tiktok.com/@someone/photo/123",
            author = "someone"
        )

        assertEquals("png", items.single().extension)
    }

    @Test
    fun `falls back to tiktok when no author is available`() {
        val items = TikTokResultParser.toMediaItems(
            items = listOf(scraped("https://cdn.example/a.jpg")),
            sourceUrl = "https://vm.tiktok.com/ZYNq6rjqb/",
            author = null
        )

        assertEquals("tiktok", items.single().ownerHandle)
    }
}
