package io.github.thecasualdevuk.onedownloader.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One media entry returned by the cobalt API. */
data class CobaltMedia(
    val url: String,
    val thumbUrl: String?,
    val isVideo: Boolean,
    val fileName: String?,
    /**
     * Second tunnel URL for cobalt's `local-processing` merge responses. It
     * carries the audio track, which the download service muxes into [url].
     */
    val audioUrl: String? = null,
    /** Cobalt `local-processing` type: merge, remux, mute, audio or gif. */
    val processing: String? = null
)

/** Normalised cobalt result. */
sealed class CobaltResult {
    data class Success(val items: List<CobaltMedia>) : CobaltResult()

    /**
     * [authProblem] is true when the session JWT is missing/expired and a re-mint may fix it.
     * [code] keeps cobalt's machine-readable error code so callers can word the
     * failure precisely instead of guessing from the rendered message.
     * [retryable] is false for content errors (private, age, region, unsupported)
     * where trying another instance cannot change the outcome.
     */
    data class Error(
        val message: String,
        val authProblem: Boolean = false,
        val code: String? = null,
        val retryable: Boolean = true
    ) : CobaltResult()
}

/**
 * Parses the JSON body returned by the cobalt API.
 *
 * Cobalt answers with a `status` discriminator:
 *  - `picker`  – multi-media posts; every entry is a final download URL.
 *  - `tunnel`  – a single proxied file.
 *  - `redirect` – a single direct (CDN) file.
 *  - `error`   – a machine-readable failure code.
 *
 * No TikTok/Twitter account is involved; cobalt resolves public links itself.
 */
object CobaltResponseParser {

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "gif", "avif")
    private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "webm", "mkv")

    fun parse(
        body: String,
        json: Json = createJson(),
        baseUrl: String = COBALT_API_BASE
    ): CobaltResult {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            return CobaltResult.Error("Unexpected response from the download service.")
        }

        return when (val status = root["status"]?.jsonPrimitive?.contentOrNull.orEmpty()) {
            "picker" -> parsePicker(root, baseUrl)
            "tunnel", "redirect" -> parseSingle(root, baseUrl)
            "local-processing" -> parseLocalProcessing(root, baseUrl)
            "error" -> parseError(root)
            else -> CobaltResult.Error("Unknown response from the download service.")
        }
    }

    private fun parsePicker(root: JsonObject, baseUrl: String): CobaltResult {
        val array = root["picker"]?.jsonArray
            ?: return CobaltResult.Error("The download service returned no media.")
        val items = array.mapNotNull { element ->
            val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
            val rawUrl = obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val type = obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
            val thumb = obj["thumb"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val fileName = obj["filename"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            CobaltMedia(
                url = absolutize(rawUrl, baseUrl),
                thumbUrl = thumb?.let { absolutize(it, baseUrl) },
                isVideo = when (type) {
                    "video", "gif" -> true
                    "photo", "image" -> false
                    else -> inferIsVideo(rawUrl, fileName)
                },
                fileName = fileName
            )
        }
        return if (items.isEmpty()) {
            CobaltResult.Error("The download service returned no downloadable media.")
        } else {
            CobaltResult.Success(items)
        }
    }

    private fun parseSingle(
        root: JsonObject,
        baseUrl: String
    ): CobaltResult {
        val rawUrl = root["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return CobaltResult.Error("The download service returned no media.")
        val fileName = root["filename"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val url = absolutize(rawUrl, baseUrl)
        // A "tunnel" URL is proxied by cobalt; "redirect" points at the CDN directly.
        // For Twitter/X a single entry is usually a video, but a lone photo is also
        // possible, so prefer the filename/extension and only then default to video.
        val isVideo = inferIsVideo(url, fileName)
        val thumb = root["thumb"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        return CobaltResult.Success(
            listOf(
                CobaltMedia(
                    url = url,
                    thumbUrl = thumb?.let { absolutize(it, baseUrl) },
                    isVideo = isVideo,
                    fileName = fileName
                )
            )
        )
    }

    /**
     * Cobalt returns `local-processing` when the instance wants the client to
     * combine streams (the web frontend does this with ffmpeg.wasm). A `merge`
     * response carries the video tunnel first and the audio tunnel second; the
     * download service muxes them with [android.media.MediaMuxer].
     */
    private fun parseLocalProcessing(root: JsonObject, baseUrl: String): CobaltResult {
        val type = root["type"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
        val isHls = root["isHLS"]?.jsonPrimitive?.booleanOrNull == true
        if (isHls) {
            return CobaltResult.Error(
                "This video is delivered as an HLS stream, which isn't supported here.",
                retryable = false
            )
        }

        val tunnels = root["tunnel"]?.jsonArray
            ?.mapNotNull { element ->
                runCatching { element.jsonPrimitive.contentOrNull }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
            }
            .orEmpty()
        if (tunnels.isEmpty()) {
            return CobaltResult.Error("The download service returned no media.")
        }

        val output = runCatching { root["output"]?.jsonObject }.getOrNull()
        val fileName = output?.get("filename")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
        val mimeType = output?.get("type")?.jsonPrimitive?.contentOrNull.orEmpty()

        val audioUrl = when (type) {
            "audio" -> return CobaltResult.Error(
                "Audio-only downloads aren't supported here.",
                retryable = false
            )
            "gif" -> return CobaltResult.Error(
                "GIF conversions aren't supported here.",
                retryable = false
            )
            "merge" -> tunnels.getOrNull(1)
            else -> null
        }

        val isVideo = mimeType.isEmpty() || mimeType.startsWith("video/")
        return CobaltResult.Success(
            listOf(
                CobaltMedia(
                    url = absolutize(tunnels.first(), baseUrl),
                    thumbUrl = null,
                    isVideo = isVideo,
                    fileName = fileName,
                    audioUrl = audioUrl?.let { absolutize(it, baseUrl) },
                    processing = type.ifBlank { "merge" }
                )
            )
        )
    }

    private fun parseError(root: JsonObject): CobaltResult {
        val error = runCatching { root["error"]?.jsonObject }.getOrNull()
        val code = error?.get("code")?.jsonPrimitive?.contentOrNull.orEmpty()
        // Cobalt 11.8 sends `context` as an object ({"service":"YouTube"}), so a
        // plain jsonPrimitive() call would throw and hide the real error code.
        val context = runCatching {
            when (val element = error?.get("context")) {
                is JsonPrimitive -> element.contentOrNull
                is JsonObject -> element["service"]?.jsonPrimitive?.contentOrNull
                else -> null
            }
        }.getOrNull().orEmpty()

        val authProblem = code.contains("auth") &&
            (code.contains("jwt") || code.contains("turnstile"))

        val message = when {
            code.contains("turnstile") ->
                "The download service couldn't verify the request. Try again in a moment."
            code.contains("auth.jwt") ->
                "The download service session expired. Try again in a moment."
            code.contains("rate") ->
                "The download service is busy. Try again in a moment."
            code.contains("youtube.login") ->
                "YouTube is temporarily blocking the download service (bot check). " +
                    "Try again in a few minutes."
            code.contains("youtube.") ->
                "The download service couldn't load this video from YouTube. Try again in a few minutes."
            code.contains("content.video.private") -> "This video is private."
            code.contains("content.video.age") ->
                "This video is age-restricted and can't be downloaded without signing in."
            code.contains("content.video.region") ->
                "This video is blocked in the download service's region."
            code.contains("content.video.live") -> "Live streams can't be downloaded."
            code.contains("content.video.unavailable") ||
                code.contains("content.unavailable") ->
                "This video is unavailable right now. It may be region-locked or " +
                    "temporarily restricted — try again."
            code.contains("content.too_long") ->
                "This video is too long for the download service."
            code.contains("link.invalid") ->
                "That link doesn't look like a valid post."
            code.contains("fetch.empty") || code.contains("content.empty") ->
                "No downloadable media was found in this post."
            code.contains("unsupported") ->
                "This link isn't supported by the download service."
            code.contains("fetch.critical") || code.contains("fetch.fail") ->
                "The download service had a problem fetching this post. Try again in a moment."
            context.isNotBlank() -> context
            code.isNotBlank() -> "The download service failed ($code)."
            else -> "The download service could not fetch this post."
        }

        val retryable = code.isNotBlank() && !(
            code.contains("link.invalid") ||
                code.contains("content.video.private") ||
                code.contains("content.video.age") ||
                code.contains("content.video.live") ||
                code.contains("content.too_long") ||
                code.contains("unsupported")
            )
        return CobaltResult.Error(message, authProblem, code.ifBlank { null }, retryable)
    }

    private fun inferIsVideo(url: String, fileName: String?): Boolean {
        val ext = extensionOf(fileName) ?: extensionOf(url.substringBefore('?'))
        return when (ext) {
            in VIDEO_EXTENSIONS -> true
            in IMAGE_EXTENSIONS -> false
            // Most single Twitter/X media entries are videos; a lone photo normally
            // carries an explicit .jpg extension, which is handled above.
            else -> true
        }
    }

    private fun extensionOf(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val candidate = value
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('.', "")
            .lowercase()
        return candidate.takeIf { it.isNotBlank() && it.length <= 5 }
    }

    /** Turns a relative/protocol-relative cobalt URL into an absolute download URL. */
    fun absolutize(raw: String, baseUrl: String = COBALT_API_BASE): String = when {
        raw.startsWith("http://") || raw.startsWith("https://") -> raw
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith("/") -> "$baseUrl$raw"
        else -> raw
    }
}
