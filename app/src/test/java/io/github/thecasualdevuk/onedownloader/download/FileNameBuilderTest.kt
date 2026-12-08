package io.github.thecasualdevuk.onedownloader.download

import io.github.thecasualdevuk.onedownloader.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class FileNameBuilderTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun timestamp(): Long = Calendar.getInstance(utc).apply {
        clear()
        set(2026, Calendar.NOVEMBER, 23, 12, 30, 15)
    }.timeInMillis

    @Test
    fun `formats the documented example`() {
        val name = FileNameBuilder.build(
            handle = "f1",
            platform = "Instagram",
            timestamp = FileNameBuilder.formatTimestamp(timestamp(), utc),
            index = 1,
            extension = "jpeg"
        )
        assertEquals("f1_Instagram_20261123_123015-01.jpeg", name)
    }

    @Test
    fun `lowercases and sanitizes the handle`() {
        assertEquals("f1.test", FileNameBuilder.sanitizeHandle(" F1.Test! "))
        assertEquals("f1_test", FileNameBuilder.sanitizeHandle("F1  Test"))
        assertEquals("unknown", FileNameBuilder.sanitizeHandle(""))
        assertEquals("unknown", FileNameBuilder.sanitizeHandle(null))
        assertEquals("unknown", FileNameBuilder.sanitizeHandle("!!!"))
    }

    @Test
    fun `keeps non-latin handles and folds full-width latin`() {
        assertEquals("팝콘매거진", FileNameBuilder.sanitizeHandle("팝콘매거진"))
        assertEquals("팝콘매거진", FileNameBuilder.sanitizeHandle("@팝콘매거진"))
        assertEquals(
            "팝콘매거진_YouTube_20261208_101112-01.mp4",
            FileNameBuilder.build("팝콘매거진", "YouTube", "20261208_101112", 1, "mp4")
        )
        assertEquals("abc123", FileNameBuilder.sanitizeHandle("ＡＢＣ１２３"))
        assertEquals("a_b", FileNameBuilder.sanitizeHandle("a😀b"))
        assertEquals("unknown", FileNameBuilder.sanitizeHandle("😀😀"))
    }

    @Test
    fun `caps a long handle by code point`() {
        assertEquals(24, FileNameBuilder.sanitizeHandle("a".repeat(40)).length)
        // U+20BB7 is a surrogate pair; capping must not split it.
        val rare = "𠮷".repeat(30)
        assertEquals("𠮷".repeat(24), FileNameBuilder.sanitizeHandle(rare))
    }

    @Test
    fun `pads index to two digits and expands past 99`() {
        val ts = "20261123_123015"
        assertEquals(
            "f1_Instagram_20261123_123015-01.jpg",
            FileNameBuilder.build("f1", "Instagram", ts, 1, "jpg")
        )
        assertEquals(
            "f1_Instagram_20261123_123015-09.jpg",
            FileNameBuilder.build("f1", "Instagram", ts, 9, "jpg")
        )
        assertEquals(
            "f1_Instagram_20261123_123015-100.jpg",
            FileNameBuilder.build("f1", "Instagram", ts, 100, "jpg")
        )
    }

    @Test
    fun `adds collision suffix without breaking the pattern`() {
        val ts = "20261123_123015"
        val base = "f1_Instagram_20261123_123015-01.jpeg"

        assertEquals(
            "f1_Instagram_20261123_123015-01-2.jpeg",
            FileNameBuilder.build("f1", "Instagram", ts, 1, "jpeg") { it == base }
        )
        assertEquals(
            "f1_Instagram_20261123_123015-01-3.jpeg",
            FileNameBuilder.build("f1", "Instagram", ts, 1, "jpeg") {
                it == base || it == "f1_Instagram_20261123_123015-01-2.jpeg"
            }
        )
    }

    @Test
    fun `derives extension from url and drops query parameters`() {
        assertEquals(
            "jpg",
            FileNameBuilder.extensionFromUrl("https://cdn.example/a/b.jpg?stp=dst-jpg&_nc=1")
        )
        assertEquals(
            "mp4",
            FileNameBuilder.extensionFromUrl("https://cdn.example/a/b.MP4?foo=1")
        )
        assertEquals(
            "mp4",
            FileNameBuilder.extensionFromUrl("https://cdn.example/media", MediaType.VIDEO)
        )
        assertEquals(
            "jpg",
            FileNameBuilder.extensionFromUrl("https://cdn.example/media", MediaType.IMAGE)
        )
    }

    @Test
    fun `normalizes unsupported extensions`() {
        assertEquals("jpg", FileNameBuilder.normalizeExtension("bmp"))
        assertEquals("jpg", FileNameBuilder.normalizeExtension(""))
        assertEquals("mp4", FileNameBuilder.normalizeExtension(null, MediaType.REEL))
        assertEquals("webp", FileNameBuilder.normalizeExtension(".WEBP"))
    }

    @Test
    fun `drops a handle that would repeat the platform name`() {
        val ts = "20261207_020315"
        assertEquals(
            "Vimeo_20261207_020315-01.mp4",
            FileNameBuilder.build("vimeo", "Vimeo", ts, 1, "mp4")
        )
        assertEquals(
            "vimeo_20261207_020315-01.mp4",
            FileNameBuilder.build("VIMEO", "vimeo", ts, 1, "mp4")
        )
        // A real name is kept, even when it merely contains the platform.
        assertEquals(
            "tso_photography_Vimeo_20261207_020315-01.mp4",
            FileNameBuilder.build("TSO Photography", "Vimeo", ts, 1, "mp4")
        )
    }

    @Test
    fun `keeps every supported video and image extension`() {
        listOf("mp4", "mov", "m4v", "webm", "mkv").forEach { ext ->
            assertEquals(ext, FileNameBuilder.normalizeExtension(ext))
        }
        listOf("jpg", "jpeg", "png", "webp", "heic", "gif", "avif").forEach { ext ->
            assertEquals(ext, FileNameBuilder.normalizeExtension(ext))
        }
    }
}
