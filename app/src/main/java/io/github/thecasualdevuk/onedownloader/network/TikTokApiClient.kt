package io.github.thecasualdevuk.onedownloader.network

/**
 * Small helper for recognising TikTok links and reading the post id/handle.
 *
 * The actual extraction is done by snaptik.app in a WebView; this class only
 * validates the link and gives the parser a stable id for file naming.
 */
class TikTokApiClient {

    private val postIdPatterns = listOf(
        Regex("tiktok\\.com/@[^/]+/(?:video|photo)/(\\d+)"),
        Regex("tiktok\\.com/(?:v|embed)/(\\d+)"),
        Regex("vm\\.tiktok\\.com/([A-Za-z0-9]+)"),
        Regex("vt\\.tiktok\\.com/([A-Za-z0-9]+)"),
        Regex("tiktok\\.com/t/([A-Za-z0-9]+)")
    )

    private val handlePattern = Regex("tiktok\\.com/@([^/?#&]+)")

    fun isTikTokUrl(url: String): Boolean =
        url.lowercase().contains("tiktok.com")

    fun extractPostId(url: String): String? {
        for (pattern in postIdPatterns) {
            val value = pattern.find(url)?.groupValues?.getOrNull(1)
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    fun extractHandle(url: String): String? =
        handlePattern.find(url)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
}
