package io.github.thecasualdevuk.onedownloader.network

import android.webkit.CookieManager

/**
 * Controls the Instagram cookies in the app's WebView.
 *
 * For public fetches, we DO NOT clear cookies - we let the WebView accumulate
 * anonymous session cookies (mid, ig_did, datr, etc.) which are now REQUIRED
 * even for public content. This mirrors FastDL's approach.
 *
 * The saved account session (ds_user_id, sessionid) is only injected when the
 * user explicitly retries private content via "Try with my account".
 */
object InstagramWebCookies {

    private const val WWW_HOST = "https://www.instagram.com"
    private const val API_HOST = "https://i.instagram.com"

    /** Auth cookies that should be cleared when switching to/from account mode. */
    private val AUTH_COOKIE_NAMES = listOf(
        "ds_user_id",
        "sessionid",
        "csrftoken"
    )

    fun read(): String = CookieManager.getInstance().getCookie(WWW_HOST).orEmpty()

    /**
     * Clears ONLY auth cookies (ds_user_id, sessionid, csrftoken).
     * Preserves anonymous session cookies (mid, ig_did, datr, rur, etc.)
     * which are required for public API access.
     */
    fun clearAuthOnly() {
        val manager = CookieManager.getInstance()
        for (name in AUTH_COOKIE_NAMES) {
            manager.setCookie(WWW_HOST, "$name=; Max-Age=0; path=/; domain=.instagram.com")
            manager.setCookie(API_HOST, "$name=; Max-Age=0; path=/; domain=.instagram.com")
        }
        manager.flush()
    }

    /** Full clear - only used when user explicitly logs out. */
    fun clearAll() {
        val manager = CookieManager.getInstance()
        val current = manager.getCookie(WWW_HOST).orEmpty()
        val names = LinkedHashSet<String>()

        current.split("; ").forEach { pair ->
            val name = pair.substringBefore("=").trim()
            if (name.isNotEmpty()) names += name
        }
        names += AUTH_COOKIE_NAMES

        for (name in names) {
            manager.setCookie(WWW_HOST, "$name=; Max-Age=0; path=/; domain=.instagram.com")
            manager.setCookie(API_HOST, "$name=; Max-Age=0; path=/; domain=.instagram.com")
        }
        manager.flush()
    }

    fun inject(cookieString: String) {
        if (cookieString.isBlank()) return
        val manager = CookieManager.getInstance()

        cookieString.split("; ").forEach { pair ->
            val name = pair.substringBefore("=").trim()
            val value = pair.substringAfter("=", "").trim()
            if (name.isEmpty() || value.isEmpty()) return@forEach

            val cookie = "$name=$value; path=/; domain=.instagram.com; secure"
            manager.setCookie(WWW_HOST, cookie)
            manager.setCookie(API_HOST, cookie)
        }
        manager.flush()
    }
}
