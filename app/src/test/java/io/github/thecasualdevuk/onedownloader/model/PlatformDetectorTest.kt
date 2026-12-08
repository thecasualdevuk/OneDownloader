package io.github.thecasualdevuk.onedownloader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlatformDetectorTest {

    @Test
    fun `detects each supported platform by host`() {
        assertEquals(Platform.INSTAGRAM, PlatformDetector.detect("https://www.instagram.com/p/abc"))
        assertEquals(Platform.TWITTER_X, PlatformDetector.detect("https://x.com/user/status/1"))
        assertEquals(Platform.TWITTER_X, PlatformDetector.detect("https://twitter.com/user/status/1"))
        assertEquals(Platform.TIKTOK, PlatformDetector.detect("https://vm.tiktok.com/abc/"))
        assertEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://www.snapchat.com/spotlight/abc"))
        assertEquals(Platform.BLUESKY, PlatformDetector.detect("https://bsky.app/profile/u/post/1"))
        assertEquals(Platform.FACEBOOK, PlatformDetector.detect("https://www.facebook.com/watch/?v=123"))
        assertEquals(Platform.FACEBOOK, PlatformDetector.detect("https://fb.watch/abcDEF/"))
        assertEquals(Platform.REDDIT, PlatformDetector.detect("https://www.reddit.com/r/pics/comments/abc"))
        assertEquals(Platform.REDDIT, PlatformDetector.detect("https://redd.it/abc123"))
        assertEquals(Platform.PINTEREST, PlatformDetector.detect("https://www.pinterest.com/pin/123456/"))
        assertEquals(Platform.PINTEREST, PlatformDetector.detect("https://pin.it/abcDEF"))
        assertEquals(Platform.PINTEREST, PlatformDetector.detect("https://www.pinterest.co.uk/pin/123456/"))
        assertEquals(Platform.PINTEREST, PlatformDetector.detect("https://pinterest.de/pin/123456/"))
        assertEquals(Platform.PINTEREST, PlatformDetector.detect("https://m.pinterest.com.au/pin/123456/"))
        assertEquals(Platform.PINTEREST, PlatformDetector.detect("https://pinterest.com.mx/pin/123456/"))
        assertEquals(Platform.YOUTUBE, PlatformDetector.detect("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(Platform.YOUTUBE, PlatformDetector.detect("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(Platform.YOUTUBE, PlatformDetector.detect("https://m.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals(Platform.VIMEO, PlatformDetector.detect("https://vimeo.com/76979871"))
        assertEquals(Platform.VIMEO, PlatformDetector.detect("https://player.vimeo.com/video/76979871"))
        assertEquals(Platform.TWITCH, PlatformDetector.detect("https://www.twitch.tv/someone/clip/AbCdEf"))
        assertEquals(Platform.TWITCH, PlatformDetector.detect("https://clips.twitch.tv/AbCdEf"))
        assertEquals(Platform.TUMBLR, PlatformDetector.detect("https://someone.tumblr.com/post/123456"))
        assertEquals(Platform.TUMBLR, PlatformDetector.detect("https://www.tumblr.com/someone/123456"))
        assertEquals(
            Platform.DAILYMOTION,
            PlatformDetector.detect("https://www.dailymotion.com/video/x8abc12")
        )
        assertEquals(Platform.DAILYMOTION, PlatformDetector.detect("https://dai.ly/x8abc12"))
    }

    @Test
    fun `accepts subdomains of a supported host`() {
        assertEquals(Platform.TWITTER_X, PlatformDetector.detect("https://mobile.x.com/user/status/1"))
        assertEquals(Platform.INSTAGRAM, PlatformDetector.detect("https://m.instagram.com/p/abc"))
        assertEquals(Platform.SNAPCHAT, PlatformDetector.detect("https://m.snapchat.com/spotlight/abc"))
        assertEquals(Platform.REDDIT, PlatformDetector.detect("https://i.redd.it/abc.jpg"))
        assertEquals(Platform.REDDIT, PlatformDetector.detect("https://old.reddit.com/r/pics/comments/abc"))
    }

    /**
     * The old check was `url.contains("x.com")`, which matches every host ending
     * in "x.com": netflix.com, box.com, linux.com, max.com.
     */
    @Test
    fun `does not treat hosts ending in x dot com as twitter`() {
        assertNull(PlatformDetector.detect("https://netflix.com/watch/1"))
        assertNull(PlatformDetector.detect("https://box.com/s/abc"))
        assertNull(PlatformDetector.detect("https://linux.com/news"))
        assertNull(PlatformDetector.detect("https://max.com/x"))
    }

    @Test
    fun `does not match lookalike domains`() {
        assertNull(PlatformDetector.detect("https://instagram.com.evil.example/p/abc"))
        assertNull(PlatformDetector.detect("https://evil.example/?u=instagram.com/p/abc"))
        assertNull(PlatformDetector.detect("https://notsnapchat.com/spotlight/abc"))
        assertNull(PlatformDetector.detect("https://notbsky.app/profile/u/post/1"))
        assertNull(PlatformDetector.detect("https://notfacebook.com/watch/?v=1"))
        assertNull(PlatformDetector.detect("https://notreddit.com/r/pics/comments/abc"))
        assertNull(PlatformDetector.detect("https://notpinterest.com/pin/123"))
        assertNull(PlatformDetector.detect("https://pinterest.com.evil.example/pin/123"))
        assertNull(PlatformDetector.detect("https://pinterest.co.uk.evil.example/pin/123"))
        assertNull(PlatformDetector.detect("https://notyoutube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(PlatformDetector.detect("https://youtube.com.evil.example/watch?v=dQw4w9WgXcQ"))
        assertNull(PlatformDetector.detect("https://notvimeo.com/76979871"))
        assertNull(PlatformDetector.detect("https://nottwitch.tv/someone/clip/AbCdEf"))
        assertNull(PlatformDetector.detect("https://nottumblr.com/post/123456"))
        assertNull(PlatformDetector.detect("https://notdailymotion.com/video/x8abc12"))
        assertNull(PlatformDetector.detect("https://reddit.com.evil.example/r/pics/comments/abc"))
        assertNull(PlatformDetector.detect("https://x.com.evil.example/u/status/1"))
    }

    @Test
    fun `tolerates links without a scheme and uppercase hosts`() {
        assertEquals(Platform.INSTAGRAM, PlatformDetector.detect("instagram.com/p/abc"))
        assertEquals(Platform.TWITTER_X, PlatformDetector.detect("HTTPS://X.COM/user/status/1"))
        assertEquals("x.com", PlatformDetector.hostOf("https://X.COM/user/status/1"))
    }

    @Test
    fun `rejects blank and unparsable input`() {
        assertNull(PlatformDetector.detect(null))
        assertNull(PlatformDetector.detect(""))
        assertNull(PlatformDetector.detect("   "))
        assertNull(PlatformDetector.detect("not a url at all"))
    }

    @Test
    fun `supported labels list every platform`() {
        val labels = PlatformDetector.supportedLabels()
        Platform.values().forEach { platform ->
            assertEquals(true, labels.contains(platform.label))
        }
    }
}
