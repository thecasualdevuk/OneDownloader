package io.github.thecasualdevuk.onedownloader.network

import android.content.Context

/**
 * Stores the Twitter/X session cookie (auth_token and ct0 CSRF token).
 */
class TwitterCookieManager(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("onedownloader_twitter_session", Context.MODE_PRIVATE)

    @Synchronized
    fun setCookies(cookieString: String) {
        prefs.edit().putString(KEY_COOKIES, cookieString).commit()
    }

    fun getCookies(): String = prefs.getString(KEY_COOKIES, "").orEmpty()

    fun hasSession(): Boolean = getCookies().contains("auth_token")

    @Synchronized
    fun clearCookies() {
        prefs.edit().remove(KEY_COOKIES).commit()
    }

    private companion object {
        const val KEY_COOKIES = "twitter_cookies"
    }
}
