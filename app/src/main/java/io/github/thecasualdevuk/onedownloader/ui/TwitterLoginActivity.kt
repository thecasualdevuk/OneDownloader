package io.github.thecasualdevuk.onedownloader.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import io.github.thecasualdevuk.onedownloader.App
import io.github.thecasualdevuk.onedownloader.R

/**
 * Twitter/X login via a WebView.
 *
 * X sets its session (`auth_token`) as a cookie during the login flow. Once we detect that
 * cookie we persist the whole cookie jar (auth_token + ct0) and return to the app. The user
 * can also close the screen at any time; whatever cookies exist are saved on the way out.
 */
class TwitterLoginActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var completed = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadsImagesAutomatically = true
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url == null) return
                Log.d(TAG, "onPageFinished: $url")
                if (isLoggedInUrl(url)) syncAndMaybeFinish()
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (url != null && isLoggedInUrl(url)) {
                    Log.d(TAG, "doUpdateVisitedHistory: $url")
                    syncAndMaybeFinish()
                }
            }
        }

        val root = FrameLayout(this)
        root.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Close (X) - top right. Saves whatever session exists, then returns.
        val closeButton = ImageButton(this).apply {
            setImageDrawable(
                ContextCompat.getDrawable(
                    this@TwitterLoginActivity,
                    android.R.drawable.ic_menu_close_clear_cancel
                )
            )
            contentDescription = getString(R.string.close)
            setBackgroundColor(ContextCompat.getColor(this@TwitterLoginActivity, android.R.color.transparent))
            setOnClickListener {
                val loggedIn = syncCookies()
                setResult(if (loggedIn) RESULT_OK else RESULT_CANCELED)
                finish()
            }
        }
        root.addView(
            closeButton,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { setMargins(0, 32, 32, 0) }
        )

        // Done - bottom right. Always returns so the user is never stuck.
        val doneButton = Button(this).apply {
            text = getString(R.string.twitter_login_done)
            setOnClickListener {
                syncCookies()
                setResult(RESULT_OK)
                finish()
            }
        }
        root.addView(
            doneButton,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply { setMargins(0, 0, 32, 64) }
        )

        setContentView(root)

        if (savedInstanceState == null) {
            webView.loadUrl("https://x.com/i/flow/login")
        } else {
            webView.restoreState(savedInstanceState)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    syncCookies()
                    setResult(RESULT_CANCELED)
                    finish()
                }
            }
        })
    }

    private fun isLoggedInUrl(url: String): Boolean {
        return (url.contains("twitter.com") || url.contains("x.com")) &&
            !url.contains("/login") &&
            !url.contains("/flow/login") &&
            !url.contains("/signup") &&
            !url.contains("/flow/signup")
    }

    /**
     * Reads the cookie jar for every relevant host and stores it.
     * @return true when an `auth_token` (a real session) is present.
     */
    private fun syncCookies(): Boolean {
        val cookieManager = CookieManager.getInstance()
        val domains = listOf(
            "https://twitter.com",
            "https://x.com",
            "https://mobile.twitter.com",
            "https://api.twitter.com",
            "https://api.x.com"
        )

        val builder = StringBuilder()
        for (domain in domains) {
            val cookie = cookieManager.getCookie(domain)
            if (!cookie.isNullOrBlank()) {
                builder.append(cookie).append("; ")
            }
        }

        runCatching { cookieManager.flush() }

        val allCookies = builder.toString().trim()
        if (allCookies.isBlank()) return false

        val hasSession = allCookies.contains("auth_token")
        (application as App).twitterCookieManager.setCookies(allCookies)
        Log.d(TAG, "Saved cookies; hasSession=$hasSession")
        return hasSession
    }

    /** Once a real session is detected, save and return automatically. */
    private fun syncAndMaybeFinish() {
        if (completed) return
        if (syncCookies()) {
            completed = true
            setResult(RESULT_OK)
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "TwitterLoginActivity"
    }
}
