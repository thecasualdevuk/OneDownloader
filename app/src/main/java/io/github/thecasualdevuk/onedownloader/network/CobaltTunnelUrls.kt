package io.github.thecasualdevuk.onedownloader.network

/**
 * Helpers for cobalt `/tunnel` URLs.
 *
 * A tunnel link carries its absolute expiry in the `exp` query parameter
 * (milliseconds). Instances default to a 90 second lifespan, so a result that
 * sat on screen while the user picked items can be dead before the download
 * starts. Callers can use [isStale] to refresh just before downloading.
 */
object CobaltTunnelUrls {

    /** Absolute expiry of a tunnel URL, in epoch milliseconds, or null if absent. */
    fun expiryEpochMillis(url: String?): Long? {
        if (url.isNullOrBlank()) return null
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isBlank()) return null

        val raw = query.split('&')
            .firstOrNull { it.startsWith("exp=") }
            ?.substringAfter('=')
            ?.toLongOrNull()
            ?: return null

        // Cobalt uses milliseconds; tolerate a seconds value from older builds.
        return if (raw < 10_000_000_000L) raw * 1000 else raw
    }

    /** True when [url] is a tunnel link that has expired or expires within [skewMs]. */
    fun isStale(
        url: String?,
        nowMs: Long = System.currentTimeMillis(),
        skewMs: Long = 15_000L
    ): Boolean {
        val expiry = expiryEpochMillis(url) ?: return false
        return expiry - nowMs <= skewMs
    }
}
