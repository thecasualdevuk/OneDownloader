package io.github.thecasualdevuk.onedownloader

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.thecasualdevuk.onedownloader.model.PlatformDetector
import io.github.thecasualdevuk.onedownloader.model.ThemeMode
import io.github.thecasualdevuk.onedownloader.network.InstagramWebCookies
import io.github.thecasualdevuk.onedownloader.ui.LoginActivity
import io.github.thecasualdevuk.onedownloader.ui.MainScreen
import io.github.thecasualdevuk.onedownloader.ui.MainViewModel
import io.github.thecasualdevuk.onedownloader.ui.TwitterLoginActivity
import io.github.thecasualdevuk.onedownloader.ui.theme.OneDownloaderTheme
import kotlinx.serialization.decodeFromString

class MainActivity : AppCompatActivity() {

    private val app: App get() = application as App

    private val mainViewModel: MainViewModel by viewModels {
        viewModelFactory {
            initializer {
                MainViewModel(
                    mediaRepository = app.mediaRepository,
                    twitterMediaRepository = app.twitterMediaRepository,
                    tikTokMediaRepository = app.tikTokMediaRepository,
                    blueskyMediaRepository = app.blueskyMediaRepository,
                    cobaltMediaSources = app.cobaltMediaSources,
                    settingsRepository = app.settingsRepository,
                    downloadStarter = app.downloadStarter,
                    cookieManager = app.cookieManager,
                    twitterCookieManager = app.twitterCookieManager,
                    mediaSizeProbe = app.mediaSizeProbe
                )
            }
        }
    }

    private val loginLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        mainViewModel.refreshLoginState()
    }

    private val twitterLoginLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        mainViewModel.refreshLoginState()
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Downloads still run; the notification is simply hidden if denied. */ }

    private val legacyStoragePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* The default folder needs these on Android 9 and below; errors surface in the UI. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        requestNotificationPermissionIfNeeded()
        requestLegacyStoragePermissionIfNeeded()

        setContent {

            val darkTheme = when (mainViewModel.themeMode) {
                ThemeMode.DARK, ThemeMode.AMOLED -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val window = (view.context as Activity).window
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !darkTheme
                    controller.isAppearanceLightNavigationBars = !darkTheme
                }
            }

            OneDownloaderTheme(themeMode = mainViewModel.themeMode) {
                MainScreen(
                    viewModel = mainViewModel,
                    isLoggedIn = mainViewModel.isLoggedIn,
                    isTwitterLoggedIn = mainViewModel.isTwitterLoggedIn,
                    onLoginClick = {
                        loginLauncher.launch(Intent(this, LoginActivity::class.java))
                    },
                    onTwitterLoginClick = {
                        twitterLoginLauncher.launch(Intent(this, TwitterLoginActivity::class.java))
                    },
                    onLogoutClick = {
                        // Scope this to instagram.com so Twitter/X cookies survive.
                        // Full clear on explicit logout - removes all cookies including anonymous session.
                        InstagramWebCookies.clearAll()
                        mainViewModel.logout()
                    },
                    onTwitterLogoutClick = {
                        mainViewModel.logoutTwitter()
                    }
                )
            }
        }

        if (savedInstanceState == null) {
            handleIntent(intent)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent?.let { handleIntent(it) }
    }

    private fun handleIntent(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return

        val url = intent.data?.toString() ?: return
        // Only accept links whose parsed host belongs to a supported platform.
        if (PlatformDetector.detect(url) != null) {
            mainViewModel.updateUrlInput(url)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestLegacyStoragePermissionIfNeeded() {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) return
        val permissions = arrayOf(
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            legacyStoragePermissionLauncher.launch(missing.toTypedArray())
        }
    }
}