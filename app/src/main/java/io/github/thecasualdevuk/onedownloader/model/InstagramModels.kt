package io.github.thecasualdevuk.onedownloader.model

import kotlinx.serialization.Serializable

@Serializable
data class InstagramMediaInfo(
    val items: List<InstagramMedia>? = null
)

@Serializable
data class InstagramMedia(
    val id: String? = null,
    val pk: String? = null,
    val media_type: Int? = null,
    val caption: Caption? = null,
    val carousel_media: List<InstagramMedia>? = null,
    val image_versions2: ImageVersions? = null,
    val video_versions: List<MediaVersion>? = null,
    val user: User? = null,
    val taken_at: Double? = null,
    val code: String? = null
) {
    val mediaType: Int get() = media_type ?: 0
    val isCarousel: Boolean get() = mediaType == 8
    val isVideo: Boolean get() = mediaType == 2
    val isImage: Boolean get() = mediaType == 1

    val bestImageUrl: String?
        get() = image_versions2?.candidates?.maxByOrNull { it.width.toLong() * it.height }?.url

    val bestVideoUrl: String?
        get() = video_versions?.maxByOrNull { it.width }?.url

    val bestImageVersion: MediaVersion?
        get() = image_versions2?.candidates?.maxByOrNull { it.width.toLong() * it.height }

    val bestVideoVersion: MediaVersion?
        get() = video_versions?.maxByOrNull { Math.max(it.width, it.height) }

    val ownerHandle: String?
        get() = user?.username
}

@Serializable
data class Caption(
    val text: String? = null
)

@Serializable
data class ImageVersions(
    val candidates: List<MediaVersion>? = null
)

@Serializable
data class MediaVersion(
    val width: Int = 0,
    val height: Int = 0,
    val url: String = ""
)

@Serializable
data class User(
    val pk: String? = null,
    val id: String? = null,
    val username: String? = null,
    val full_name: String? = null,
    val profile_pic_url: String? = null
)

@Serializable
data class InstagramStories(
    val reels_media: List<ReelMedia>? = null
)

@Serializable
data class ReelMedia(
    val items: List<InstagramMedia>? = null,
    val user: User? = null,
    val expiring_at: Double? = null
)

@Serializable
data class InstagramProfile(
    val data: ProfileData? = null
)

@Serializable
data class ProfileData(
    val user: ProfileUser? = null
)

@Serializable
data class ProfileUser(
    val username: String? = null,
    val full_name: String? = null,
    val biography: String? = null,
    val edge_owner_to_timeline_media: EdgeMedia? = null
)

@Serializable
data class EdgeMedia(
    val edges: List<EdgeNode>? = null
)

@Serializable
data class EdgeNode(
    val node: InstagramMedia? = null
)
