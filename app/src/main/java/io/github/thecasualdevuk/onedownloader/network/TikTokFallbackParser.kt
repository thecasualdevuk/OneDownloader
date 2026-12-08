package io.github.thecasualdevuk.onedownloader.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Thrown when the public fallback service cannot resolve a link. */
class TikTokFallbackException(message: String) : Exception(message)

/** Normalised result from the public fallback service. */
data class TikTokFallbackResult(
    val items: List<ScrapedMedia>,
    val author: String?,
    val sourceUrl: String
)

/**
 * Parses the JSON returned by the public fallback downloader.
 *
 * The service answers with `{ "code": 0, "msg": "success", "data": { ... } }`.
 * Photo posts carry an `images[]` array; videos carry a single `play` URL. Both
 * shapes are normalised into [ScrapedMedia] so the existing [TikTokResultParser]
 * can turn them into [io.github.thecasualdevuk.onedownloader.model.MediaItem]s.
 *
 * No TikTok account or cookie is ever involved.
 */
object TikTokFallbackParser {

    fun parse(
        body: String,
        sourceUrl: String,
        json: Json = createJson()
    ): TikTokFallbackResult {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            throw TikTokFallbackException("Unexpected response from the fallback service.")
        }

        val code = root["code"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: -1
        val message = root["msg"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (code != 0) {
            throw TikTokFallbackException(message.ifBlank { "Fallback service error ($code)." })
        }

        val data = root["data"]?.jsonObject
            ?: throw TikTokFallbackException("The fallback service returned no media.")

        val authorObject = data["author"]?.jsonObject
        val author = authorObject?.get("unique_id")?.jsonPrimitive?.contentOrNull
            ?: authorObject?.get("nickname")?.jsonPrimitive?.contentOrNull

        val images = data["images"]?.jsonArray
        val items = mutableListOf<ScrapedMedia>()

        if (images != null && images.isNotEmpty()) {
            // Photo post / slideshow: one entry per image.
            for (element in images) {
                val href = element.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                items += ScrapedMedia(
                    downloadUrl = href,
                    thumbUrl = href,
                    isVideo = false,
                    fileName = null
                )
            }
        } else {
            // Video: prefer the no-watermark `play`, fall back to `hdplay`.
            val play = data["play"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: data["hdplay"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            if (play != null) {
                val absolute = if (play.startsWith("http")) play else "https://www.tikwm.com$play"
                val cover = data["cover"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                items += ScrapedMedia(
                    downloadUrl = absolute,
                    thumbUrl = cover,
                    isVideo = true,
                    fileName = null
                )
            }
        }

        if (items.isEmpty()) {
            throw TikTokFallbackException("The fallback service returned no downloadable media.")
        }

        return TikTokFallbackResult(
            items = items,
            author = author?.takeIf { it.isNotBlank() },
            sourceUrl = sourceUrl
        )
    }
}
