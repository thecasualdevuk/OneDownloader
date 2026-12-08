package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.MediaType
import io.github.thecasualdevuk.onedownloader.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CobaltResultMapperTest {

    private val videoUrl = "https://x.com/someone/status/1580000000000000000"

    @Test
    fun `maps a single video and uses the post id when no owner was resolved`() {
        val items = listOf(
            CobaltMedia(
                url = "https://cobalt-backend.canine.tools/tunnel?id=1",
                thumbUrl = "https://pbs.twimg.com/thumb.jpg",
                isVideo = true,
                fileName = "clip.mp4"
            )
        )

        val media = CobaltResultMapper.toMediaItems(items, videoUrl)

        val item = media.single()
        assertEquals(MediaType.VIDEO, item.type)
        assertEquals("1580000000000000000", item.ownerHandle)
        assertEquals("mp4", item.extension)
        assertTrue(item.id.startsWith("1580000000000000000"))
        assertEquals("https://pbs.twimg.com/thumb.jpg", item.previewUrl)
    }

    @Test
    fun `a resolved owner replaces the post id as the handle`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://vimeo.com/22439234",
            Platform.VIMEO,
            OwnerResolver.Owner("TSO Photography", isAccount = true)
        ).single()

        assertEquals("TSO Photography", item.ownerHandle)
        assertTrue(item.id.startsWith("22439234"))
    }

    @Test
    fun `maps multiple photos to a carousel`() {
        val items = listOf(
            CobaltMedia("https://pbs.twimg.com/media/1.jpg", null, false, null),
            CobaltMedia("https://pbs.twimg.com/media/2.jpg", null, false, null)
        )

        val media = CobaltResultMapper.toMediaItems(
            items,
            "https://twitter.com/another/status/123456"
        )

        assertEquals(2, media.size)
        assertTrue(media.all { it.type == MediaType.CAROUSEL })
        assertTrue(media.all { it.extension == "jpg" })
        assertEquals("123456", media.first().ownerHandle)
    }

    @Test
    fun `maps a lone image to an image item`() {
        val items = listOf(
            CobaltMedia("https://pbs.twimg.com/media/only.jpg", null, false, null)
        )

        val media = CobaltResultMapper.toMediaItems(items, videoUrl).single()
        assertEquals(MediaType.IMAGE, media.type)
        assertEquals("jpg", media.extension)
        assertEquals("https://pbs.twimg.com/media/only.jpg", media.previewUrl)
    }

    @Test
    fun `falls back to a neutral handle when the link is opaque`() {
        val items = listOf(
            CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4")
        )

        val media = CobaltResultMapper.toMediaItems(items, "https://example.com/status/9").single()
        assertEquals("media", media.ownerHandle)
    }

    @Test
    fun `uses the filename extension when the url has none`() {
        val items = listOf(
            CobaltMedia("https://cdn.example/no-extension", null, true, "movie.webm")
        )

        val media = CobaltResultMapper.toMediaItems(items, videoUrl).single()
        assertEquals("webm", media.extension)
        assertEquals(MediaType.VIDEO, media.type)
    }

    @Test
    fun `reads the id from a snapchat spotlight link`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://www.snapchat.com/spotlight/W7_EDlXWTth",
            Platform.SNAPCHAT
        ).single()

        assertEquals("W7_EDlXWTth", item.ownerHandle)
        assertTrue(item.id.startsWith("W7_EDlXWTth"))
    }

    @Test
    fun `reads the id from a facebook watch link`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://www.facebook.com/watch/?v=1234567890",
            Platform.FACEBOOK
        ).single()

        assertEquals("1234567890", item.ownerHandle)
        assertTrue(item.id.startsWith("1234567890"))
    }

    @Test
    fun `reads the id from a fb watch link`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://fb.watch/abcDEF/",
            Platform.FACEBOOK
        ).single()

        assertEquals("abcDEF", item.ownerHandle)
        assertTrue(item.id.startsWith("abcDEF"))
    }

    @Test
    fun `reads the post id from a reddit link`() {
        val items = listOf(CobaltMedia("https://cdn.example/pic.jpg", null, false, "pic.jpg"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://www.reddit.com/r/pics/comments/abc123/a_title/",
            Platform.REDDIT
        ).single()

        assertEquals("abc123", item.ownerHandle)
        assertTrue(item.id.startsWith("abc123"))
    }

    @Test
    fun `reads the id from a redd it short link`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://redd.it/abc123",
            Platform.REDDIT
        ).single()

        assertEquals("abc123", item.ownerHandle)
        assertTrue(item.id.startsWith("abc123"))
    }

    @Test
    fun `reads the id from a pinterest pin link`() {
        val items = listOf(CobaltMedia("https://cdn.example/pic.jpg", null, false, "pic.jpg"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://www.pinterest.com/pin/1234567890/",
            Platform.PINTEREST
        ).single()

        assertEquals("1234567890", item.ownerHandle)
        assertTrue(item.id.startsWith("1234567890"))
    }

    @Test
    fun `reads the id from a pin it short link`() {
        val items = listOf(CobaltMedia("https://cdn.example/pic.jpg", null, false, "pic.jpg"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://pin.it/abcDEF",
            Platform.PINTEREST
        ).single()

        assertEquals("abcDEF", item.ownerHandle)
        assertTrue(item.id.startsWith("abcDEF"))
    }

    @Test
    fun `reads the id from a bluesky post link`() {
        val items = listOf(CobaltMedia("https://cdn.example/pic.jpg", null, false, "pic.jpg"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://bsky.app/profile/someone.bsky.social/post/3kabc",
            Platform.BLUESKY
        ).single()

        assertEquals("3kabc", item.ownerHandle)
        assertTrue(item.id.startsWith("3kabc"))
    }

    @Test
    fun `derives a youtube thumbnail when the result has none`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            Platform.YOUTUBE
        ).single()

        assertEquals("dQw4w9WgXcQ", item.ownerHandle)
        assertTrue(item.id.startsWith("dQw4w9WgXcQ"))
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", item.previewUrl)
    }

    @Test
    fun `keeps a youtube thumbnail supplied by the service`() {
        val items = listOf(
            CobaltMedia("https://cdn.example/clip.mp4", "https://i.ytimg.com/vi/x/maxres.jpg", true, null)
        )

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://youtu.be/dQw4w9WgXcQ",
            Platform.YOUTUBE
        ).single()

        assertEquals("https://i.ytimg.com/vi/x/maxres.jpg", item.previewUrl)
    }

    @Test
    fun `reads the id from a vimeo link`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://vimeo.com/76979871",
            Platform.VIMEO
        ).single()

        assertEquals("76979871", item.ownerHandle)
        assertTrue(item.id.startsWith("76979871"))
    }

    @Test
    fun `reads the clip id from a twitch clip link`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://www.twitch.tv/someone/clip/AbCdEf",
            Platform.TWITCH
        ).single()

        assertEquals("AbCdEf", item.ownerHandle)
        assertTrue(item.id.startsWith("AbCdEf"))
    }

    @Test
    fun `reads the clip id from a clips twitch link`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://clips.twitch.tv/AbCdEf",
            Platform.TWITCH
        ).single()

        assertEquals("AbCdEf", item.ownerHandle)
        assertTrue(item.id.startsWith("AbCdEf"))
    }

    @Test
    fun `reads the post id from a tumblr link`() {
        val items = listOf(CobaltMedia("https://cdn.example/pic.jpg", null, false, "pic.jpg"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://someone.tumblr.com/post/123456/title",
            Platform.TUMBLR
        ).single()

        assertEquals("123456", item.ownerHandle)
        assertTrue(item.id.startsWith("123456"))
    }

    @Test
    fun `reads the id from a dailymotion link`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://www.dailymotion.com/video/x8abc12",
            Platform.DAILYMOTION
        ).single()

        assertEquals("x8abc12", item.ownerHandle)
        assertTrue(item.id.startsWith("x8abc12"))
    }

    @Test
    fun `reads the id from a dai ly short link`() {
        val items = listOf(CobaltMedia("https://cdn.example/clip.mp4", null, true, "clip.mp4"))

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://dai.ly/x8abc12",
            Platform.DAILYMOTION
        ).single()

        assertTrue(item.id.startsWith("x8abc12"))
    }

    @Test
    fun `carries the audio tunnel of a merge through to the media item`() {
        val items = listOf(
            CobaltMedia(
                url = "https://cobalt-api.meowing.de/tunnel?id=video",
                thumbUrl = null,
                isVideo = true,
                fileName = "clip.mp4",
                audioUrl = "https://cobalt-api.meowing.de/tunnel?id=audio",
                processing = "merge"
            )
        )

        val item = CobaltResultMapper.toMediaItems(
            items,
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            Platform.YOUTUBE
        ).single()

        assertEquals("https://cobalt-api.meowing.de/tunnel?id=audio", item.audioUrl)
        assertEquals("mp4", item.extension)
    }
}
