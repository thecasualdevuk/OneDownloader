package io.github.thecasualdevuk.onedownloader.model

/** A media URL discovered without the private mobile API (WebView, embed page, etc.). */
data class ParsedMediaItem(
    val url: String,
    val kind: ParsedMediaKind,
    val width: Int = 0,
    val height: Int = 0,
    /** Optional thumbnail/poster for a video. */
    val previewUrl: String? = null
)

enum class ParsedMediaKind {
    IMAGE,
    VIDEO
}

data class ParsedMedia(
    val media: List<ParsedMediaItem> = emptyList(),
    val ownerHandle: String? = null
)
