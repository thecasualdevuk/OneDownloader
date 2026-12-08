package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FastDlResultParserTest {

    private fun scraped(
        href: String,
        fileName: String? = null,
        video: Boolean = false
    ) = ScrapedMedia(
        downloadUrl = href,
        thumbUrl = null,
        isVideo = video,
        fileName = fileName
    )

    @Test
    fun `uses author when the shared link has no username`() {
        val items = FastDlResultParser.toMediaItems(
            items = listOf(scraped("https://media.fastdl.app/get?uri=x&filename=photo.jpg")),
            sourceUrl = "https://www.instagram.com/p/DgNSkzzDZLo/?hl=en",
            author = "heejin"
        )

        val item = items.single()
        assertEquals("heejin", item.ownerHandle)
        assertEquals("DgNSkzzDZLo_0", item.id)
        assertEquals(MediaType.IMAGE, item.type)
        assertEquals("jpg", item.extension)
    }

    @Test
    fun `username in the link wins over the author hint`() {
        val items = FastDlResultParser.toMediaItems(
            items = listOf(scraped("https://media.fastdl.app/get?uri=x&filename=photo.jpg")),
            sourceUrl = "https://www.instagram.com/someone/p/DgNSkzzDZLo/",
            author = "heejin"
        )

        assertEquals("someone", items.single().ownerHandle)
    }

    @Test
    fun `strips a leading at sign from the author hint`() {
        val items = FastDlResultParser.toMediaItems(
            items = listOf(scraped("https://media.fastdl.app/get?uri=x&filename=photo.jpg")),
            sourceUrl = "https://www.instagram.com/p/DgNSkzzDZLo/",
            author = "@heejin"
        )

        assertEquals("heejin", items.single().ownerHandle)
    }

    @Test
    fun `falls back to instagram when no author is available`() {
        val items = FastDlResultParser.toMediaItems(
            items = listOf(scraped("https://media.fastdl.app/get?uri=x&filename=photo.jpg")),
            sourceUrl = "https://www.instagram.com/p/DgNSkzzDZLo/",
            author = null
        )

        assertEquals("instagram", items.single().ownerHandle)
    }

    @Test
    fun `reads the extension from the embedded uri when filename is absent`() {
        val href = "https://media.fastdl.app/get?__sig=x&uri=" +
            "https%3A%2F%2Fcdn.example%2Fv%2Fclip.MP4%3Fstp%3Dabc"

        val items = FastDlResultParser.toMediaItems(
            items = listOf(scraped(href)),
            sourceUrl = "https://www.instagram.com/reel/Derh87lNGRd/",
            author = "heejin"
        )

        assertEquals("mp4", items.single().extension)
        assertEquals(MediaType.REEL, items.single().type)
    }

    @Test
    fun `marks multiple images as a carousel`() {
        val items = FastDlResultParser.toMediaItems(
            items = listOf(
                scraped("https://media.fastdl.app/get?uri=x&filename=a.jpg"),
                scraped("https://media.fastdl.app/get?uri=y&filename=b.jpg")
            ),
            sourceUrl = "https://www.instagram.com/p/Decol48CTTC/",
            author = "heejin"
        )

        assertTrue(items.all { it.type == MediaType.CAROUSEL })
        assertEquals("heejin", items.first().ownerHandle)
    }

    @Test
    fun `keeps the username from a story link`() {
        val items = FastDlResultParser.toMediaItems(
            items = listOf(scraped("https://media.fastdl.app/get?uri=x&filename=story.jpg")),
            sourceUrl = "https://www.instagram.com/stories/heejin/123456789/",
            author = "someone_else"
        )

        assertEquals(MediaType.STORY, items.single().type)
        assertEquals("heejin", items.single().ownerHandle)
    }

    @Test
    fun `detects video items without a url extension`() {
        val items = FastDlResultParser.toMediaItems(
            items = listOf(scraped("https://media.fastdl.app/get?uri=x", video = true)),
            sourceUrl = "https://www.instagram.com/p/DgNSkzzDZLo/",
            author = "heejin"
        )

        assertEquals(MediaType.VIDEO, items.single().type)
        assertEquals("mp4", items.single().extension)
    }

    @Test
    fun `keeps all twenty carousel items`() {
        val scrapedItems = (1..20).map { index ->
            scraped("https://media.fastdl.app/get?uri=$index&filename=photo$index.jpg")
        }

        val items = FastDlResultParser.toMediaItems(
            items = scrapedItems,
            sourceUrl = "https://www.instagram.com/p/DgQKve0AnM7/",
            author = "heejin"
        )

        assertEquals(20, items.size)
        assertEquals((0 until 20).toList(), items.map { it.index })
        assertEquals((0 until 20).map { "DgQKve0AnM7_$it" }, items.map { it.id })
        assertEquals(20, items.map { it.downloadUrl }.distinct().size)
        assertTrue(items.all { it.type == MediaType.CAROUSEL })
        assertEquals("heejin", items.first().ownerHandle)
    }

    @Test
    fun `profile URL uses username for id and handle`() {
        val items = FastDlResultParser.toMediaItems(
            items = listOf(scraped("https://media.fastdl.app/get?uri=x&filename=profile.jpg")),
            sourceUrl = "https://www.instagram.com/loonatheworld_ig/",
            author = "fallback"
        )

        val item = items.single()
        assertEquals("loonatheworld_ig", item.ownerHandle)
        assertEquals("profile_loonatheworld_ig_0", item.id)
        assertEquals(MediaType.IMAGE, item.type)
        assertEquals("jpg", item.extension)
    }

    @Test
    fun `profile URL with query params uses username`() {
        val items = FastDlResultParser.toMediaItems(
            items = listOf(scraped("https://media.fastdl.app/get?uri=x&filename=profile.jpg")),
            sourceUrl = "https://www.instagram.com/loonatheworld_ig/?hl=en",
            author = "fallback"
        )

        assertEquals("loonatheworld_ig", items.single().ownerHandle)
        assertEquals("profile_loonatheworld_ig_0", items.single().id)
    }
}
