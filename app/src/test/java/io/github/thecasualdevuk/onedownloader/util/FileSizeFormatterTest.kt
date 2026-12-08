package io.github.thecasualdevuk.onedownloader.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileSizeFormatterTest {

    @Test
    fun `missing and non-positive sizes have no label`() {
        assertNull(FileSizeFormatter.format(null))
        assertNull(FileSizeFormatter.format(0L))
        assertNull(FileSizeFormatter.format(-5L))
    }

    @Test
    fun `bytes below one kilobyte stay in bytes`() {
        assertEquals("1 B", FileSizeFormatter.format(1L))
        assertEquals("512 B", FileSizeFormatter.format(512L))
        assertEquals("999 B", FileSizeFormatter.format(999L))
    }

    @Test
    fun `kilobytes drop a trailing zero decimal`() {
        assertEquals("1 KB", FileSizeFormatter.format(1000L))
        assertEquals("1.5 KB", FileSizeFormatter.format(1500L))
    }

    @Test
    fun `megabytes use decimal units and one decimal`() {
        assertEquals("1 MB", FileSizeFormatter.format(1_000_000L))
        // Real X media measured through the size probe.
        assertEquals("21.2 MB", FileSizeFormatter.format(21_193_311L))
        assertEquals("500 KB", FileSizeFormatter.format(500_000L))
    }

    @Test
    fun `gigabytes use one decimal`() {
        assertEquals("1 GB", FileSizeFormatter.format(1_000_000_000L))
        assertEquals("1.5 GB", FileSizeFormatter.format(1_500_000_000L))
    }

    @Test
    fun `a value that rounds to a thousand is promoted to the next unit`() {
        assertEquals("1 MB", FileSizeFormatter.format(999_999L))
    }
}
