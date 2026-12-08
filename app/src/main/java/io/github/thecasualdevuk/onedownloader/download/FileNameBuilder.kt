package io.github.thecasualdevuk.onedownloader.download

import io.github.thecasualdevuk.onedownloader.model.MediaType
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Builds names of the form:
 *
 *     {account_handle}_{platform}_{yyyyMMdd_HHmmss}-{NN}.{ext}
 *
 * e.g. `f1_Instagram_20261123_123015-01.jpeg`
 *
 * The handle is lowercased and sanitized; the platform keeps its casing.
 * Collisions get a `-2`, `-3`, ... suffix before the extension so the pattern is preserved.
 */
object FileNameBuilder {

    /** Handles are short; a long display name would otherwise dominate the name. */
    private const val MAX_HANDLE_CODE_POINTS = 24

    private val ALLOWED_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "heic", "gif", "avif",
        "mp4", "mov", "m4v", "webm", "mkv"
    )

    /**
     * Keeps letters and digits from every script, not just Latin: an account
     * such as `팝콘매거진` must survive, while separators and glyphs are folded
     * to `_`. NFKC first turns full-width Latin into ASCII and composes Hangul.
     */
    fun sanitizeHandle(raw: String?): String {
        val normalized = Normalizer.normalize(
            (raw ?: "").trim().lowercase(Locale.ROOT),
            Normalizer.Form.NFKC
        )
        val out = StringBuilder(normalized.length)
        var outCodePoints = 0
        var index = 0
        while (index < normalized.length && outCodePoints < MAX_HANDLE_CODE_POINTS) {
            val codePoint = normalized.codePointAt(index)
            index += Character.charCount(codePoint)
            when {
                isAllowedHandleCodePoint(codePoint) -> {
                    out.appendCodePoint(codePoint)
                    outCodePoints++
                }
                // Collapse runs of rejected characters into one separator.
                out.isNotEmpty() && out.last() != '_' -> {
                    out.append('_')
                    outCodePoints++
                }
            }
        }
        return out.toString().trim('.', '_', '-').ifBlank { "unknown" }
    }

    private fun isAllowedHandleCodePoint(codePoint: Int): Boolean =
        Character.isLetterOrDigit(codePoint) ||
            codePoint == '.'.code ||
            codePoint == '_'.code ||
            codePoint == '-'.code

    fun sanitizePlatform(raw: String?): String {
        val trimmed = (raw ?: "").trim()
        if (trimmed.isEmpty()) return "Instagram"
        if (trimmed.equals("TWITTER_X", ignoreCase = true)) return "twitter-X"
        if (trimmed.equals("TIKTOK", ignoreCase = true)) return "TikTok"
        val cleaned = trimmed.replace(Regex("[^A-Za-z0-9._-]+"), "_")
        return cleaned.ifBlank { "Instagram" }
    }

    fun formatTimestamp(timestampMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
            .apply { this.timeZone = timeZone }
            .format(Date(timestampMs))

    /** Normalizes an extension (accepts "jpg", ".jpg", "JPG", or a full URL tail). */
    fun normalizeExtension(raw: String?, type: MediaType? = null): String {
        val token = raw
            ?.trim()
            ?.substringAfterLast('/')
            ?.substringBefore('?')
            ?.substringBefore('#')

        val candidate = when {
            token.isNullOrBlank() -> ""
            token.contains('.') -> token.substringAfterLast('.')
            else -> token
        }.lowercase(Locale.ROOT)

        if (candidate.isNotBlank() && candidate in ALLOWED_EXTENSIONS) return candidate
        return if (type == MediaType.VIDEO || type == MediaType.REEL) "mp4" else "jpg"
    }

    fun extensionFromUrl(url: String, type: MediaType? = null): String {
        val clean = url.substringBefore('?').substringBefore('#')
        val tail = clean.substringAfterLast('/', "")
        return normalizeExtension(tail, type)
    }

    /**
     * @param exists predicate telling whether a name already exists in the target folder.
     */
    fun build(
        handle: String?,
        platform: String?,
        timestamp: String,
        index: Int,
        extension: String,
        exists: (String) -> Boolean = { false }
    ): String {
        val safeHandle = sanitizeHandle(handle)
        val safePlatform = sanitizePlatform(platform)
        val base = buildString {
            // A handle identical to the platform produced names like
            // `vimeo_Vimeo_…`, so that segment is dropped entirely.
            if (!safeHandle.equals(safePlatform, ignoreCase = true)) {
                append(safeHandle)
                append('_')
            }
            append(safePlatform)
            append('_')
            append(timestamp)
            append('-')
            append(index.toString().padStart(2, '0'))
        }
        val ext = normalizeExtension(extension)

        var candidate = "$base.$ext"
        var suffix = 2
        while (exists(candidate)) {
            candidate = "$base-$suffix.$ext"
            suffix++
        }
        return candidate
    }
}
