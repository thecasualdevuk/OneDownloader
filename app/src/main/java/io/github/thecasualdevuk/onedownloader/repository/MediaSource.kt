package io.github.thecasualdevuk.onedownloader.repository

import io.github.thecasualdevuk.onedownloader.model.FetchResult

/**
 * Something that turns a pasted link into downloadable media.
 *
 * Only the cobalt-only platforms implement this today; Instagram, Twitter/X,
 * TikTok and Bluesky keep their bespoke repositories (accounts, native APIs).
 */
interface MediaSource {
    suspend fun fetch(url: String): FetchResult
}
