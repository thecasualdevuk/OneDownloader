package io.github.thecasualdevuk.onedownloader.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaSizeProbeTest {

    @Test
    fun `content range total is read from a partial response`() {
        assertEquals(21_193_311L, MediaSizeProbe.parseContentRangeTotal("bytes 0-0/21193311"))
        assertEquals(1000L, MediaSizeProbe.parseContentRangeTotal("bytes 0-99/1000"))
    }

    @Test
    fun `an unknown or malformed range has no size`() {
        assertNull(MediaSizeProbe.parseContentRangeTotal(null))
        assertNull(MediaSizeProbe.parseContentRangeTotal(""))
        assertNull(MediaSizeProbe.parseContentRangeTotal("bytes 0-0/*"))
        assertNull(MediaSizeProbe.parseContentRangeTotal("bytes 0-0/"))
        assertNull(MediaSizeProbe.parseContentRangeTotal("garbage"))
    }

    @Test
    fun `head responses use the content length`() {
        assertEquals(1959L, MediaSizeProbe.sizeFromHeaders(200, 1959L, null))
        assertEquals(21_193_311L, MediaSizeProbe.sizeFromHeaders(200, 21_193_311L, null))
        assertNull(MediaSizeProbe.sizeFromHeaders(200, null, null))
        assertNull(MediaSizeProbe.sizeFromHeaders(200, 0L, null))
    }

    @Test
    fun `a partial response never reports the one byte length`() {
        assertEquals(
            21_193_311L,
            MediaSizeProbe.sizeFromHeaders(206, 1L, "bytes 0-0/21193311")
        )
        assertNull(MediaSizeProbe.sizeFromHeaders(206, 1L, null))
        assertNull(MediaSizeProbe.sizeFromHeaders(206, 1L, "bytes 0-0/*"))
    }

    @Test
    fun `a server that ignores the range still reports the full length`() {
        assertEquals(500L, MediaSizeProbe.sizeFromHeaders(200, 500L, null))
        assertEquals(500L, MediaSizeProbe.sizeFromHeaders(200, 500L, "bytes 0-0/500"))
    }
}
