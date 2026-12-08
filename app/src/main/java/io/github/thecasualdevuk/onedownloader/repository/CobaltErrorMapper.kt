package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.network.CobaltException

/**
 * Turns a cobalt failure into a message that fits the platform.
 *
 * Cobalt's machine-readable code is authoritative. Earlier versions matched on
 * the rendered message, which mislabelled YouTube's bot check ("youtube.login")
 * as a private video because both strings happened to contain "login"/"private".
 */
internal object CobaltErrorMapper {

    fun message(label: String, profile: CobaltPlatformProfile, error: Exception): String {
        val detail = (error.message ?: "").trim()
        val code = (error as? CobaltException)?.code.orEmpty()

        if (code.isNotBlank()) {
            return when {
                code.contains("youtube.login") ->
                    "YouTube is temporarily blocking the download service (bot check). " +
                        "Try again in a few minutes."
                code.contains("content.video.private") ->
                    profile.privateMessage ?: detail
                code.contains("content.video.age") ->
                    "This video is age-restricted and can't be downloaded without signing in."
                code.contains("content.video.region") ->
                    "This video is blocked in the download service's region."
                code.contains("content.video.live") -> "Live streams can't be downloaded."
                code.contains("fetch.empty") || code.contains("content.empty") ->
                    profile.emptyMessage
                // A failed fetch says nothing about the cause, so use the platform
                // wording (Vimeo: private, blocking or busy) instead of cobalt's
                // "this post" phrasing, which does not fit a video link.
                code.contains("fetch.fail") -> profile.fallbackMessage
                code.contains("unsupported") ->
                    profile.unsupportedMessage ?: detail
                code.contains("rate") ->
                    "$label is busy right now. Try again in a moment."
                detail.isNotBlank() -> detail
                else -> profile.fallbackMessage
            }
        }

        return when {
            detail.contains("couldn't find", ignoreCase = true) ||
                detail.contains("not found", ignoreCase = true) ->
                profile.notFoundMessage
            detail.contains("busy", ignoreCase = true) ||
                detail.contains("rate", ignoreCase = true) ->
                "$label is busy right now. Try again in a moment."
            detail.contains("connection", ignoreCase = true) ||
                detail.contains("network", ignoreCase = true) ||
                detail.contains("reach", ignoreCase = true) ->
                "Couldn't reach $label. Check your internet connection and try again."
            detail.isNotBlank() && detail.length <= 160 -> detail
            else -> profile.fallbackMessage
        }
    }
}
