package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The link-parsing half of [OwnerResolver]. The oEmbed request itself is not
 * covered here (no network in JVM tests), only its parsing and the fallback
 * rules, which is where the filename bugs lived.
 */
class OwnerResolverTest {

    @Test
    fun `reads a youtube handle from the channel forms`() {
        assertEquals(
            "mkbhd",
            OwnerResolver.accountFromUrl("https://www.youtube.com/@mkbhd", Platform.YOUTUBE)
        )
        assertEquals(
            "mkbhd",
            OwnerResolver.accountFromUrl("https://www.youtube.com/@mkbhd/videos", Platform.YOUTUBE)
        )
        assertEquals(
            "mkbhd",
            OwnerResolver.accountFromUrl("https://youtube.com/c/mkbhd", Platform.YOUTUBE)
        )
        assertEquals(
            "mkbhd",
            OwnerResolver.accountFromUrl("https://youtube.com/user/mkbhd", Platform.YOUTUBE)
        )
        assertEquals(
            "UCBJycsmduvYEL83R_U4JriQ",
            OwnerResolver.accountFromUrl(
                "https://www.youtube.com/channel/UCBJycsmduvYEL83R_U4JriQ",
                Platform.YOUTUBE
            )
        )
        // A bare watch link carries no account; oEmbed handles those.
        assertNull(
            OwnerResolver.accountFromUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ", Platform.YOUTUBE)
        )
    }

    @Test
    fun `reads reddit communities and user profiles`() {
        assertEquals(
            "pics",
            OwnerResolver.accountFromUrl(
                "https://www.reddit.com/r/pics/comments/abc123/title/",
                Platform.REDDIT
            )
        )
        assertEquals(
            "someuser",
            OwnerResolver.accountFromUrl(
                "https://www.reddit.com/user/someuser/comments/abc123/title/",
                Platform.REDDIT
            )
        )
        assertEquals(
            "someuser",
            OwnerResolver.accountFromUrl("https://www.reddit.com/u/someuser/", Platform.REDDIT)
        )
        assertNull(OwnerResolver.accountFromUrl("https://redd.it/abc123", Platform.REDDIT))
    }

    @Test
    fun `reads a tumblr blog and ignores the www host`() {
        assertEquals(
            "someone",
            OwnerResolver.accountFromUrl("https://someone.tumblr.com/post/123456", Platform.TUMBLR)
        )
        assertNull(
            OwnerResolver.accountFromUrl("https://www.tumblr.com/someone/123456", Platform.TUMBLR)
        )
    }

    @Test
    fun `reads a twitch channel but not a clips host`() {
        assertEquals(
            "somechannel",
            OwnerResolver.accountFromUrl(
                "https://www.twitch.tv/somechannel/clip/AbCdEf",
                Platform.TWITCH
            )
        )
        assertNull(
            OwnerResolver.accountFromUrl("https://clips.twitch.tv/AbCdEf", Platform.TWITCH)
        )
    }

    @Test
    fun `reads a facebook username and rejects route segments`() {
        assertEquals(
            "someuser",
            OwnerResolver.accountFromUrl(
                "https://www.facebook.com/someuser/videos/1234567890/",
                Platform.FACEBOOK
            )
        )
        assertNull(
            OwnerResolver.accountFromUrl(
                "https://www.facebook.com/watch/?v=1234567890",
                Platform.FACEBOOK
            )
        )
    }

    @Test
    fun `reads dailymotion and vimeo channel names`() {
        assertEquals(
            "somechannel",
            OwnerResolver.accountFromUrl(
                "https://www.dailymotion.com/somechannel/video/x8abc12",
                Platform.DAILYMOTION
            )
        )
        assertEquals(
            "staffpicks",
            OwnerResolver.accountFromUrl("https://vimeo.com/channels/staffpicks/123456", Platform.VIMEO)
        )
        assertNull(OwnerResolver.accountFromUrl("https://vimeo.com/22439234", Platform.VIMEO))
    }

    @Test
    fun `pinterest and snapchat links provide no account`() {
        assertNull(
            OwnerResolver.accountFromUrl("https://www.pinterest.com/pin/1234567890/", Platform.PINTEREST)
        )
        assertNull(
            OwnerResolver.accountFromUrl("https://www.snapchat.com/spotlight/W7_EDlXWTth", Platform.SNAPCHAT)
        )
    }

    @Test
    fun `post ids are read per platform with a neutral fallback`() {
        assertEquals(
            "dQw4w9WgXcQ",
            OwnerResolver.postId("https://youtu.be/dQw4w9WgXcQ", Platform.YOUTUBE)
        )
        assertEquals(
            "22439234",
            OwnerResolver.postId("https://vimeo.com/22439234", Platform.VIMEO)
        )
        assertEquals(
            "840343611750273681",
            OwnerResolver.postId("https://uk.pinterest.com/pin/840343611750273681/", Platform.PINTEREST)
        )
        assertEquals(
            "abc123",
            OwnerResolver.postId("https://redd.it/abc123", Platform.REDDIT)
        )
        assertEquals(
            "x8abc12",
            OwnerResolver.postId("https://dai.ly/x8abc12", Platform.DAILYMOTION)
        )
        assertEquals(
            "media",
            OwnerResolver.postId("https://example.com/nothing-here", Platform.VIMEO)
        )
    }

    @Test
    fun `reads author_name from an oembed payload`() {
        assertEquals("Blender", OwnerResolver.authorName("""{"author_name":"Blender"}"""))
        assertEquals(
            "TSO Photography",
            OwnerResolver.authorName(
                """{"title":"The Mountain","author_name":"TSO Photography","type":"video"}"""
            )
        )
        assertNull(OwnerResolver.authorName("""{"title":"no author"}"""))
        assertNull(OwnerResolver.authorName("not json"))
        assertNull(OwnerResolver.authorName(null))
    }

    @Test
    fun `rejects names that would sanitise to nothing and caps the length`() {
        assertNull(OwnerResolver.usableName(""))
        assertNull(OwnerResolver.usableName(null))
        assertNull(OwnerResolver.usableName("꧁꧂"))
        assertNull(OwnerResolver.usableName("😀😀"))
        // Letters from any script count, not just Latin.
        assertEquals("팝콘매거진", OwnerResolver.usableName("팝콘매거진"))
        assertEquals("꧁𓊈R O B Y𓊉꧂", OwnerResolver.usableName("꧁𓊈R O B Y𓊉꧂"))
        assertEquals("TSO Photography", OwnerResolver.usableName("  TSO Photography  "))
        assertEquals(
            "abcdefghijklmnopqrstuvwx",
            OwnerResolver.usableName("abcdefghijklmnopqrstuvwxyz0123456789")
        )
    }

    @Test
    fun `decodes a percent-encoded handle from the link`() {
        assertEquals(
            "팝콘매거진",
            OwnerResolver.accountFromUrl(
                "https://www.youtube.com/@%ED%8C%9D%EC%BD%98%EB%A7%A4%EA%B1%B0%EC%A7%84",
                Platform.YOUTUBE
            )
        )
        // An undecodable segment is used as-is instead of throwing.
        assertEquals(
            "%E0%A4%A",
            OwnerResolver.accountFromUrl("https://youtube.com/@%E0%A4%A", Platform.YOUTUBE)
        )
    }

    @Test
    fun `only the platforms with a public oembed endpoint get one`() {
        val url = "https://vimeo.com/22439234"
        listOf(
            Platform.YOUTUBE,
            Platform.VIMEO,
            Platform.DAILYMOTION,
            Platform.PINTEREST,
            Platform.REDDIT
        ).forEach { platform ->
            val endpoint = OwnerResolver.oEmbedEndpoint(url, platform)
            assertTrue("$platform should have an oEmbed endpoint", endpoint != null)
            assertTrue(endpoint!!.contains("url="))
        }
        listOf(
            Platform.TWITCH,
            Platform.FACEBOOK,
            Platform.SNAPCHAT,
            Platform.TUMBLR
        ).forEach { platform ->
            assertNull("$platform has no usable oEmbed", OwnerResolver.oEmbedEndpoint(url, platform))
        }
    }
}
