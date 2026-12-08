package io.github.thecasualdevuk.onedownloader.network

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstagramApiClientTest {

    private val client = InstagramApiClient(
        OkHttpClient(),
        createJson()
    )

    @Test
    fun `extracts id from a numeric pk next to the username`() {
        val html = """{"user":{"pk":12345,"username":"f1"}}"""
        assertEquals("12345", client.extractUserIdFromHtml(html, "f1"))
    }

    @Test
    fun `extracts quoted id after the username`() {
        val html = """{"username":"f1","id":"67890"}"""
        assertEquals("67890", client.extractUserIdFromHtml(html, "f1"))
    }

    @Test
    fun `extracts bootstrap props id`() {
        val html = """<script>{"props":{"id":"111"}}</script>"""
        assertEquals("111", client.extractUserIdFromHtml(html, "f1"))
    }

    @Test
    fun `returns null when no user is present`() {
        assertNull(client.extractUserIdFromHtml("""{"username":"other","id":"1"}""", "f1"))
    }
}
