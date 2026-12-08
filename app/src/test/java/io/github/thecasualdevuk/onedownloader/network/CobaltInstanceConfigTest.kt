package io.github.thecasualdevuk.onedownloader.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CobaltInstanceConfigTest {

    @Test
    fun `normalizes what a user would type`() {
        assertEquals("https://cobalt.example.com", CobaltInstanceConfig.normalize("cobalt.example.com"))
        assertEquals(
            "https://cobalt.example.com",
            CobaltInstanceConfig.normalize("  https://cobalt.example.com/  ")
        )
        assertEquals(
            "https://cobalt.example.com",
            CobaltInstanceConfig.normalize("https://cobalt.example.com?foo=bar#top")
        )
        assertEquals(
            "https://cobalt.example.com/api",
            CobaltInstanceConfig.normalize("https://cobalt.example.com/api/")
        )
    }

    @Test
    fun `rejects addresses that cannot be used`() {
        assertNull(CobaltInstanceConfig.normalize(null))
        assertNull(CobaltInstanceConfig.normalize("   "))
        // The app does not enable cleartext traffic, so http would silently fail.
        assertNull(CobaltInstanceConfig.normalize("http://cobalt.example.com"))
        assertNull(CobaltInstanceConfig.normalize("https://user:pass@cobalt.example.com"))
        assertNull(CobaltInstanceConfig.normalize("not a url"))
    }

    @Test
    fun `uses the public instances when nothing is configured`() {
        assertEquals(
            CobaltInstanceConfig.PUBLIC_INSTANCES,
            CobaltInstanceConfig.instancesFor(null)
        )
        assertEquals(
            CobaltInstanceConfig.PUBLIC_INSTANCES,
            CobaltInstanceConfig.instancesFor("")
        )
        // An address that is not usable falls back instead of breaking fetches.
        assertEquals(
            CobaltInstanceConfig.PUBLIC_INSTANCES,
            CobaltInstanceConfig.instancesFor("http://insecure.example.com")
        )
    }

    @Test
    fun `tries the custom instance first and keeps the public hosts as fallback`() {
        val instances = CobaltInstanceConfig.instancesFor("https://mine.example.com")

        assertEquals("https://mine.example.com", instances.first().apiUrl)
        assertEquals("https://mine.example.com", instances.first().frontendUrl)
        assertEquals("https://mine.example.com/session", instances.first().sessionUrl)
        // Self-hosted cobalt normally has Turnstile off.
        assertFalse(instances.first().requiresSession)
        assertEquals(
            CobaltInstanceConfig.PUBLIC_INSTANCES,
            instances.drop(1)
        )
    }

    @Test
    fun `does not duplicate a public host saved as the custom instance`() {
        val instances = CobaltInstanceConfig.instancesFor("https://cobalt-api.meowing.de")

        assertEquals(2, instances.size)
        assertEquals(CobaltInstanceConfig.PUBLIC_INSTANCES[1].apiUrl, instances[1].apiUrl)
    }
}
