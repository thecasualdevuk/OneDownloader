package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.model.DownloadMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Instagram strategy is derived from [DownloadMode]; these checks guard the
 * promise that "Non-login" never touches the saved account.
 */
class MediaRepositoryModeTest {

    @Test
    fun `non-login never starts with or falls back to the account`() {
        assertFalse(MediaRepository.startsWithAccount(DownloadMode.NON_LOGIN, false))
        assertFalse(MediaRepository.allowsAccountFallback(DownloadMode.NON_LOGIN, false))
    }

    @Test
    fun `login starts with the account and never falls back to public`() {
        assertTrue(MediaRepository.startsWithAccount(DownloadMode.USE_LOGIN, false))
        assertFalse(MediaRepository.allowsAccountFallback(DownloadMode.USE_LOGIN, false))
    }

    @Test
    fun `fallback mode starts public and may use the account afterwards`() {
        assertFalse(MediaRepository.startsWithAccount(DownloadMode.NON_LOGIN_WITH_FALLBACK, false))
        assertTrue(MediaRepository.allowsAccountFallback(DownloadMode.NON_LOGIN_WITH_FALLBACK, false))
    }

    @Test
    fun `the explicit retry overrides every mode`() {
        DownloadMode.values().forEach { mode ->
            assertTrue(MediaRepository.startsWithAccount(mode, forceAccount = true))
            assertTrue(MediaRepository.allowsAccountFallback(mode, forceAccount = true))
        }
    }
}
