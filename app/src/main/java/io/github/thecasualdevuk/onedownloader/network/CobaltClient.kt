package io.github.thecasualdevuk.onedownloader.network

import android.content.Context
import android.util.Log
import io.github.thecasualdevuk.onedownloader.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Single source of truth for the primary cobalt backend host. */
internal const val COBALT_API_BASE = "https://cobalt-api.meowing.de"

class CobaltException(
    message: String,
    val code: String? = null,
    /** False for content errors where another instance cannot help. */
    val retryable: Boolean = true
) : Exception(message)

/**
 * Account-free fetcher backed by the public cobalt instances.
 *
 * The API is protected by Cloudflare Turnstile, so a session JWT is minted in a
 * WebView (see [CobaltSessionBridge]) and cached per host until it expires. The
 * actual lookup is a small JSON POST; no Twitter/X cookies or session are ever
 * sent, so there is no account-lockout risk.
 */
class CobaltClient(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val settingsRepository: SettingsRepository
) {

    private val sessionMutex = Mutex()

    /** Session tokens are bound to the host that issued them. */
    private val cachedSessions = mutableMapOf<String, CobaltSession>()

    suspend fun fetch(url: String): List<CobaltMedia> = withContext(Dispatchers.IO) {
        var lastError: CobaltException? = null

        // A configured instance is tried first; the public hosts stay as a
        // quiet fallback so one unreachable server cannot break the app.
        val instances = CobaltInstanceConfig.instancesFor(settingsRepository.getCobaltInstanceUrl())
        for (instance in instances) {
            try {
                val items = fetchFrom(instance, url)
                // Which host served the fetch matters when a custom instance is
                // configured; it is a host name only, never a token or URL.
                Log.d(TAG, "Fetched via ${instance.apiUrl}")
                return@withContext items
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: CobaltException) {
                lastError = e
                if (!e.retryable) throw e
            } catch (e: Exception) {
                lastError = CobaltException(
                    e.message ?: "Couldn't reach the download service."
                )
            }
        }

        throw lastError ?: CobaltException(
            "Couldn't reach the download service. Check your internet connection and try again."
        )
    }

    private suspend fun fetchFrom(instance: CobaltInstance, url: String): List<CobaltMedia> {
        // A self-hosted cobalt normally has Turnstile disabled, so try without
        // a token; only mint a session when the host asks for one.
        if (!instance.requiresSession) {
            val direct = request(instance, url, token = null)
            if (!(direct is CobaltResult.Error && direct.authProblem)) {
                return resultOf(direct)
            }
        }

        var session = obtainSession(instance, forceNew = false)
        var result = request(instance, url, session.token)

        // A stale/expired JWT is the one failure worth retrying on the same host.
        if (result is CobaltResult.Error && result.authProblem) {
            cachedSessions.remove(instance.apiUrl)
            session = obtainSession(instance, forceNew = true)
            result = request(instance, url, session.token)
        }

        return resultOf(result)
    }

    private fun resultOf(result: CobaltResult): List<CobaltMedia> = when (result) {
        is CobaltResult.Success -> result.items
        is CobaltResult.Error -> throw CobaltException(
            result.message,
            result.code,
            result.retryable
        )
    }

    private suspend fun obtainSession(
        instance: CobaltInstance,
        forceNew: Boolean
    ): CobaltSession = sessionMutex.withLock {
        val nowSeconds = System.currentTimeMillis() / 1000
        val existing = cachedSessions[instance.apiUrl]
        if (!forceNew && existing != null && existing.expiresAtEpochSeconds - 2 > nowSeconds) {
            return@withLock existing
        }

        when (
            val outcome = CobaltSessionBridge.request(
                context = context,
                frontendUrl = instance.frontendUrl,
                sessionUrl = instance.sessionUrl,
                showWebView = settingsRepository.isDebugWebViewEnabled(),
                logEnabled = settingsRepository.isSaveDebugLogsEnabled()
            )
        ) {
            is CobaltSessionOutcome.Success -> {
                cachedSessions[instance.apiUrl] = outcome.session
                outcome.session
            }
            is CobaltSessionOutcome.Error -> throw CobaltException(outcome.message)
            CobaltSessionOutcome.Cancelled ->
                throw CancellationException("cobalt session cancelled")
        }
    }

    private fun request(instance: CobaltInstance, url: String, token: String?): CobaltResult {
        val body = buildJsonObject {
            put("url", url)
            put("videoQuality", "max")      // Highest available resolution
            put("audioBitrate", "320")      // Highest bitrate for audio
        }.toString()
        val request = Request.Builder()
            .url("${instance.apiUrl}/")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            okHttpClient.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (text.isBlank()) {
                    CobaltResult.Error(
                        "The download service returned an empty response.",
                        retryable = true
                    )
                } else {
                    // Resolve relative tunnel URLs against the host that answered.
                    val parsed = CobaltResponseParser.parse(text, json, instance.apiUrl)
                    if (!response.isSuccessful && parsed is CobaltResult.Success) {
                        CobaltResult.Error(
                            "The download service returned HTTP ${response.code}.",
                            retryable = response.code >= 500
                        )
                    } else {
                        parsed
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            CobaltResult.Error(
                "Couldn't reach the download service. Check your internet connection and try again.",
                retryable = true
            )
        }
    }

    private companion object {
        const val TAG = "CobaltClient"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
