package io.github.thecasualdevuk.onedownloader.util

import java.util.Locale

/**
 * Formats a byte count for display, using decimal units (1 KB = 1000 B) to
 * match Android's Files/Downloads apps and most file managers. Returns null for
 * missing or non-positive sizes so the UI can omit the label instead of
 * printing "Unknown".
 */
object FileSizeFormatter {

    private val UNITS = arrayOf("B", "KB", "MB", "GB", "TB")

    fun format(bytes: Long?): String? {
        if (bytes == null || bytes <= 0L) return null
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1000.0 && unit < UNITS.lastIndex) {
            value /= 1000.0
            unit++
        }
        // Keep a rounded value from reading "1000 KB" when it is really 1 MB.
        if (unit > 0 && value >= 999.95 && unit < UNITS.lastIndex) {
            value /= 1000.0
            unit++
        }
        return if (unit == 0) "$bytes B" else "${trim(value)} ${UNITS[unit]}"
    }

    private fun trim(value: Double): String {
        val formatted = String.format(Locale.US, "%.1f", value)
        return if (formatted.endsWith(".0")) formatted.dropLast(2) else formatted
    }
}
