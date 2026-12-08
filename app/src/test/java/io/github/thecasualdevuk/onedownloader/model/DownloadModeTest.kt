package io.github.thecasualdevuk.onedownloader.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadModeTest {

    @Test
    fun `defaults to public only for missing or unknown preferences`() {
        assertEquals(DownloadMode.NON_LOGIN, DownloadMode.fromPref(null))
        assertEquals(DownloadMode.NON_LOGIN, DownloadMode.fromPref(""))
        assertEquals(DownloadMode.NON_LOGIN, DownloadMode.fromPref("SOMETHING_ELSE"))
    }

    @Test
    fun `reads the stored values used by the legacy twitter key`() {
        assertEquals(DownloadMode.NON_LOGIN, DownloadMode.fromPref("NON_LOGIN"))
        assertEquals(DownloadMode.USE_LOGIN, DownloadMode.fromPref("USE_LOGIN"))
        assertEquals(
            DownloadMode.NON_LOGIN_WITH_FALLBACK,
            DownloadMode.fromPref("NON_LOGIN_WITH_FALLBACK")
        )
    }
}
