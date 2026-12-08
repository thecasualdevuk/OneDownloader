package io.github.thecasualdevuk.onedownloader.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * One cobalt deployment. The frontend is only used to solve Turnstile and mint
 * a session; requests and downloads always go to [apiUrl].
 *
 * [requiresSession] separates the public instances (Turnstile enabled, so every
 * request needs a session JWT) from a self-hosted deployment, which normally
 * accepts requests without one.
 */
internal data class CobaltInstance(
    val apiUrl: String,
    val frontendUrl: String,
    val sessionUrl: String,
    val requiresSession: Boolean = true
)

/**
 * Chooses which cobalt hosts a fetch may use.
 *
 * The two public instances stay as defaults for everyone. A user who runs their
 * own cobalt can save its address in Settings; it is tried first and the public
 * hosts remain as a fallback, so one dead server never breaks the app.
 */
internal object CobaltInstanceConfig {

    val PUBLIC_INSTANCES = listOf(
        CobaltInstance(
            apiUrl = "https://cobalt-api.meowing.de",
            frontendUrl = "https://cobalt.meowing.de",
            sessionUrl = "https://cobalt-api.meowing.de/session"
        ),
        CobaltInstance(
            apiUrl = "https://cobalt-backend.canine.tools",
            frontendUrl = "https://cobalt.canine.tools",
            sessionUrl = "https://cobalt-backend.canine.tools/session"
        )
    )

    /**
     * Normalises what the user typed into an API base URL, or null when it is
     * not usable. Bare hosts get `https://`, and only https is accepted: the
     * app does not enable cleartext traffic.
     */
    fun normalize(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val candidate = if ("://" in trimmed) trimmed else "https://$trimmed"
        val parsed = candidate.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps) return null
        // Credentials in the URL would end up in logs and screenshots.
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        return parsed.newBuilder()
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
            .ifBlank { null }
    }

    /**
     * The custom instance first (when configured), then the public ones. A
     * custom address that is already one of the defaults is not duplicated.
     */
    fun instancesFor(customUrl: String?): List<CobaltInstance> {
        val normalized = normalize(customUrl) ?: return PUBLIC_INSTANCES
        val custom = CobaltInstance(
            apiUrl = normalized,
            frontendUrl = normalized,
            sessionUrl = "$normalized/session",
            // Self-hosted cobalt usually has Turnstile disabled; the client
            // tries without a token and only mints one if the host asks.
            requiresSession = false
        )
        return listOf(custom) + PUBLIC_INSTANCES.filter { it.apiUrl != normalized }
    }
}
