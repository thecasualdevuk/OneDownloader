package io.github.thecasualdevuk.onedownloader.network

import android.content.Context

/**
 * Stores the Instagram session cookie.
 *
 * Backed by SharedPreferences so a login performed in [io.github.thecasualdevuk.onedownloader.ui.LoginActivity]
 * survives process death and is visible to the download service.
 */
class CookieManager(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("onedownloader_session", Context.MODE_PRIVATE)

    @Synchronized
    fun setCookies(cookieString: String) {
        prefs.edit().putString(KEY_COOKIES, cookieString).commit()
    }

    fun getCookies(): String = prefs.getString(KEY_COOKIES, "").orEmpty()

    /** True only when a real Instagram session (not just csrf/visitor cookies) is present. */
    fun hasSession(): Boolean = getCookies().contains("ds_user_id")

    @Synchronized
    fun clearCookies() {
        prefs.edit().remove(KEY_COOKIES).commit()
    }

    private companion object {
        const val KEY_COOKIES = "instagram_cookies"
    }
}
