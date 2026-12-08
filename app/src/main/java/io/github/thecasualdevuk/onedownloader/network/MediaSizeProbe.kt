package io.github.thecasualdevuk.onedownloader.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Reads a media file's exact size from response headers without downloading it.
 *
 * Only used for Twitter/X, whose CDN answers `HEAD` immediately. Platforms
 * whose URLs stall or omit lengths (the fastdl proxy, cobalt tunnels) are never
 * sent here, so the selection view is populated without waiting on them.
 */
class MediaSizeProbe(private val client: OkHttpClient) {

    private val cache = ConcurrentHashMap<String, Long>()

    suspend fun sizeOf(url: String, referer: String?): Long? = withContext(Dispatchers.IO) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return@withContext null
        cache[url]?.let { return@withContext it }

        // HEAD is one round trip and needs no body; a one-byte range is only a
        // safety net for hosts that reject HEAD but expose Content-Range.
        val size = probe(url, referer, head = true) ?: probe(url, referer, head = false)
        if (size != null && size > 0L) {
            if (cache.size >= MAX_CACHED_URLS) cache.clear()
            cache[url] = size
        }
        size
    }

    private fun probe(url: String, referer: String?, head: Boolean): Long? {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "*/*")
            // Keep the length the saved file will actually have.
            .header("Accept-Encoding", "identity")
        if (!referer.isNullOrBlank()) builder.header("Referer", referer)

        if (head) {
            builder.head()
        } else {
            builder.header("Range", "bytes=0-0")
        }

        val call = client.newCall(builder.build())
        call.timeout().timeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        return try {
            call.execute().use { response ->
                if (!response.isSuccessful) return null
                sizeFromHeaders(
                    code = response.code,
                    contentLength = response.header("Content-Length")?.toLongOrNull(),
                    contentRange = response.header("Content-Range")
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            null
        }
    }

    internal companion object {
        private const val TIMEOUT_SECONDS = 3L
        private const val MAX_CACHED_URLS = 200
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"

        /**
         * A 206 response's `Content-Length` is only the partial byte count, so
         * the total must come from `Content-Range`. Never fall back to the
         * partial length there — it would report a 21 MB video as 1 byte.
         */
        internal fun sizeFromHeaders(
            code: Int,
            contentLength: Long?,
            contentRange: String?
        ): Long? {
            val rangeTotal = parseContentRangeTotal(contentRange)
            if (code == 206) return rangeTotal?.takeIf { it > 0L }
            if (rangeTotal != null) return rangeTotal.takeIf { it > 0L }
            return contentLength?.takeIf { it > 0L && code in 200..299 }
        }

        /** Reads the total from `bytes 0-0/21193311`; `*` means unknown. */
        internal fun parseContentRangeTotal(value: String?): Long? {
            if (value.isNullOrBlank()) return null
            val slash = value.lastIndexOf('/')
            if (slash < 0 || slash == value.lastIndex) return null
            return value.substring(slash + 1).trim().toLongOrNull()
        }
    }
}
