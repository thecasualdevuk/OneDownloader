package io.github.thecasualdevuk.onedownloader.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class BlueskyException(message: String) : Exception(message)

/** The public part of a `bsky.app/profile/{actor}/post/{rkey}` link. */
data class BlueskyPostRef(
    val actor: String,
    val rkey: String
)

/** One media entry found in a Bluesky post. */
data class BlueskyMedia(
    /** Blob CID for the original upload (used to fetch the untouched file). */
    val cid: String?,
    val mimeType: String?,
    /** Size of the original blob in bytes, when the post record carries it. */
    val sizeBytes: Long? = null,
    /** CDN thumbnail / poster used in the result grid. */
    val previewUrl: String,
    /** CDN fallback URL when the original blob can't be addressed. */
    val downloadUrl: String?,
    val isVideo: Boolean,
    val width: Int,
    val height: Int,
    /** Set when the media belongs to a quoted post rather than the pasted one. */
    val author: String? = null
)

/** A hydrated Bluesky post. */
data class BlueskyPost(
    val handle: String,
    val did: String,
    val postId: String,
    val createdAt: String?,
    val media: List<BlueskyMedia>
)

/**
 * Fetches Bluesky posts through the public AT Protocol AppView.
 *
 * Public reads need no account, token or WebView:
 *  1. resolve the handle to a DID (`com.atproto.identity.resolveHandle`),
 *  2. hydrate the post (`app.bsky.feed.getPosts`),
 *  3. download the original uploads from the author's PDS (`com.atproto.sync.getBlob`).
 *
 * Every failure is surfaced as [BlueskyException] so the repository can fall
 * back to cobalt.
 */
class BlueskyApiClient(
    private val okHttpClient: OkHttpClient,
    private val json: Json
) {

    private val pdsCache = ConcurrentHashMap<String, String>()

    fun isBlueskyUrl(url: String): Boolean =
        url.contains("bsky.app/", ignoreCase = true) &&
            url.contains("/post/", ignoreCase = true)

    fun extractPostRef(url: String): BlueskyPostRef? {
        val match = POST_URL_PATTERN.find(url) ?: return null
        val actor = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        val rkey = match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() } ?: return null
        return BlueskyPostRef(actor, rkey)
    }

    suspend fun fetchPost(url: String): BlueskyPost = withContext(Dispatchers.IO) {
        val ref = extractPostRef(url)
            ?: throw BlueskyException(
                "That doesn't look like a Bluesky post link. Paste a bsky.app post URL."
            )
        val did = resolveActor(ref.actor)
        val uri = "at://$did/app.bsky.feed.post/${ref.rkey}"
        val request = Request.Builder()
            .url("$PUBLIC_API/app.bsky.feed.getPosts?uris=${enc(uri)}")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()
        BlueskyResultParser.parsePost(execute(request), did)
    }

    /**
     * Base URL of the author's PDS, used to build `getBlob` links.
     * Falls back to `bsky.social`, which proxies blob reads for every DID.
     */
    suspend fun resolvePds(did: String): String = withContext(Dispatchers.IO) {
        pdsCache[did]?.let { return@withContext it }
        val endpoint = runCatching { fetchPdsFromDidDocument(did) }.getOrNull()
            ?: DEFAULT_PDS
        pdsCache[did] = endpoint
        endpoint
    }

    // ------------------------------------------------------------------ internals

    private fun resolveActor(actor: String): String {
        if (actor.startsWith("did:", ignoreCase = true)) return actor
        val request = Request.Builder()
            .url("$PUBLIC_API/com.atproto.identity.resolveHandle?handle=${enc(actor)}")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()
        val body = execute(request)
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        return root?.get("did")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw BlueskyException("Couldn't find that Bluesky account. Check the link.")
    }

    private fun fetchPdsFromDidDocument(did: String): String? {
        val documentUrl = when {
            did.startsWith("did:plc:", ignoreCase = true) -> "https://plc.directory/$did"
            did.startsWith("did:web:", ignoreCase = true) -> {
                val rest = did.removePrefix("did:web:").removePrefix("did:WEB:")
                val host = rest.substringBefore(':')
                val path = rest.substringAfter(':', "").replace(':', '/')
                if (host.isBlank()) return null
                if (path.isBlank()) "https://$host/.well-known/did.json"
                else "https://$host/$path/did.json"
            }
            else -> return null
        }

        val request = Request.Builder()
            .url(documentUrl)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()
        val body = execute(request)
        val services = runCatching {
            json.parseToJsonElement(body).jsonObject["service"]?.jsonArray
        }.getOrNull() ?: return null

        for (element in services) {
            val service = runCatching { element.jsonObject }.getOrNull() ?: continue
            val id = service["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (!id.endsWith("#atproto_pds")) continue
            val endpoint = service["serviceEndpoint"]?.jsonPrimitive?.contentOrNull
            if (!endpoint.isNullOrBlank() && endpoint.startsWith("http")) {
                return endpoint.trimEnd('/')
            }
        }
        return null
    }

    private fun execute(request: Request): String {
        okHttpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = errorDetail(body)
                throw BlueskyException(
                    when {
                        detail.contains("Unable to resolve handle", ignoreCase = true) ->
                            "Couldn't find that Bluesky account. Check the link."
                        detail.isNotBlank() && detail.length <= 160 -> detail
                        else -> "Bluesky request failed (HTTP ${response.code})."
                    }
                )
            }
            if (body.isBlank()) throw BlueskyException("Bluesky returned an empty response.")
            return body
        }
    }

    private fun errorDetail(body: String): String {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return ""
        val message = root["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val error = root["error"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return message.ifBlank { error }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private companion object {
        const val PUBLIC_API = "https://public.api.bsky.app/xrpc"
        const val DEFAULT_PDS = "https://bsky.social"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        val POST_URL_PATTERN = Regex(
            "bsky\\.app/profile/([^/?#]+)/post/([^/?#]+)",
            RegexOption.IGNORE_CASE
        )
    }
}
