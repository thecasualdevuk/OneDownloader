package io.github.thecasualdevuk.onedownloader.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CobaltResponseParserTest {

    @Test
    fun `parses a single tunnel video`() {
        val body = """
            {"status":"tunnel",
             "url":"https://cobalt-backend.canine.tools/tunnel?id=abc",
             "filename":"clip.mp4"}
        """.trimIndent()

        val result = CobaltResponseParser.parse(body)

        assertTrue(result is CobaltResult.Success)
        val item = (result as CobaltResult.Success).items.single()
        assertEquals("https://cobalt-backend.canine.tools/tunnel?id=abc", item.url)
        assertEquals("clip.mp4", item.fileName)
        assertTrue(item.isVideo)
    }

    @Test
    fun `parses a photo carousel into individual images`() {
        val body = """
            {"status":"picker","picker":[
              {"type":"photo","url":"https://pbs.twimg.com/media/a.jpg"},
              {"type":"photo","url":"https://pbs.twimg.com/media/b.jpg",
               "thumb":"https://pbs.twimg.com/media/b_thumb.jpg"}
            ]}
        """.trimIndent()

        val result = CobaltResponseParser.parse(body)

        assertTrue(result is CobaltResult.Success)
        val items = (result as CobaltResult.Success).items
        assertEquals(2, items.size)
        assertTrue(items.all { !it.isVideo })
        assertEquals("https://pbs.twimg.com/media/b_thumb.jpg", items[1].thumbUrl)
    }

    @Test
    fun `absolutises a relative redirect url against the answering instance`() {
        val body = """{"status":"redirect","url":"/tunnel?x=1","filename":"clip.mp4"}"""

        val result = CobaltResponseParser.parse(
            body,
            baseUrl = "https://cobalt-backend.canine.tools"
        )
        val item = (result as CobaltResult.Success).items.single()
        assertEquals("https://cobalt-backend.canine.tools/tunnel?x=1", item.url)
        assertTrue(item.isVideo)
    }

    @Test
    fun `uses the instance that answered, not the compiled-in primary`() {
        val body = """{"status":"redirect","url":"/tunnel?x=1","filename":"clip.mp4"}"""

        val result = CobaltResponseParser.parse(
            body,
            baseUrl = "https://cobalt-api.meowing.de"
        )
        val item = (result as CobaltResult.Success).items.single()
        assertEquals("https://cobalt-api.meowing.de/tunnel?x=1", item.url)
    }

    @Test
    fun `treats a single jpg redirect as an image`() {
        val body = """{"status":"redirect","url":"https://pbs.twimg.com/media/only.jpg"}"""

        val result = CobaltResponseParser.parse(body)
        val item = (result as CobaltResult.Success).items.single()
        assertFalse(item.isVideo)
    }

    @Test
    fun `marks a jwt error as an auth problem`() {
        val body = """{"status":"error","error":{"code":"error.api.auth.jwt.missing"}}"""

        val result = CobaltResponseParser.parse(body)

        assertTrue(result is CobaltResult.Error)
        val error = result as CobaltResult.Error
        assertTrue(error.authProblem)
        assertTrue(error.message.contains("session", ignoreCase = true))
    }

    @Test
    fun `reports a rate limit as busy`() {
        val body = """{"status":"error","error":{"code":"error.api.rate_limit"}}"""

        val result = CobaltResponseParser.parse(body)

        assertTrue(result is CobaltResult.Error)
        val error = result as CobaltResult.Error
        assertFalse(error.authProblem)
        assertTrue(error.message.contains("busy", ignoreCase = true))
    }

    @Test
    fun `rejects an unknown status`() {
        val result = CobaltResponseParser.parse("""{"status":"something-new"}""")
        assertTrue(result is CobaltResult.Error)
    }

    @Test
    fun `rejects an empty picker`() {
        val result = CobaltResponseParser.parse("""{"status":"picker","picker":[]}""")
        assertTrue(result is CobaltResult.Error)
    }

    @Test
    fun `parses a merge into video and audio tunnels`() {
        val body = """
            {"status":"local-processing",
             "type":"merge",
             "tunnel":["/tunnel?id=video&exp=1796604997501",
                       "/tunnel?id=audio&exp=1796604997501"],
             "output":{"type":"video/mp4","filename":"clip.mp4"},
             "audio":{"copy":true},
             "isHLS":false}
        """.trimIndent()

        val result = CobaltResponseParser.parse(
            body,
            baseUrl = "https://cobalt-api.meowing.de"
        )

        assertTrue(result is CobaltResult.Success)
        val item = (result as CobaltResult.Success).items.single()
        assertEquals(
            "https://cobalt-api.meowing.de/tunnel?id=video&exp=1796604997501",
            item.url
        )
        assertEquals(
            "https://cobalt-api.meowing.de/tunnel?id=audio&exp=1796604997501",
            item.audioUrl
        )
        assertEquals("merge", item.processing)
        assertTrue(item.isVideo)
        assertEquals("clip.mp4", item.fileName)
    }

    @Test
    fun `rejects local processing for an hls stream`() {
        val body = """
            {"status":"local-processing","type":"merge","isHLS":true,
             "tunnel":["/tunnel?id=v"],"output":{"type":"video/mp4"}}
        """.trimIndent()

        val result = CobaltResponseParser.parse(body)

        assertTrue(result is CobaltResult.Error)
        val error = result as CobaltResult.Error
        assertFalse(error.retryable)
        assertTrue(error.message.contains("HLS", ignoreCase = true))
    }

    @Test
    fun `rejects an audio-only local processing response`() {
        val body = """
            {"status":"local-processing","type":"audio",
             "tunnel":["/tunnel?id=a"],"output":{"type":"audio/mp3"}}
        """.trimIndent()

        val result = CobaltResponseParser.parse(body)

        assertTrue(result is CobaltResult.Error)
        assertFalse((result as CobaltResult.Error).retryable)
    }

    @Test
    fun `rejects a gif conversion`() {
        val body = """
            {"status":"local-processing","type":"gif",
             "tunnel":["/tunnel?id=g"],"output":{"type":"image/gif"}}
        """.trimIndent()

        val result = CobaltResponseParser.parse(body)

        assertTrue(result is CobaltResult.Error)
        assertFalse((result as CobaltResult.Error).retryable)
    }

    @Test
    fun `reads an object context without losing the error code`() {
        val body = """
            {"status":"error","error":{"code":"error.api.fetch.critical",
             "context":{"service":"Pinterest"}}}
        """.trimIndent()

        val result = CobaltResponseParser.parse(body)

        assertTrue(result is CobaltResult.Error)
        val error = result as CobaltResult.Error
        assertEquals("error.api.fetch.critical", error.code)
        assertTrue(error.message.contains("problem fetching", ignoreCase = true))
    }

    @Test
    fun `youtube login is reported as a bot check, not a private video`() {
        val body = """{"status":"error","error":{"code":"error.api.youtube.login"}}"""

        val result = CobaltResponseParser.parse(body)

        assertTrue(result is CobaltResult.Error)
        val error = result as CobaltResult.Error
        assertEquals("error.api.youtube.login", error.code)
        assertTrue(error.message.contains("bot check", ignoreCase = true))
        assertFalse(error.message.contains("private", ignoreCase = true))
        assertTrue(error.retryable)
    }

    @Test
    fun `a private video is not retried on another instance`() {
        val body = """{"status":"error","error":{"code":"error.api.content.video.private"}}"""

        val result = CobaltResponseParser.parse(body)

        assertTrue(result is CobaltResult.Error)
        val error = result as CobaltResult.Error
        assertFalse(error.retryable)
        assertTrue(error.message.contains("private", ignoreCase = true))
    }
}
