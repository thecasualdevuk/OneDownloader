package io.github.thecasualdevuk.onedownloader.download

import java.io.IOException
import java.net.URI
import java.util.Locale

/**
 * Turns a failed download response into wording that names who refused it.
 *
 * Vimeo's edge answers with `403` (plus an `x-banned-ip` header) when it blocks a
 * network, a region or a protected asset, and with `404`/`410` for removed
 * videos. Reporting those as a bare `HTTP 403` made Vimeo-side refusals look
 * like an app fault, so Vimeo hosts get explicit wording. Every other host keeps
 * the plain status code.
 *
 * The batch referer is also checked because a cobalt `/tunnel` link can carry a
 * refused Vimeo response on a non-Vimeo host.
 *
 * Vimeo 4xx refusals are also marked [PermanentDownloadException]: re-requesting
 * a `403` cannot succeed and only adds hits to an already flagged address.
 */
object DownloadHttpErrors {

    /**
     * A refusal that retrying cannot fix.
     *
     * Raised for Vimeo client errors (except `408`/`429`, which are transient) so
     * the download loop reports the refusal immediately instead of retrying it.
     */
    class PermanentDownloadException(message: String) : IOException(message)

    /** [messageFor] wrapped in the right [IOException] subtype for the retry policy. */
    fun exceptionFor(url: String?, code: Int, referer: String? = null): IOException {
        val message = messageFor(url, code, referer)
        val vimeo = isVimeo(url) || isVimeo(referer)
        val transient = code == 408 || code == 429
        return if (vimeo && code in 400..499 && !transient) {
            PermanentDownloadException(message)
        } else {
            IOException(message)
        }
    }

    /** Vimeo's own hosts plus the CDN its downloads are served from. */
    private val VIMEO_DOMAINS = listOf("vimeo.com", "vimeocdn.com")

    /**
     * User-facing message for a non-2xx [code] received from [url].
     *
     * @param referer the batch referer (`https://vimeo.com/` for Vimeo batches).
     */
    fun messageFor(url: String?, code: Int, referer: String? = null): String {
        if (!isVimeo(url) && !isVimeo(referer)) return "HTTP $code"
        return vimeoMessage(code)
    }

    /** True for `vimeo.com`, any `*.vimeo.com` and the `vimeocdn.com` CDN. */
    fun isVimeo(url: String?): Boolean {
        val host = hostOf(url) ?: return false
        return VIMEO_DOMAINS.any { host == it || host.endsWith(".$it") }
    }

    private fun vimeoMessage(code: Int): String = when {
        code == 401 || code == 403 ->
            "Vimeo refused this download (HTTP $code). Vimeo blocks some networks, regions and " +
                "protected videos, so this is Vimeo's restriction rather than an app error — " +
                "try again later, on mobile data, or through a VPN."
        code == 404 || code == 410 ->
            "Vimeo no longer serves this file (HTTP $code). The video may have been removed or " +
                "made private."
        code == 429 ->
            "Vimeo is limiting downloads from this network (HTTP $code). Wait a few minutes and " +
                "try again."
        code in 500..599 ->
            "Vimeo's servers returned HTTP $code, so the download was refused by Vimeo rather " +
                "than by the app. Try again later."
        else ->
            "Vimeo refused this download (HTTP $code)."
    }

    private fun hostOf(url: String?): String? {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val host = runCatching { URI(candidate).host }.getOrNull() ?: return null
        return host.lowercase(Locale.ROOT).removeSuffix(".").takeIf { it.isNotBlank() }
    }
}
