package io.github.thecasualdevuk.onedownloader.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.Gravity
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import io.github.thecasualdevuk.onedownloader.App
import io.github.thecasualdevuk.onedownloader.R

/**
 * Optional Instagram sign-in for private stories.
 *
 * Public posts, reels, carousels and public stories work without an account.
 * This activity is only for saving a session to use with "Try with my account"
 * on private content. The user can always tap "Continue without signing in".
 */
class LoginActivity : AppCompatActivity() {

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
        }

        val webCookies = CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url == null) return
                val stillLoggingIn = url.contains("/accounts/login") ||
                    url.contains("/challenge") ||
                    url.contains("/two_factor")
                if (!stillLoggingIn) checkSession()
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (url != null && url.contains("instagram.com") && !url.contains("/accounts/login")) {
                    checkSession()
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

        // Overlay with title + done/skip buttons
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setPadding(16, 16, 16, 16)
        }

        overlay.addView(
            TextView(this).apply {
                text = getString(R.string.login_private_title)
                textSize = 20f
                setTextColor(0xFFFFFFFF.toInt())
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 8)
            }
        )

        overlay.addView(
            TextView(this).apply {
                text = getString(R.string.login_private_note)
                textSize = 13f
                setTextColor(0xFFBBBBBB.toInt())
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 16)
            }
        )

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            weightSum = 2f
        }

        val continueBtn = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { setMargins(0, 0, 8, 0) }
            text = getString(R.string.continue_without_signin)
            setOnClickListener {
                setResult(RESULT_CANCELED)
                finish()
            }
        }
        btnRow.addView(continueBtn)

        val doneButton = Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { setMargins(8, 0, 0, 0) }
            text = getString(R.string.login_done)
            setOnClickListener {
                if (!checkSession()) {
                    Toast.makeText(this@LoginActivity, R.string.login_not_yet, Toast.LENGTH_SHORT).show()
                }
            }
        }
        btnRow.addView(doneButton)

        overlay.addView(btnRow)
        root.addView(overlay)

        setContentView(root)

        if (savedInstanceState == null) {
            webView.loadUrl(LOGIN_URL)
        } else {
            webView.restoreState(savedInstanceState)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })
    }

    private fun checkSession(): Boolean {
        if (completed) return true
        val cookie = CookieManager.getInstance().getCookie("https://www.instagram.com") ?: return false
        if (!cookie.contains("ds_user_id")) return false

        completed = true
        runCatching { CookieManager.getInstance().flush() }
        (application as App).cookieManager.setCookies(cookie)
        setResult(RESULT_OK)
        finish()
        return true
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
        const val LOGIN_URL = "https://www.instagram.com/accounts/login/"
    }
}
